package de.kitshn.api.tandoor.route

import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorRequestsError
import de.kitshn.api.tandoor.delete
import de.kitshn.api.tandoor.getObject
import de.kitshn.api.tandoor.patchObject
import de.kitshn.api.tandoor.postObject
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonObject

/** JSON resource operations that preserve which fields Tandoor actually returned. */
internal class TandoorJsonResourceRoute(client: TandoorClient, private val endpoint: String) : TandoorBaseRoute(client) {
    suspend fun page(page: Int, size: Int, query: String?) =
        listPage<JsonObject>(endpoint, page, size, query)

    suspend fun fetch(id: Int): JsonObject? =
        ifPresent { client.getObject("${endpoint}$id/") }

    suspend fun create(payload: JsonObject) = client.postObject(endpoint, payload)

    suspend fun update(id: Int, payload: JsonObject) = client.patchObject("${endpoint}$id/", payload)

    suspend fun remove(id: Int) {
        ifPresent { client.delete("${endpoint}$id/") }
    }

    private suspend inline fun <T> ifPresent(request: () -> T): T? =
        try {
            request()
        } catch (error: TandoorRequestsError) {
            if (error.response?.status == HttpStatusCode.NotFound) null else throw error
        }
}
