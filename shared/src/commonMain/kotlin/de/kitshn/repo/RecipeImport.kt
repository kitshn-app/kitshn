package de.kitshn.repo

import co.touchlab.kermit.Logger
import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.model.recipe.TandoorRecipeFromSource
import de.kitshn.api.tandoor.route.TandoorAIProvider
import de.kitshn.session.TandoorSession
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import kotlinx.io.IOException
import kotlin.io.encoding.Base64

/** Data access for importing recipes (AI import, images of imported posts). */
interface RecipeImportRepo {

    /** the space's default AI provider, `null` if none is set */
    suspend fun defaultAiProvider(): TandoorAIProvider?

    /** Tandoor's AI import for [text], see [TandoorRecipeFromSource.error] and [TandoorRecipeFromSource.recipeId] */
    suspend fun importWithAi(text: String, aiProviderId: Int): TandoorRecipeFromSource

    /** Downloads an image (`http(s)` or `data:` URL) of an imported post. `null` if it's unusable. */
    suspend fun downloadImage(url: String): ByteArray?
}

class TandoorRecipeImportRepo(
    private val session: TandoorSession,
    /** plain client: these requests go to social media CDNs, they must not carry Tandoor credentials */
    private val imageHttpClient: HttpClient = HttpClient {
        followRedirects = true
        install(HttpTimeout) { requestTimeoutMillis = IMAGE_TIMEOUT_MS }
    }
) : RecipeImportRepo {

    private val client: TandoorClient
        get() = checkNotNull(session.client) { "Recipe import used while signed out" }

    override suspend fun defaultAiProvider(): TandoorAIProvider? =
        client.space.current().ai_default_provider

    override suspend fun importWithAi(text: String, aiProviderId: Int): TandoorRecipeFromSource =
        client.aiImport.fetch(aiProviderId = aiProviderId, file = null, text = text)

    override suspend fun downloadImage(url: String): ByteArray? {
        if(url.isBlank()) return null
        if(url.startsWith("data:", ignoreCase = true)) return decodeDataUrl(url)

        if(!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            Logger.w(TAG) { "Skipping image with unsupported scheme: ${url.take(64)}" }
            return null
        }

        return try {
            val response = imageHttpClient.get(url)
            if(!response.status.isSuccess()) {
                Logger.w(TAG) { "Couldn't download image: HTTP ${response.status.value}" }
                return null
            }

            if((response.contentLength() ?: 0L) > MAX_IMAGE_BYTES) {
                Logger.w(TAG) { "Skipping oversized image (${response.contentLength()} bytes)" }
                return null
            }

            response.bodyAsBytes().takeIf { it.size in 1..MAX_IMAGE_BYTES }
        } catch(e: IOException) {
            // includes timeouts; the recipe is imported without the image then
            Logger.w(TAG, e) { "Couldn't download image" }
            null
        }
    }

    private fun decodeDataUrl(url: String): ByteArray? {
        val payload = url.substringAfter(",", missingDelimiterValue = "").trim()
        if(payload.isBlank()) return null
        if(payload.length > MAX_DATA_URL_CHARS) {
            Logger.w(TAG) { "Skipping oversized data: URL image (${payload.length} chars)" }
            return null
        }

        return try {
            Base64.decode(payload)
        } catch(e: IllegalArgumentException) {
            Logger.w(TAG, e) { "Couldn't decode data: URL image" }
            null
        }
    }

    private companion object {
        const val TAG = "RecipeImportRepo"
        const val MAX_IMAGE_BYTES = 10 * 1024 * 1024
        const val MAX_DATA_URL_CHARS = 15_000_000
        const val IMAGE_TIMEOUT_MS = 20_000L
    }
}
