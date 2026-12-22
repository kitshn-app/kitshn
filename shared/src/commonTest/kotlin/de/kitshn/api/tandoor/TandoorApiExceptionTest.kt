package de.kitshn.api.tandoor

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class TandoorApiExceptionTest {

    // -- Tandoor / Django REST Framework error bodies (cases partly from kitshn-app/kitshn#468)

    @Test
    fun detailIsUsedAsIs() {
        assertEquals("Ungültige Anmeldedaten.", parseTandoorErrorDetail("""{"detail":"Ungültige Anmeldedaten."}"""))
    }

    @Test
    fun msgIsPreferredAndTheErrorFlagIgnored() {
        assertEquals(
            "You must select an AI provider to perform your request.",
            parseTandoorErrorDetail("""{"error":true,"msg":"You must select an AI provider to perform your request."}""")
        )
    }

    @Test
    fun fieldErrorsAreListedPerField() {
        assertEquals(
            "name: This field is required.\n\namount: A valid number is required.",
            parseTandoorErrorDetail("""{"name":["This field is required."],"amount":["A valid number is required."]}""")
        )
    }

    @Test
    fun nonFieldErrorsAreShownWithoutFieldName() {
        assertEquals(
            "Unable to log in with provided credentials.",
            parseTandoorErrorDetail("""{"non_field_errors":["Unable to log in with provided credentials."]}""")
        )
    }

    @Test
    fun nestedFieldErrorsKeepTheirFullPath() {
        assertEquals(
            "steps.0.ingredients.1.food.name: This field may not be blank.",
            parseTandoorErrorDetail(
                """{"steps":[{"ingredients":[{},{"food":{"name":["This field may not be blank."]}}]}]}"""
            )
        )
        assertEquals("food.name: too long", parseTandoorErrorDetail("""{"food":{"name":["too long"]}}"""))
    }

    @Test
    fun plainListsDuplicatesAndNonTextValues() {
        assertEquals("first\n\nsecond", parseTandoorErrorDetail("""["first","second","first"]"""))
        assertEquals("name: required", parseTandoorErrorDetail("""{"name":["required"],"id":42,"valid":false}"""))
    }

    @Test
    fun plainTextIsKeptButHtmlAndEmptyBodiesAreIgnored() {
        assertEquals("Server unavailable", parseTandoorErrorDetail("Server unavailable"))
        assertNull(parseTandoorErrorDetail("<html><body>502 Bad Gateway</body></html>"))
        assertNull(parseTandoorErrorDetail("   "))
        assertNull(parseTandoorErrorDetail(null))
    }

    @Test
    fun longDetailsAreCapped() {
        val long = "x".repeat(10_000)
        assertEquals(4_000, parseTandoorErrorDetail("""{"detail":"$long"}""")?.length)
    }

    // -- TandoorRequestState

    @Test
    fun userMessagesAreShownLikeApiErrors() = runTest {
        val state = TandoorRequestState()
        val message = UserMessageException("Recipe name required")

        state.wrapRequest { throw message }

        assertEquals(TandoorRequestStateState.ERROR, state.state)
        assertSame(message, state.error)
    }

    @Test
    fun apiErrorsAreCaughtByRequestState() = runTest {
        val state = TandoorRequestState()
        state.wrapRequest { throw TandoorApiException.Parse(IllegalStateException("broken")) }

        assertEquals(TandoorRequestStateState.ERROR, state.state)
    }

    // -- allauth login (reads cookies from a 401 / 400 via acceptAnyStatus)

    private fun allAuthClient(loginStatus: HttpStatusCode, loginCookie: String?) =
        TandoorClient(TandoorCredentials("https://tandoor.example", username = "u", password = "p")).apply {
            httpClient = HttpClient(MockEngine { request ->
                if(request.url.encodedPath.endsWith("/auth/session")) {
                    respond("", HttpStatusCode.Unauthorized, headersOf(HttpHeaders.SetCookie, "csrftoken=c5rf; Path=/"))
                } else {
                    respond(
                        "{}", loginStatus,
                        if(loginCookie != null) headersOf(HttpHeaders.SetCookie, loginCookie) else headersOf()
                    )
                }
            }) { installTandoor(this@apply) }
        }

    @Test
    fun allAuthLoginReturnsSessionCookie() = runTest {
        val client = allAuthClient(HttpStatusCode.OK, "sessionid=s3ss10n; Path=/")
        assertEquals("sessionid=s3ss10n; csrftoken=c5rf", client.allAuth.login())
    }

    @Test
    fun allAuthLoginWithWrongCredentialsReturnsNull() = runTest {
        val client = allAuthClient(HttpStatusCode.BadRequest, null)
        assertNull(client.allAuth.login())
    }

    @Test
    fun allAuthLoginWhileOfflineReturnsNull() = runTest {
        val client = TandoorClient(TandoorCredentials("https://tandoor.example")).apply {
            httpClient = HttpClient(MockEngine { throw kotlinx.io.IOException("offline") }) { installTandoor(this@apply) }
        }
        assertNull(client.allAuth.login())
    }

    @Test
    fun otherExceptionsAreNotSwallowedByRequestState() = runTest {
        assertFailsWith<IllegalStateException> {
            TandoorRequestState().wrapRequest { throw IllegalStateException("bug") }
        }
    }
}
