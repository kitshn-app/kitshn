package de.kitshn.api.tandoor.route

import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorApiException
import de.kitshn.api.tandoor.acceptAnyStatus
import de.kitshn.api.tandoor.reqAny
import io.ktor.client.plugins.cookies.get
import io.ktor.client.request.headers
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.setCookie
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Uses django-allauth headless API (https://docs.allauth.org/en/latest/headless/),
 * which replaces Tandoor's outdated `api-token-auth` endpoint.
 *
 * This deliberately drives the "browser" client, not the "app" client: the
 * X-Session-Token header does not work for auth (yet), so the cookie approach
 * is used instead.
 */
class TandoorAllAuthRoute(client: TandoorClient) : TandoorBaseRoute(client) {

    /** Returns a `credentials.cookie`-compatible cookie string on success, `null` on invalid credentials. */
    suspend fun login(): String? = try {
        loginOrNull()
    } catch(_: TandoorApiException) {
        // unreachable server or unreadable answer — reported like invalid credentials, as before
        null
    }

    private suspend fun loginOrNull(): String? {
        // Django's CSRF middleware requires a token to already be present
        // before it'll accept the login POST below, so prime one first.
        // Unauthenticated sessions answer 401, but still set the csrftoken cookie.
        val csrfResponse = client.reqAny("@_allauth/browser/v1/auth/session", HttpMethod.Get) {
            acceptAnyStatus()
        }

        val csrfToken = csrfResponse.setCookie()["csrftoken"]?.value ?: return null

        val obj = buildJsonObject {
            put("username", client.credentials.username)
            put("password", client.credentials.password)
        }

        // wrong credentials answer 400 without a session cookie
        val loginResponse = client.reqAny(
            endpoint = "@_allauth/browser/v1/auth/login",
            _method = HttpMethod.Post,
            data = obj.toString(),
            contentType = ContentType.Application.Json,
            custom = {
                acceptAnyStatus()
                headers {
                    append("Cookie", "csrftoken=$csrfToken")
                    append("X-CSRFToken", csrfToken)
                }
            }
        )

        val cookies = loginResponse.setCookie()
        val sessionId = cookies["sessionid"]?.value ?: return null
        val newCsrfToken = cookies["csrftoken"]?.value ?: csrfToken

        return "sessionid=$sessionId; csrftoken=$newCsrfToken"
    }

}
