package de.kitshn.api.tandoor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import co.touchlab.kermit.Logger
import de.kitshn.ui.component.icons.IconWithStateState
import de.kitshn.ui.message.UserMessageCenter
import de.kitshn.ui.message.defaultUserMessageCenter
import de.kitshn.ui.state.ErrorLoadingSuccessState
import kotlin.coroutines.cancellation.CancellationException

enum class TandoorRequestStateState {
    IDLE,
    LOADING,
    ERROR,
    SUCCESS;

    fun toIconWithState(): IconWithStateState {
        return when(this) {
            IDLE -> IconWithStateState.DEFAULT
            LOADING -> IconWithStateState.LOADING
            ERROR -> IconWithStateState.ERROR
            SUCCESS -> IconWithStateState.SUCCESS
        }
    }

    fun toErrorLoadingSuccessState(): ErrorLoadingSuccessState {
        return when(this) {
            IDLE -> ErrorLoadingSuccessState.SUCCESS
            LOADING -> ErrorLoadingSuccessState.LOADING
            ERROR -> ErrorLoadingSuccessState.ERROR
            SUCCESS -> ErrorLoadingSuccessState.SUCCESS
        }
    }
}

/**
 * A message for the user that isn't an API failure (e.g. "recipe name required"), shown in the
 * same error dialog as [TandoorApiException]s when thrown inside [TandoorRequestState.wrapRequest].
 */
class UserMessageException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Loading/error/success state of a request for the UI (icons, placeholders, haptics).
 *
 * Errors are reported to the central [UserMessageCenter] and shown by its host at the app root.
 * Pass `reportErrors = false` where the error is shown inline (e.g. under a text field) or the
 * request is optional background work whose failure the user doesn't need to know about.
 */
class TandoorRequestState(
    private val reportErrors: Boolean = true,
    private val messages: UserMessageCenter? = null
) {
    var state by mutableStateOf(TandoorRequestStateState.IDLE)

    /** a [TandoorApiException] or [UserMessageException] */
    var error by mutableStateOf<Exception?>(null)

    suspend fun <T> wrapRequest(request: suspend () -> T): T? {
        error = null
        state = TandoorRequestStateState.LOADING

        try {
            val value = request()
            state = TandoorRequestStateState.SUCCESS

            return value
        } catch(e: CancellationException) {
            throw e
        } catch(e: TandoorApiException) {
            // network failures are already logged by the http client
            if(e !is TandoorApiException.Network) Logger.w("TandoorRequestState.kt", e)
            error = e
            state = TandoorRequestStateState.ERROR
            if(reportErrors) (messages ?: defaultUserMessageCenter())?.report(e)
        } catch(e: UserMessageException) {
            error = e
            state = TandoorRequestStateState.ERROR
            if(reportErrors) (messages ?: defaultUserMessageCenter())?.report(e)
        }

        return null
    }

    fun reset() {
        state = TandoorRequestStateState.IDLE
        error = null
    }

    @Composable
    fun LoadingStateAdapter(
        onChange: (state: ErrorLoadingSuccessState) -> Unit
    ) {
        LaunchedEffect(state) {
            if(state == TandoorRequestStateState.IDLE) return@LaunchedEffect
            onChange(state.toErrorLoadingSuccessState())
        }
    }
}

/** @param reportErrors `false` if the error is shown inline instead of by the central message host */
@Composable
fun rememberTandoorRequestState(reportErrors: Boolean = true): TandoorRequestState {
    return remember { TandoorRequestState(reportErrors) }
}