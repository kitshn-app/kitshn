package de.kitshn.api.tandoor

import de.kitshn.api.tandoor.route.TandoorUser
import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.call.body
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.request.get
import io.ktor.client.request.headers
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TandoorRequestsTest {

    private val instanceUrl = "https://tandoor.example"

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    /** Captures every request the client sends so tests can assert on it. */
    private val requests = mutableListOf<HttpRequestData>()

    private fun client(
        credentials: TandoorCredentials = TandoorCredentials(instanceUrl),
        handler: MockRequestHandler = { respond("{}", HttpStatusCode.OK, jsonHeaders) }
    ) = TandoorClient(credentials).apply {
        httpClient = HttpClient(MockEngine { request ->
            requests.add(request)
            handler(request)
        }) {
            installTandoor(this@apply)
        }
    }

    // -- URL building

    @Test
    fun endpointIsPrefixedWithApi() = runTest {
        client().getObject("/recipe/1/")
        assertEquals("$instanceUrl/api/recipe/1/", requests.single().url.toString())
        assertEquals(HttpMethod.Get, requests.single().method)
    }

    @Test
    fun atEndpointIsRelativeToInstanceRoot() = runTest {
        client().reqAny("@accounts/login/", HttpMethod.Get)
        assertEquals("$instanceUrl/accounts/login/", requests.single().url.toString())
    }

    // -- Headers

    @Test
    fun tokenIsSentAsBearer() = runTest {
        val credentials = TandoorCredentials(
            instanceUrl,
            token = TandoorCredentialsToken(token = "abc123", scope = "read write", expires = "")
        )
        client(credentials).getObject("/")

        val headers = requests.single().headers
        assertEquals("Bearer abc123", headers[HttpHeaders.Authorization])
        assertNull(headers["X-CSRFTOKEN"])
    }

    @Test
    fun cookieIsSentWithExtractedCsrfToken() = runTest {
        val cookie = "sessionid=s3ss10n; csrftoken=csrfV4lue; other=1"
        client(TandoorCredentials(instanceUrl, cookie = cookie)).getObject("/")

        val headers = requests.single().headers
        assertEquals(cookie, headers[HttpHeaders.Cookie])
        assertEquals("csrfV4lue", headers["X-CSRFTOKEN"])
        assertNull(headers[HttpHeaders.Authorization])
    }

    @Test
    fun customHeadersAndRefererAreSent() = runTest {
        val credentials = TandoorCredentials(
            instanceUrl,
            customHeaders = listOf(TandoorCredentialsCustomHeader("CF-Access-Client-Id", "my-id"))
        )
        client(credentials).getObject("/")

        val headers = requests.single().headers
        assertEquals("my-id", headers["CF-Access-Client-Id"])
        assertEquals(instanceUrl, headers[HttpHeaders.Referrer])
    }

    @Test
    fun authIsOnlySentToTheInstance() = runTest {
        val credentials = TandoorCredentials(
            instanceUrl,
            token = TandoorCredentialsToken(token = "abc123", scope = "read write", expires = ""),
            customHeaders = listOf(TandoorCredentialsCustomHeader("CF-Access-Client-Id", "my-id"))
        )
        val client = client(credentials)

        // e.g. a recipe image hosted somewhere else, loaded through the same client by Coil
        client.httpClient.get("https://images.example/pasta.jpg")

        val headers = requests.single().headers
        assertNull(headers[HttpHeaders.Authorization])
        assertNull(headers["CF-Access-Client-Id"])
        assertNull(headers[HttpHeaders.Referrer])
    }

    @Test
    fun explicitRequestHeadersWinOverStoredCredentials() = runTest {
        // allauth login primes its own csrf cookie even if an old session cookie is stored
        val client = client(TandoorCredentials(instanceUrl, cookie = "sessionid=old; csrftoken=old"))
        client.reqAny("@_allauth/browser/v1/auth/login", HttpMethod.Post) {
            headers {
                append(HttpHeaders.Cookie, "csrftoken=fresh")
                append("X-CSRFTOKEN", "fresh")
            }
        }

        val headers = requests.single().headers
        assertEquals("csrftoken=fresh", headers[HttpHeaders.Cookie])
        assertEquals("fresh", headers["X-CSRFTOKEN"])
    }

    @Test
    fun cookieWithoutCsrfTokenSendsNoCsrfHeader() = runTest {
        client(TandoorCredentials(instanceUrl, cookie = "sessionid=s3ss10n")).getObject("/")

        val headers = requests.single().headers
        assertEquals("sessionid=s3ss10n", headers[HttpHeaders.Cookie])
        assertNull(headers["X-CSRFTOKEN"])
    }

    // -- Timeouts

    @Test
    fun requestsUseTheShortTimeout() = runTest {
        client().getObject("/")
        assertEquals(10000L, requests.single().getCapabilityOrNull(HttpTimeoutCapability)?.requestTimeoutMillis)
    }

    @Test
    fun uploadsUseTheLongTimeout() = runTest {
        // AI import with a local model can take minutes
        client().postMultipart("/ai-import/") { append("text", "Pasta") }
        assertEquals(60000L, requests.single().getCapabilityOrNull(HttpTimeoutCapability)?.requestTimeoutMillis)
    }

    @Test
    fun changedTimeoutsApplyWithoutNewClient() = runTest {
        val client = client()
        val httpClient = client.httpClient

        client.configureTimeouts(TandoorTimeoutSettings(shortTimeout = 5000L, longTimeout = 120000L))
        client.getObject("/")
        client.postMultipart("/ai-import/") { append("text", "Pasta") }

        assertSame(httpClient, client.httpClient)
        assertEquals(5000L, requests[0].getCapabilityOrNull(HttpTimeoutCapability)?.requestTimeoutMillis)
        assertEquals(120000L, requests[1].getCapabilityOrNull(HttpTimeoutCapability)?.requestTimeoutMillis)
    }

    // -- Body

    @Test
    fun jsonBodyIsSent() = runTest {
        client().postObject("/food/", buildJsonObject { put("name", "Salt") })

        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals(ContentType.Application.Json, request.body.contentType?.withoutParameters())
        assertEquals("""{"name":"Salt"}""", request.body.toByteArray().decodeToString())
    }

    @Test
    fun responseIsDecoded() = runTest {
        val result = client(handler = {
            respond("""{"id":7,"name":"Pepper","unknown_field":true}""", HttpStatusCode.OK, jsonHeaders)
        }).getObject("/food/7/")

        assertEquals("Pepper", result["name"]?.jsonPrimitive?.content)
    }

    // -- Shopping list entries

    private val shoppingEntryJson = """
        {"id":3,"food":{"id":1,"name":"Milk"},"amount":1.0,"order":0,"checked":false,
         "created_by":{"id":1,"username":"u","display_name":"U"},
         "delay_until":"2026-12-22T18:00:00+01:00"}
    """.trimIndent()

    private fun shoppingClient() = client(handler = { respond(shoppingEntryJson, HttpStatusCode.OK, jsonHeaders) })

    @Test
    fun shopLaterSendsDelayUntil() = runTest {
        val entry = shoppingClient().shopping.partialUpdate(3, delayUntil = "2026-12-22T17:00:00Z")

        val request = requests.single()
        assertEquals(HttpMethod.Patch, request.method)
        assertEquals("$instanceUrl/api/shopping-list-entry/3/", request.url.toString())
        assertEquals("""{"delay_until":"2026-12-22T17:00:00Z"}""", request.body.toByteArray().decodeToString())
        assertEquals("2026-12-22T18:00:00+01:00", entry.delay_until)
    }

    @Test
    fun shopNowClearsDelayUntil() = runTest {
        shoppingClient().shopping.partialUpdate(3, clearDelay = true)
        assertEquals("""{"delay_until":null}""", requests.single().body.toByteArray().decodeToString())
    }

    @Test
    fun amountUpdateLeavesDelayUntouched() = runTest {
        shoppingClient().shopping.partialUpdate(3, amount = 2.0)
        assertEquals("""{"amount":2.0}""", requests.single().body.toByteArray().decodeToString())
    }

    @Test
    fun offlineDelayIsSentOnCreate() = runTest {
        shoppingClient().shopping.add(amount = 1.0, foodName = "Milk", delayUntil = "2026-12-22T17:00:00Z")
        val body = requests.single().body.toByteArray().decodeToString()
        assertTrue(body.contains(""""delay_until":"2026-12-22T17:00:00Z"""), body)
    }

    // -- Error classification

    @Test
    fun errorStatusIsServerRefused() = runTest {
        val client = client(handler = { respond("not found", HttpStatusCode.NotFound) })

        val error = assertFailsWith<TandoorApiException.Http> { client.getObject("/recipe/999/") }
        assertTrue(error.isServerRefused)
        assertFalse(error.isNetworkFailure)
        assertEquals(HttpStatusCode.NotFound, error.status)
        assertEquals(HttpMethod.Get, error.method)
        assertEquals("/api/recipe/999/", error.path)

        // server answered, so it is still considered reachable
        assertTrue(client.lastCallSucceeded.value)
    }

    @Test
    fun unreadableAiImportResponseIsParseError() = runTest {
        // used to throw a SerializationException past TandoorRequestState and crash the app
        val client = client(handler = { respond("""{"unexpected": true}""", HttpStatusCode.OK, jsonHeaders) })

        assertFailsWith<TandoorApiException.Parse> {
            client.aiImport.fetch(aiProviderId = 1, file = null, text = "Pasta alla vodka")
        }
    }

    @Test
    fun transportFailureIsNetworkFailure() = runTest {
        var fail = true
        val client = client(handler = {
            if(fail) throw IOException("connection reset")
            respond("{}", HttpStatusCode.OK, jsonHeaders)
        })

        val error = assertFailsWith<TandoorApiException.Network> { client.getObject("/") }
        assertTrue(error.isNetworkFailure)
        assertFalse(error.isServerRefused)
        assertEquals(TandoorApiException.Network.Kind.UNREACHABLE, error.kind)
        assertFalse(client.lastCallSucceeded.value)

        // a following successful call marks the client as online again
        fail = false
        client.getObject("/")
        assertTrue(client.lastCallSucceeded.value)
    }

    @Test
    fun errorKeepsStatusAndServerExplanation() = runTest {
        val client = client(handler = {
            respond("""{"detail":"You do not have permission."}""", HttpStatusCode.Forbidden, jsonHeaders)
        })

        val error = assertFailsWith<TandoorApiException.Http> { client.getObject("/recipe/1/") }
        assertEquals(403, error.statusCode)
        assertTrue(error.isAuthError)
        assertEquals("""{"detail":"You do not have permission."}""", error.responseBody)
        assertEquals("You do not have permission.", error.detail)
        assertEquals("GET /api/recipe/1/ → 403 Forbidden: You do not have permission.", error.message)
        assertFalse(error.message.contains("tandoor.example"), "message must not contain the instance host")
    }

    @Test
    fun longFieldErrorResponsesAreStillParsed() = runTest {
        // a recipe with many steps: the body is far longer than what log lines get
        val steps = (0 until 60).joinToString(",") { """{"instruction":["Ensure this field has no more than 1024 characters."]}""" }
        val client = client(handler = { respond("""{"steps":[$steps]}""", HttpStatusCode.BadRequest, jsonHeaders) })

        val error = assertFailsWith<TandoorApiException.Http> { client.getObject("/recipe/1/") }
        assertTrue(error.responseBody!!.length > 1_000)
        assertTrue(
            error.detail!!.startsWith("steps.0.instruction: Ensure this field has no more than 1024 characters."),
            error.detail
        )
    }

    @Test
    fun uploadErrorsCarryTandoorsMessage() = runTest {
        // e.g. AI import (multipart) failing on Tandoor's side
        val client = client(handler = {
            respond("""{"error":true,"msg":"Error parsing AI results."}""", HttpStatusCode.BadRequest, jsonHeaders)
        })

        val error = assertFailsWith<TandoorApiException.Http> {
            client.postMultipart("/ai-import/") { append("text", "test") }
        }
        assertEquals("Error parsing AI results.", error.detail)
        assertTrue(error.message.endsWith("Error parsing AI results."), error.message)
    }

    @Test
    fun timeoutsAreNetworkFailuresOfKindTimeout() = runTest {
        val client = client(handler = { throw ConnectTimeoutException("connect timed out") })

        val error = assertFailsWith<TandoorApiException.Network> { client.getObject("/") }
        assertEquals(TandoorApiException.Network.Kind.TIMEOUT, error.kind)
    }

    @Test
    fun unreadableResponseIsParseErrorAndKeepsTandoorOnline() = runTest {
        // e.g. a reverse proxy answering with an HTML page
        val client = client(handler = { respond("<html></html>", HttpStatusCode.OK) })

        val error = assertFailsWith<TandoorApiException.Parse> { client.getObject("/recipe/1/") }
        assertFalse(error.isNetworkFailure)
        assertFalse(error.isServerRefused)
        assertTrue(client.lastCallSucceeded.value)
    }

    @Test
    fun unreadableTypedBodyIsParseError() = runTest {
        // body<T>() as used by the typed routes of phase 2
        val client = client(handler = { respond("""{"unexpected":true}""", HttpStatusCode.OK, jsonHeaders) })

        assertFailsWith<TandoorApiException.Parse> {
            client.httpClient.get("$instanceUrl/api/user/1/").body<TandoorUser>()
        }
    }

    @Test
    fun acceptAnyStatusReturnsErrorResponses() = runTest {
        val client = client(handler = { respond("", HttpStatusCode.Unauthorized) })

        val response = client.reqAny("@_allauth/browser/v1/auth/session", HttpMethod.Get) { acceptAnyStatus() }
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun foreignHostFailuresDontMarkTandoorOffline() = runTest {
        val client = client(handler = { request ->
            if(request.url.host != "tandoor.example") throw IOException("image host down")
            respond("{}", HttpStatusCode.OK, jsonHeaders)
        })

        assertFailsWith<IOException> { client.httpClient.get("https://images.example/pasta.jpg") }
        assertTrue(client.lastCallSucceeded.value)
    }

    // -- Logging

    private fun captureLogs(block: suspend () -> Unit): List<Pair<Severity, String>> {
        val lines = mutableListOf<Pair<Severity, String>>()
        val previous = Logger.config.logWriterList
        Logger.setLogWriters(object : LogWriter() {
            override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
                if(tag == "TandoorHttp") lines.add(severity to message)
            }
        })
        try {
            runTest { block() }
        } finally {
            Logger.setLogWriters(previous)
        }
        return lines
    }

    @Test
    fun requestAndResponseAreLoggedWithDuration() {
        val logs = captureLogs { client().getObject("/recipe/1/") }

        assertEquals(Severity.Debug to "→ GET /api/recipe/1/", logs[0])
        assertEquals(Severity.Debug, logs[1].first)
        assertTrue(Regex("""← 200 GET /api/recipe/1/ \(\d+ ms\)""").matches(logs[1].second), logs[1].second)
    }

    @Test
    fun refusalsAndFailuresAreLoggedAsWarnings() {
        val refused = captureLogs {
            val client = client(handler = { respond("nope", HttpStatusCode.Forbidden) })
            assertFailsWith<TandoorApiException> { client.getObject("/recipe/1/") }
        }
        assertEquals(Severity.Warn, refused.last().first)
        assertTrue(refused.last().second.startsWith("← 403 GET /api/recipe/1/"), refused.last().second)

        val failed = captureLogs {
            val client = client(handler = { throw IOException("connection reset") })
            assertFailsWith<TandoorApiException> { client.getObject("/recipe/1/") }
        }
        assertEquals(Severity.Warn, failed.last().first)
        assertTrue(failed.last().second.startsWith("✕ GET /api/recipe/1/"), failed.last().second)
    }

    @Test
    fun foreignHostRequestsAreNotLogged() {
        val logs = captureLogs { client().httpClient.get("https://images.example/pasta.jpg") }
        assertTrue(logs.isEmpty(), logs.toString())
    }

    // -- testConnection

    @Test
    fun testConnectionSucceedsOn200() = runTest {
        assertTrue(client().testConnection(ignoreAuth = false))
    }

    @Test
    fun testConnectionAcceptsForbiddenOnlyWhenIgnoringAuth() = runTest {
        val client = client(handler = { respond("", HttpStatusCode.Forbidden) })
        assertTrue(client.testConnection(ignoreAuth = true))
        assertFalse(client.testConnection(ignoreAuth = false))
    }

    @Test
    fun testConnectionFailsOnOtherErrors() = runTest {
        val client = client(handler = { respond("", HttpStatusCode.InternalServerError) })
        assertFalse(client.testConnection(ignoreAuth = true))
    }

    @Test
    fun testConnectionFailsOnNonJsonResponse() = runTest {
        // e.g. a captive portal or reverse proxy answering with HTML
        val client = client(handler = { respond("<html></html>", HttpStatusCode.OK) })
        assertFalse(client.testConnection(ignoreAuth = false))
    }
}
