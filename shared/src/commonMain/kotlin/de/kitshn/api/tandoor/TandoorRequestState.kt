package de.kitshn.api.tandoor

import de.kitshn.repo.LocalEditException
import de.kitshn.repo.LocalEditIssue
import kitshn.shared.generated.resources.Res
import kitshn.shared.generated.resources.local_edit_invalid_name
import kitshn.shared.generated.resources.local_edit_ambiguous_name
import kitshn.shared.generated.resources.local_edit_invalid_amount
import kitshn.shared.generated.resources.local_edit_missing_reference
import kitshn.shared.generated.resources.local_edit_inactive_scope
import kitshn.shared.generated.resources.local_edit_awaiting_sync
import org.jetbrains.compose.resources.getString

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import co.touchlab.kermit.Logger
import de.kitshn.ui.component.icons.IconWithStateState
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

class TandoorRequestState {
    var state by mutableStateOf(TandoorRequestStateState.IDLE)
    var error by mutableStateOf<TandoorRequestsError?>(null)

    suspend fun <T> wrapRequest(request: suspend () -> T): T? {
        error = null
        state = TandoorRequestStateState.LOADING

        try {
            val value = request()
            state = TandoorRequestStateState.SUCCESS

            return value
        } catch(e: CancellationException) {
            throw e
        } catch (e: LocalEditException) {
            val message = getString(when (e.issue) {
                LocalEditIssue.INVALID_NAME -> Res.string.local_edit_invalid_name
                LocalEditIssue.AMBIGUOUS_NAME -> Res.string.local_edit_ambiguous_name
                LocalEditIssue.INVALID_AMOUNT -> Res.string.local_edit_invalid_amount
                LocalEditIssue.MISSING_REFERENCE -> Res.string.local_edit_missing_reference
                LocalEditIssue.INACTIVE_SCOPE -> Res.string.local_edit_inactive_scope
                LocalEditIssue.AWAITING_SYNC -> Res.string.local_edit_awaiting_sync
            })
            error = TandoorRequestsError(null, null, overrideMessage = message)
            state = TandoorRequestStateState.ERROR
        } catch(e: TandoorRequestsError) {
            Logger.e("TandoorRequestState.kt", e)
            Logger.e("TandoorRequestState.kt", e.throwable)
            error = e
            state = TandoorRequestStateState.ERROR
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

@Composable
fun rememberTandoorRequestState(): TandoorRequestState {
    return remember { TandoorRequestState() }
}