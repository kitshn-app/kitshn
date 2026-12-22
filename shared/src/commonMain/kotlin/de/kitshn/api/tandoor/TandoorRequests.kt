package de.kitshn.api.tandoor

import de.kitshn.json
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.forms.FormBuilder
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.readRawBytes
import io.ktor.client.statement.request
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

class TandoorRequestsError(
    val throwable: Throwable?,
    val response: HttpResponse?,
    private val additionalText: String = "",
    val overrideMessage: String? = null,
    /** start of the error response body; Tandoor usually explains the refusal there */
    val responseBody: String? = null
) : Exception(throwable) {
    override val message: String
        get() = overrideMessage ?: ((
                throwable?.message
                    ?: buildString {
                        append("${response?.request?.method?.value} ${response?.request?.url} | ${response?.status}")
                        if(!responseBody.isNullOrBlank()) append(" | $responseBody")
                    }
                ) + additionalText)

    /** HTTP status code if the server answered */
    val statusCode: Int? get() = response?.status?.value

    /** Server answered with 4xx/5xx — reachable, but refused. */
    val isServerRefused: Boolean get() = response != null

    /** No response at all — transport failure (DNS, connect, timeout, TLS, …). */
    val isNetworkFailure: Boolean get() = response == null
}

/** Endpoints are relative to `/api`; a leading `@` makes them relative to the instance root. */
private fun TandoorClient.resolveUrl(endpoint: String) = if(endpoint.startsWith("@")) {
    "${credentials.instanceUrl}/${endpoint.substring(1)}"
} else {
    "${credentials.instanceUrl}/api${endpoint}"
}

// auth, timeouts, logging and error mapping are handled by installTandoor()
suspend fun TandoorClient.reqAny(
    endpoint: String,
    _method: HttpMethod,
    data: Any? = null,
    contentType: ContentType? = null,
    custom: HttpRequestBuilder.() -> Unit = { }
): HttpResponse = httpClient.request {
    url(resolveUrl(endpoint))
    method = _method

    if(data != null && contentType != null) {
        setBody(data.toString())
        contentType(contentType)
    }

    custom()
}

suspend fun TandoorClient.reqArray(
    endpoint: String,
    method: HttpMethod,
    data: JsonArray? = null
): JsonArray {
    return json.decodeFromString(
        reqAny(
            endpoint,
            method,
            data?.toString(),
            ContentType.Application.Json
        ).readRawBytes().decodeToString()
    )
}

suspend fun TandoorClient.reqObject(
    endpoint: String,
    method: HttpMethod,
    data: JsonObject? = null
): JsonObject {
    return json.decodeFromString(
        reqAny(
            endpoint,
            method,
            data?.toString(),
            ContentType.Application.Json
        ).readRawBytes().decodeToString()
    )
}

suspend fun TandoorClient.reqByteArray(
    endpoint: String,
    method: HttpMethod,
    data: JsonObject? = null
): ByteArray {
    return reqAny(endpoint, method, data?.toString(), ContentType.Application.Json).readRawBytes()
}

/** Uploads (AI import, recipe images) use the long timeout — local AI providers can be slow. */
suspend fun TandoorClient.reqMultipart(
    endpoint: String,
    _method: HttpMethod,
    _formData: FormBuilder.() -> Unit
): HttpResponse = reqAny(endpoint, _method) {
    val longTimeout = timeoutSettings.longTimeout
    timeout {
        connectTimeoutMillis = longTimeout
        requestTimeoutMillis = longTimeout
        socketTimeoutMillis = longTimeout
    }

    setBody(MultiPartFormDataContent(formData(_formData)))
}

suspend fun TandoorClient.getObject(endpoint: String) = reqObject(endpoint, HttpMethod.Get)
suspend fun TandoorClient.getArray(endpoint: String) = reqArray(endpoint, HttpMethod.Get)
suspend fun TandoorClient.getByteArray(endpoint: String) = reqByteArray(endpoint, HttpMethod.Get)

suspend fun TandoorClient.postObject(endpoint: String, data: JsonObject) =
    reqObject(endpoint, HttpMethod.Post, data)

suspend fun TandoorClient.putObject(endpoint: String, data: JsonObject) =
    reqObject(endpoint, HttpMethod.Put, data)

suspend fun TandoorClient.postMultipart(endpoint: String, _formData: FormBuilder.() -> Unit) =
    reqMultipart(endpoint, HttpMethod.Post, _formData)

suspend fun TandoorClient.putMultipart(endpoint: String, _formData: FormBuilder.() -> Unit) =
    reqMultipart(endpoint, HttpMethod.Put, _formData)

suspend fun TandoorClient.patchObject(endpoint: String, data: JsonObject) =
    reqObject(endpoint, HttpMethod.Patch, data)

suspend fun TandoorClient.delete(endpoint: String) =
    reqAny(endpoint, HttpMethod.Delete)
