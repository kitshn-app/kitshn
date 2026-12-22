package de.kitshn.ui.message

import de.kitshn.api.tandoor.TandoorApiException

/** Something the user should be told about, shown by [UserMessageHost]. */
sealed interface UserMessage {

    /** messages with the same key are merged / not repeated during [cooldownMillis] */
    val key: String

    val style: UserMessageStyle

    /** how long a message with the same [key] stays suppressed after it was shown */
    val cooldownMillis: Long

    /**
     * A failed Tandoor request.
     * @param background happened during background sync instead of a user action
     */
    data class ApiFailure(
        val error: TandoorApiException,
        val background: Boolean = false
    ) : UserMessage {

        override val key: String = when(error) {
            is TandoorApiException.Network -> "network-${error.kind}"
            is TandoorApiException.Http -> if(error.isAuthError) "auth" else "http-${error.status.value}-${error.path}"
            is TandoorApiException.Parse -> "parse-${error.message}"
        }

        override val style: UserMessageStyle = when(error) {
            is TandoorApiException.Network ->
                if(error.kind == TandoorApiException.Network.Kind.TLS) UserMessageStyle.SHEET else UserMessageStyle.SNACKBAR

            is TandoorApiException.Http, is TandoorApiException.Parse -> UserMessageStyle.SHEET
        }

        override val cooldownMillis: Long = when {
            // offline: one hint is enough, the offline indicator stays visible
            error is TandoorApiException.Network -> 30_000L
            // background sync retries regularly, don't show the same problem every time
            background -> 10 * 60_000L
            else -> 0L
        }
    }

    /** A plain hint for the user, see [de.kitshn.api.tandoor.UserMessageException]. */
    data class Hint(val text: String) : UserMessage {
        override val key: String = "hint-$text"
        override val style: UserMessageStyle = UserMessageStyle.SNACKBAR
        override val cooldownMillis: Long = 0L
    }
}

enum class UserMessageStyle {
    /** short, unobtrusive (offline, hints) */
    SNACKBAR,

    /** needs to be read or reported (refusals, server errors, unexpected responses), see [TandoorErrorSheet] */
    SHEET
}
