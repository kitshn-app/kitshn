package de.kitshn.ui.message

import de.kitshn.api.tandoor.TandoorApiException
import de.kitshn.api.tandoor.TandoorApiException.Network.Kind
import de.kitshn.api.tandoor.TandoorRequestState
import de.kitshn.api.tandoor.UserMessageException
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class UserMessageCenterTest {

    private var time = 0L
    private val center = UserMessageCenter(now = { time })

    private fun offline() = TandoorApiException.Network(Kind.UNREACHABLE, IOException("offline"))
    private fun http(status: HttpStatusCode, path: String = "/api/recipe/1/") =
        TandoorApiException.Http(status, HttpMethod.Patch, path, """{"detail":"nope"}""")

    // -- merging and cooldown

    @Test
    fun identicalMessagesAreMergedWhileQueued() {
        repeat(10) { center.report(offline()) }
        assertEquals(1, center.messages.value.size)
    }

    @Test
    fun offlineHintIsNotRepeatedWithinItsCooldown() {
        center.report(offline())
        center.dismiss(center.messages.value.single())

        time += 10_000
        center.report(offline())
        assertTrue(center.messages.value.isEmpty(), "suppressed within 30 s")

        time += 30_000
        center.report(offline())
        assertEquals(1, center.messages.value.size)
    }

    @Test
    fun userActionErrorsAreShownEveryTime() {
        center.report(http(HttpStatusCode.BadRequest))
        center.dismiss(center.messages.value.single())

        center.report(http(HttpStatusCode.BadRequest))
        assertEquals(1, center.messages.value.size)
    }

    @Test
    fun backgroundSyncErrorsStayQuietForTenMinutes() {
        center.report(http(HttpStatusCode.Unauthorized), background = true)
        center.dismiss(center.messages.value.single())

        time += 5 * 60_000
        center.report(http(HttpStatusCode.Unauthorized, path = "/api/food/"), background = true)
        assertTrue(center.messages.value.isEmpty())

        time += 6 * 60_000
        center.report(http(HttpStatusCode.Unauthorized), background = true)
        assertEquals(1, center.messages.value.size)
    }

    @Test
    fun differentMessagesQueueUpInOrder() {
        center.report(http(HttpStatusCode.BadRequest))
        center.report(offline())

        val (first, second) = center.messages.value
        assertIs<TandoorApiException.Http>((first as UserMessage.ApiFailure).error)
        center.dismiss(first)
        assertEquals(listOf(second), center.messages.value)
    }

    @Test
    fun resetCooldownsShowsMessagesAgainRightAway() {
        center.report(offline())
        center.dismiss(center.messages.value.single())

        center.resetCooldowns()
        center.report(offline())
        assertEquals(1, center.messages.value.size)
    }

    // -- presentation

    @Test
    fun offlineAndTimeoutAreSnackbarsButTlsIsASheet() {
        assertEquals(UserMessageStyle.SNACKBAR, UserMessage.ApiFailure(offline()).style)
        assertEquals(
            UserMessageStyle.SNACKBAR,
            UserMessage.ApiFailure(TandoorApiException.Network(Kind.TIMEOUT, IOException())).style
        )
        assertEquals(
            UserMessageStyle.SHEET,
            UserMessage.ApiFailure(TandoorApiException.Network(Kind.TLS, IOException())).style
        )
    }

    @Test
    fun refusalsAndUnexpectedResponsesAreSheets() {
        assertEquals(UserMessageStyle.SHEET, UserMessage.ApiFailure(http(HttpStatusCode.BadRequest)).style)
        assertEquals(UserMessageStyle.SHEET, UserMessage.ApiFailure(http(HttpStatusCode.InternalServerError)).style)
        assertEquals(
            UserMessageStyle.SHEET,
            UserMessage.ApiFailure(TandoorApiException.Parse(IllegalStateException())).style
        )
        assertEquals(UserMessageStyle.SNACKBAR, UserMessage.Hint("Recipe name required").style)
    }

    @Test
    fun authErrorsShareOneKeyAcrossEndpoints() {
        assertEquals(
            UserMessage.ApiFailure(http(HttpStatusCode.Forbidden, "/api/a/")).key,
            UserMessage.ApiFailure(http(HttpStatusCode.Unauthorized, "/api/b/")).key
        )
    }

    // -- TandoorRequestState

    @Test
    fun requestStateReportsErrors() = runTest {
        TandoorRequestState(messages = center).wrapRequest { throw http(HttpStatusCode.BadRequest) }
        TandoorRequestState(messages = center).wrapRequest { throw UserMessageException("Recipe name required") }

        val (failure, hint) = center.messages.value
        assertIs<UserMessage.ApiFailure>(failure)
        assertEquals(UserMessage.Hint("Recipe name required"), hint)
    }

    @Test
    fun requestStateCanStayQuiet() = runTest {
        TandoorRequestState(reportErrors = false, messages = center).wrapRequest { throw offline() }
        assertTrue(center.messages.value.isEmpty())
    }
}
