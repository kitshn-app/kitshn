package de.kitshn.api.tandoor

import de.kitshn.util.isTlsException
import de.kitshn.util.json
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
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
        /** the error response body (up to 64 KB), see [detail] */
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
                (parseTandoorErrorDetail(responseBody) ?: responseBody?.takeIf { it.isNotBlank() }?.take(1000))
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

private const val MAX_ERROR_DETAIL_LENGTH = 4_000

/** keys whose messages are shown on their own, without a field path */
private val PREFERRED_ERROR_KEYS = listOf("msg", "detail", "non_field_errors")

/**
 * Turns a Tandoor error body into a readable explanation:
 * - `{"msg": "…"}` / `{"detail": "…"}` / `{"non_field_errors": […]}` → the message(s) as is
 * - field errors → one line per field with its full path, e.g.
 *   `steps.0.ingredients.0.food.name: This field may not be blank.`
 * - plain text bodies are kept, HTML error pages are ignored
 *
 * Based on the parser from kitshn-app/kitshn#468 by diegokhorinis.
 */
internal fun parseTandoorErrorDetail(body: String?): String? {
    val trimmed = body?.trim().orEmpty()
    if(trimmed.isEmpty()) return null

    val messages = try {
        val element = json.parseToJsonElement(trimmed)
        val preferred = PREFERRED_ERROR_KEYS.flatMap { key ->
            (element as? JsonObject)?.get(key)?.let(::collectErrorValues).orEmpty()
        }
        preferred.ifEmpty { collectErrorPaths(element, path = "") }
    } catch(_: SerializationException) {
        if(trimmed.startsWith("<")) return null
        listOf(trimmed)
    }

    return messages
        .distinct()
        .joinToString("\n\n")
        .take(MAX_ERROR_DETAIL_LENGTH)
        .ifBlank { null }
}

/** Tandoor flags some error responses with `"error": true` next to the actual message */
private fun isErrorFlag(key: String, value: JsonElement) =
    key == "error" && value is JsonPrimitive && !value.isString

private fun collectErrorValues(element: JsonElement): List<String> = when(element) {
    is JsonPrimitive -> if(element.isString && element.content.isNotBlank()) listOf(element.content) else emptyList()
    is JsonArray -> element.flatMap(::collectErrorValues)
    is JsonObject -> element.entries.flatMap { (key, value) ->
        if(isErrorFlag(key, value)) emptyList() else collectErrorValues(value)
    }
}

private fun collectErrorPaths(element: JsonElement, path: String): List<String> = when(element) {
    is JsonPrimitive -> if(element.isString && element.content.isNotBlank()) {
        listOf(if(path.isBlank()) element.content else "$path: ${element.content}")
    } else {
        emptyList()
    }

    is JsonArray -> element.flatMapIndexed { index, value ->
        // a field's messages are a flat list; nested objects (e.g. steps) need their index
        val nextPath = when {
            value is JsonPrimitive -> path
            path.isBlank() -> "[$index]"
            else -> "$path.$index"
        }
        collectErrorPaths(value, nextPath)
    }

    is JsonObject -> element.entries.flatMap { (key, value) ->
        if(isErrorFlag(key, value)) emptyList()
        else collectErrorPaths(value, if(path.isBlank()) key else "$path.$key")
    }
}
