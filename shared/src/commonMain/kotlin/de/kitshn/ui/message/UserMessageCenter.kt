package de.kitshn.ui.message

import de.kitshn.api.tandoor.TandoorApiException
import de.kitshn.api.tandoor.UserMessageException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.koin.mp.KoinPlatform
import kotlin.time.Clock

/**
 * Central queue of [UserMessage]s. Anything (request states, ViewModels, background sync) reports
 * here; the single [UserMessageHost] at the app root shows them one after another.
 *
 * Messages with the same key are merged while queued and suppressed for their cooldown after
 * being shown, so e.g. ten failed requests while offline only produce one hint.
 */
class UserMessageCenter(
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() }
) {

    private data class State(
        val queue: List<UserMessage> = emptyList(),
        /** key -> time it was last dismissed */
        val lastShown: Map<String, Long> = emptyMap()
    )

    private val state = MutableStateFlow(State())

    private val _messages = MutableStateFlow<List<UserMessage>>(emptyList())

    /** queued messages, the first one is currently shown */
    val messages: StateFlow<List<UserMessage>> = _messages.asStateFlow()

    fun report(message: UserMessage) {
        state.update { current ->
            val suppressed = current.queue.any { it.key == message.key } ||
                    current.lastShown[message.key]?.let { now() - it < message.cooldownMillis } == true

            if(suppressed) current else current.copy(queue = current.queue + message)
        }
        _messages.value = state.value.queue
    }

    fun report(error: TandoorApiException, background: Boolean = false) =
        report(UserMessage.ApiFailure(error, background))

    fun report(hint: UserMessageException) = report(UserMessage.Hint(hint.message.orEmpty()))

    /** Forgets when messages were last shown, so they appear again right away (debug menu). */
    fun resetCooldowns() {
        state.update { it.copy(lastShown = emptyMap()) }
    }

    fun dismiss(message: UserMessage) {
        state.update { current ->
            current.copy(
                queue = current.queue - message,
                lastShown = current.lastShown + (message.key to now())
            )
        }
        _messages.value = state.value.queue
    }
}

/** The app-wide instance from Koin, or `null` where Koin isn't started (e.g. unit tests). */
internal fun defaultUserMessageCenter(): UserMessageCenter? =
    KoinPlatform.getKoinOrNull()?.getOrNull<UserMessageCenter>()
