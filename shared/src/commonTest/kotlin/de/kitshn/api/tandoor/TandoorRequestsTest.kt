package de.kitshn.api.tandoor

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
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
        })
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

        val error = assertFailsWith<TandoorRequestsError> { client.getObject("/recipe/999/") }
        assertTrue(error.isServerRefused)
        assertFalse(error.isNetworkFailure)
        assertEquals(HttpStatusCode.NotFound, error.response?.status)

        // server answered, so it is still considered reachable
        assertTrue(client.lastCallSucceeded.value)
    }

    @Test
    fun transportFailureIsNetworkFailure() = runTest {
        var fail = true
        val client = client(handler = {
            if(fail) throw IOException("connection reset")
            respond("{}", HttpStatusCode.OK, jsonHeaders)
        })

        val error = assertFailsWith<TandoorRequestsError> { client.getObject("/") }
        assertTrue(error.isNetworkFailure)
        assertFalse(error.isServerRefused)
        assertFalse(client.lastCallSucceeded.value)

        // a following successful call marks the client as online again
        fail = false
        client.getObject("/")
        assertTrue(client.lastCallSucceeded.value)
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
