package de.kitshn.api.tandoor

import co.touchlab.kermit.Logger
import de.kitshn.platformDetails
import de.kitshn.util.json
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.HttpResponseValidator
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.serialization.ContentConvertException
import io.ktor.serialization.kotlinx.json.json
import io.ktor.util.AttributeKey
import io.ktor.util.Attributes
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private const val TAG = "TandoorHttp"
// kept whole for parsing (field errors of large recipes get long); log lines only get an excerpt
private const val MAX_ERROR_BODY_LENGTH = 64_000
private const val MAX_LOGGED_BODY_LENGTH = 1_000

/**
 * Everything kitshn needs on top of the platform engine (TLS / mTLS live in
 * [createTandoorHttpClient]): JSON, auth, timeouts, logging and error mapping.
 *
 * Auth headers and online/offline reporting only apply to requests against the
 * configured Tandoor instance, so the same client can load third-party images
 * (Coil) without leaking credentials.
 */
internal fun HttpClientConfig<*>.installTandoor(client: TandoorClient) {
    install(HttpTimeout)
    install(ContentNegotiation) { json(json) }
    install(TandoorRequestPlugin) { this.client = client }

    HttpResponseValidator {
        validateResponse { response ->
            val request = response.call.request
            if(!client.isInstanceRequest(request.url)) return@validateResponse

            // 4xx/5xx still means Tandoor answered — server reachable, just refused.
            client.reportCallSuccess()

            val status = response.status.value
            val millis = request.attributes.elapsedMillis()
            if(status < 400) {
                Logger.d(TAG) { TandoorHttpLog.response(request.method.value, request.url, status, millis) }
                return@validateResponse
            }

            val body = runCatching { response.bodyAsText().take(MAX_ERROR_BODY_LENGTH) }.getOrNull()
            Logger.w(TAG) {
                TandoorHttpLog.response(request.method.value, request.url, status, millis, body?.take(MAX_LOGGED_BODY_LENGTH))
            }
            if(request.attributes.contains(AcceptAnyStatusKey)) return@validateResponse

            throw TandoorApiException.Http(response.status, request.method, request.url.encodedPath, body)
        }

        handleResponseExceptionWithRequest { cause, request ->
            if(cause is TandoorApiException || cause is CancellationException) return@handleResponseExceptionWithRequest
            if(!client.isInstanceRequest(request.url)) return@handleResponseExceptionWithRequest

            // Tandoor answered, but the body couldn't be read (body<T>()) — not a connectivity problem
            if(cause is SerializationException || cause is ContentConvertException) {
                throw TandoorApiException.Parse(cause)
            }

            Logger.w(TAG) {
                TandoorHttpLog.failure(request.method.value, request.url, request.attributes.elapsedMillis(), cause)
            }
            client.reportCallNetworkFailure()
            throw TandoorApiException.Network(cause.toNetworkFailureKind(), cause)
        }
    }
}

internal class TandoorRequestPluginConfig {
    var client: TandoorClient? = null
}

/** Default timeout, auth headers and request start (for logging durations). */
internal val TandoorRequestPlugin = createClientPlugin("TandoorRequest", ::TandoorRequestPluginConfig) {
    val client = requireNotNull(pluginConfig.client) { "TandoorRequestPlugin needs a client" }

    onRequest { request, _ ->
        // read on every request so TandoorClient.configureTimeouts applies without a new client
        if(request.getCapabilityOrNull(HttpTimeoutCapability) == null) {
            val timeout = client.timeoutSettings.shortTimeout
            request.timeout {
                connectTimeoutMillis = timeout
                requestTimeoutMillis = timeout
                socketTimeoutMillis = timeout
            }
        }

        val url = request.url.build()
        if(!client.isInstanceRequest(url)) return@onRequest

        request.attributes.put(RequestStartKey, TimeSource.Monotonic.markNow())
        Logger.d(TAG) { TandoorHttpLog.request(request.method.value, url) }
        request.headers.applyTandoorAuth(client.credentials)
    }
}

private val RequestStartKey = AttributeKey<TimeMark>("TandoorRequestStart")
private val AcceptAnyStatusKey = AttributeKey<Unit>("TandoorAcceptAnyStatus")

/**
 * Lets the caller inspect 4xx/5xx responses itself instead of getting a
 * [TandoorApiException.Http] (e.g. the allauth login reads cookies from a 401).
 */
fun HttpRequestBuilder.acceptAnyStatus() {
    attributes.put(AcceptAnyStatusKey, Unit)
}

private fun Attributes.elapsedMillis(): Long? = getOrNull(RequestStartKey)?.elapsedNow()?.inWholeMilliseconds

/**
 * Log lines for requests to the Tandoor instance. Release builds can forward logs to crash
 * reporting (e.g. Bugsnag breadcrumbs on iOS), so outside of debug builds only method, path,
 * status, duration and exception type are logged — never host, query, response body or
 * exception messages (those often contain the hostname).
 */
internal object TandoorHttpLog {
    fun request(method: String, url: Url, debug: Boolean = platformDetails.debug) =
        "→ $method ${url.target(debug)}"

    fun response(
        method: String,
        url: Url,
        status: Int,
        millis: Long?,
        body: String? = null,
        debug: Boolean = platformDetails.debug
    ) = buildString {
        append("← $status $method ${url.target(debug)}${duration(millis)}")
        if(debug && !body.isNullOrBlank()) append(": $body")
    }

    fun failure(method: String, url: Url, millis: Long?, cause: Throwable, debug: Boolean = platformDetails.debug) =
        buildString {
            append("✕ $method ${url.target(debug)}${duration(millis)}: ${cause::class.simpleName}")
            if(debug && cause.message != null) append(": ${cause.message}")
        }

    private fun duration(millis: Long?) = if(millis != null) " ($millis ms)" else ""

    private fun Url.target(debug: Boolean) =
        if(debug && encodedQuery.isNotEmpty()) "$encodedPath?$encodedQuery" else encodedPath
}

/** Headers set explicitly on a request (e.g. the allauth login) take precedence. */
internal fun HeadersBuilder.applyTandoorAuth(credentials: TandoorCredentials) {
    val auth = buildMap {
        credentials.token?.let { put(HttpHeaders.Authorization, "Bearer ${it.token}") }

        credentials.cookie?.let { cookie ->
            put(HttpHeaders.Cookie, cookie)
            cookie.csrfToken()?.let { put("X-CSRFTOKEN", it) }
        }

        credentials.customHeaders.forEach { put(it.field, it.value) }
        put(HttpHeaders.Referrer, credentials.instanceUrl)
    }

    auth.forEach { (name, value) -> if(!contains(name)) set(name, value) }
}

internal fun String.csrfToken(): String? = split(";")
    .map { it.trim() }
    .firstOrNull { it.startsWith("csrftoken=") }
    ?.removePrefix("csrftoken=")
    ?.takeIf { it.isNotEmpty() }
