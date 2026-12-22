package de.kitshn.api.tandoor

import de.kitshn.util.isTlsException
import de.kitshn.util.json
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Everything that can go wrong talking to the Tandoor API.
 *
 * - [Network]: Tandoor wasn't reached at all (offline, timeout, TLS, DNS, …)
 * - [Http]: Tandoor answered with 4xx/5xx
 * - [Parse]: Tandoor answered, but the response couldn't be read
 */
sealed class TandoorApiException(override val message: String, cause: Throwable? = null) : Exception(message, cause) {

    /** No response at all — transport failure (DNS, connect, timeout, TLS, …). */
    val isNetworkFailure: Boolean get() = this is Network

    /** Server answered with 4xx/5xx — reachable, but refused. */
    val isServerRefused: Boolean get() = this is Http

    /** HTTP status code if the server answered with an error */
    val statusCode: Int? get() = (this as? Http)?.status?.value

    class Network(
        val kind: Kind,
        cause: Throwable
    ) : TandoorApiException("$kind: ${cause::class.simpleName}: ${cause.message}", cause) {
        enum class Kind { TIMEOUT, TLS, UNREACHABLE }
    }

    class Http(
        val status: HttpStatusCode,
        val method: HttpMethod,
        /** path only — the instance host is deliberately left out (messages end up in crash reports) */
        val path: String,
        /** start of the error response body */
        val responseBody: String? = null
    ) : TandoorApiException(describe(status, method, path, responseBody)) {

        /** readable explanation from Tandoor (Django REST Framework `detail` / field errors), if any */
        val detail: String? get() = parseTandoorErrorDetail(responseBody)

        /** session/token expired or missing permissions */
        val isAuthError: Boolean
            get() = status == HttpStatusCode.Unauthorized || status == HttpStatusCode.Forbidden
    }

    class Parse(cause: Throwable) : TandoorApiException(
        "Unexpected response: ${cause::class.simpleName}: ${cause.message}",
        cause
    )

    internal companion object {
        fun describe(status: HttpStatusCode, method: HttpMethod, path: String, responseBody: String?) =
            buildString {
                append("${method.value} $path → ${status.value} ${status.description}")
                (parseTandoorErrorDetail(responseBody) ?: responseBody?.takeIf { it.isNotBlank() })
                    ?.let { append(": $it") }
            }
    }
}

internal fun Throwable.toNetworkFailureKind(): TandoorApiException.Network.Kind {
    val chain = generateSequence(this) { it.cause }
    return when {
        isTlsException -> TandoorApiException.Network.Kind.TLS
        chain.any {
            it is HttpRequestTimeoutException || it is ConnectTimeoutException || it is SocketTimeoutException
        } -> TandoorApiException.Network.Kind.TIMEOUT
        else -> TandoorApiException.Network.Kind.UNREACHABLE
    }
}

/**
 * Django REST Framework errors come as `{"detail": "…"}`, as field errors
 * (`{"name": ["This field is required."]}`) or as a plain list of messages.
 */
internal fun parseTandoorErrorDetail(body: String?): String? {
    if(body.isNullOrBlank()) return null
    val element = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return null

    fun messages(value: Any?): List<String> = when(value) {
        is JsonPrimitive -> listOf(value.content)
        is JsonArray -> value.flatMap { messages(it) }
        is JsonObject -> value.values.flatMap { messages(it) }
        else -> emptyList()
    }

    return when(element) {
        is JsonObject -> {
            (element["detail"] as? JsonPrimitive)?.content ?: element.entries.joinToString("\n") { (field, value) ->
                val text = messages(value).joinToString(" ")
                if(field == "non_field_errors") text else "$field: $text"
            }
        }
        is JsonArray -> messages(element).joinToString("\n")
        else -> null
    }?.takeIf { it.isNotBlank() }
}
