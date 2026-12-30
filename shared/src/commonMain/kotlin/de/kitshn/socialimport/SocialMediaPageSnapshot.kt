package de.kitshn.socialimport

import co.touchlab.kermit.Logger
import com.multiplatform.webview.web.WebViewNavigator
import de.kitshn.util.json
import kitshn.shared.generated.resources.Res
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * Raw data of a loaded post page, collected by `files/social_media_import_script.js`.
 * Parsed by [SocialMediaExtractor].
 */
@Serializable
data class SocialMediaPageSnapshot(
    /** URL the WebView ended up on (after redirects, e.g. to a login or consent page) */
    val url: String = "",
    val title: String? = null,
    /** `<meta>` tags by `property` or `name` */
    val meta: Map<String, String> = emptyMap(),
    /** contents of `application/ld+json` scripts */
    val jsonLd: List<String> = emptyList(),
    /** contents of `application/json` scripts that likely hold post data */
    val dataScripts: List<String> = emptyList(),
    /** data from JS globals, e.g. `youtubeVideoDetails` */
    val globals: Map<String, String> = emptyMap()
)

/**
 * Parses what the WebView returned for the snapshot script: a JSON object, or (WKWebView, see the
 * script) a JSON string containing one. `null` if the page couldn't be read (yet).
 */
fun parseSocialMediaPageSnapshot(response: String?): SocialMediaPageSnapshot? {
    var raw = response?.trim() ?: return null

    if(raw.startsWith("\"")) {
        raw = try {
            (json.parseToJsonElement(raw) as? JsonPrimitive)?.contentOrNull?.trim() ?: return null
        } catch(e: SerializationException) {
            return null
        }
    }

    if(!raw.startsWith("{")) return null

    return try {
        json.decodeFromString<SocialMediaPageSnapshot>(raw)
    } catch(e: SerializationException) {
        Logger.w("SocialMediaPageSnapshot.kt", e) { "Couldn't read page snapshot" }
        null
    } catch(e: IllegalArgumentException) {
        Logger.w("SocialMediaPageSnapshot.kt", e) { "Couldn't read page snapshot" }
        null
    }
}

/** Runs the snapshot script in the WebView's current page. */
suspend fun WebViewNavigator.captureSocialMediaPageSnapshot(): SocialMediaPageSnapshot? {
    val js = Res.readBytes("files/social_media_import_script.js").decodeToString()

    val response = suspendCoroutine { cont ->
        evaluateJavaScript(script = js, callback = { cont.resume(it) })
    }

    return parseSocialMediaPageSnapshot(response)
}
