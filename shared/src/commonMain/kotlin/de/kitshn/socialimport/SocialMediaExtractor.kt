package de.kitshn.socialimport

import de.kitshn.util.json
import io.ktor.http.Url
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** What was read from a post. */
data class SocialMediaPost(
    val platform: SocialMediaPlatform?,
    val caption: String,
    /** username of the post's author */
    val author: String? = null,
    /** the author's own top-level comments, oldest first — "recipe in the comments" posts keep it there */
    val authorComments: List<String> = emptyList(),
    val imageUrl: String? = null,
    /** recipe website the post links to (Pinterest); Tandoor's scraper imports that better than AI */
    val linkedRecipeUrl: String? = null,
    /** read from the platform's own post data instead of generic `<meta>` tags (often shortened) */
    val structured: Boolean = false
)

sealed interface SocialMediaExtraction {
    data class Found(val post: SocialMediaPost) : SocialMediaExtraction

    /** the WebView shows a login or cookie consent page — the user has to act there first */
    data object NeedsInteraction : SocialMediaExtraction

    /** the platform says the post doesn't exist (anymore) or is private */
    data object Unavailable : SocialMediaExtraction

    /** nothing usable on the page (yet), it may still be loading */
    data object Pending : SocialMediaExtraction
}

/**
 * Reads a post from a [SocialMediaPageSnapshot]. Prefers the data the platforms embed for their own
 * web apps (complete caption, author comments, full-size image) and falls back to `<meta>` tags,
 * which are often shortened and never contain comments.
 */
object SocialMediaExtractor {

    internal const val MAX_AUTHOR_COMMENTS = 3

    private val INSTAGRAM_SHORTCODE = Regex("/(?:p|reel|reels|tv)/([A-Za-z0-9_-]+)")
    private val INSTAGRAM_INTERACTION_PATHS = listOf("/accounts/login", "/challenge", "/consent")
    private val FACEBOOK_INTERACTION_PATHS = listOf("/login", "/checkpoint", "/privacy/consent")

    /** `123 likes, 8 comments - user on November 24, 2026: "caption"` / `User on Instagram: "caption"` */
    private val INSTAGRAM_META_CAPTION = Regex("^[^\"“]{0,300}?:\\s*[\"“]([\\s\\S]*?)[\"”]\\s*\\.?\\s*$")

    private val JSON_LD_RECIPE = Regex("\"@type\"\\s*:\\s*(\\[[^\\]]*)?\"Recipe\"")

    /** `17K views · 103 reactions` / `3 comments` — Facebook's counters in front of the caption */
    private const val FACEBOOK_COUNTERS = "(?:[\\d.,]+\\s?[KMBkmb]?\\s+[^\\s|·]+(?:\\s+·\\s+)?)+"
    private val FACEBOOK_COUNTERS_PREFIX = Regex("^$FACEBOOK_COUNTERS\\s*\\|\\s*")
    private val FACEBOOK_COUNTERS_ONLY = Regex("^$FACEBOOK_COUNTERS$")

    /** ` | Tasty` — the page name after the caption */
    private val FACEBOOK_PAGE_SUFFIX = Regex("\\s+\\|\\s+[^|\\n]{1,60}$")

    fun extract(snapshot: SocialMediaPageSnapshot): SocialMediaExtraction {
        val host = SocialMediaPlatform.hostOf(snapshot.url) ?: return SocialMediaExtraction.Pending
        val path = pathOf(snapshot.url)

        // cookie consent pages live on their own hosts (consent.youtube.com, consent.google.com)
        if(host.startsWith("consent.")) return SocialMediaExtraction.NeedsInteraction

        return when(SocialMediaPlatform.entries.firstOrNull { it.matchesHost(host) }) {
            SocialMediaPlatform.INSTAGRAM -> {
                if(INSTAGRAM_INTERACTION_PATHS.any { path.startsWith(it) })
                    SocialMediaExtraction.NeedsInteraction
                else
                    instagram(snapshot)
            }

            SocialMediaPlatform.TIKTOK -> tiktok(snapshot)
            SocialMediaPlatform.YOUTUBE -> youtube(snapshot)
            SocialMediaPlatform.PINTEREST -> pinterest(snapshot)

            SocialMediaPlatform.FACEBOOK -> {
                if(FACEBOOK_INTERACTION_PATHS.any { path.startsWith(it) })
                    SocialMediaExtraction.NeedsInteraction
                else
                    fromMeta(SocialMediaPlatform.FACEBOOK, snapshot, ::cleanFacebookMetaText)
            }

            SocialMediaPlatform.THREADS -> fromMeta(SocialMediaPlatform.THREADS, snapshot)
            null -> generic(snapshot)
        }
    }

    private fun instagram(snapshot: SocialMediaPageSnapshot): SocialMediaExtraction {
        val shortcode = INSTAGRAM_SHORTCODE.find(snapshot.url)?.groupValues?.get(1)

        val medias = mutableListOf<JsonObject>()
        val comments = mutableListOf<JsonObject>()
        snapshot.dataScripts.mapNotNull(::parseJson).forEach { root ->
            walk(root) { key, obj ->
                // the caption object can carry text + user too, it's not a comment
                if(key == "caption") return@walk

                when {
                    isInstagramMedia(obj) -> medias += obj
                    isInstagramComment(obj) -> comments += obj
                }
            }
        }

        val media = medias.firstOrNull { shortcode != null && it.string("code") == shortcode }
            ?: medias.firstOrNull()
            ?: return fromMeta(SocialMediaPlatform.INSTAGRAM, snapshot, ::cleanInstagramMetaCaption)

        val author = media.obj("user")?.string("username")
        val caption = media.obj("caption")?.string("text")?.trim().orEmpty()

        val authorComments = comments
            .asSequence()
            .filter { author != null && it.obj("user")?.string("username") == author }
            .filter { it["parent_comment_id"].isNullOrJsonNull() }
            .distinctBy { it.string("pk") ?: it.string("id") ?: it.string("text") }
            .sortedBy { it.long("created_at") ?: Long.MAX_VALUE }
            .mapNotNull { it.string("text")?.trim() }
            .filter { it.isNotBlank() && it != caption }
            .take(MAX_AUTHOR_COMMENTS)
            .toList()

        val imageUrl = instagramImage(media)
            ?: media.array("carousel_media")?.firstOrNull()?.let { it as? JsonObject }?.let(::instagramImage)
            ?: snapshot.metaImage()

        return SocialMediaExtraction.Found(
            SocialMediaPost(
                platform = SocialMediaPlatform.INSTAGRAM,
                caption = caption,
                author = author,
                authorComments = authorComments,
                imageUrl = imageUrl,
                structured = true
            )
        )
    }

    private fun isInstagramMedia(obj: JsonObject): Boolean {
        if(obj.obj("user")?.string("username") == null) return false
        if(!obj.containsKey("caption")) return false
        return obj.containsKey("code") || obj.containsKey("pk")
    }

    private fun isInstagramComment(obj: JsonObject): Boolean {
        if(obj.string("text") == null) return false
        if(obj.obj("user")?.string("username") == null) return false
        return obj.containsKey("parent_comment_id") ||
                obj.string("__typename")?.endsWith("Comment") == true ||
                obj.containsKey("created_at")
    }

    /** largest image of a post, uncropped (unlike `og:image`, which is a 640px square crop) */
    private fun instagramImage(media: JsonObject): String? =
        media.obj("image_versions2")?.array("candidates")?.firstOrNull()
            ?.let { it as? JsonObject }?.string("url")
            ?: media.string("display_uri")

    /**
     * Facebook's `og:title` (`17K views · 103 reactions | <caption> | Tasty`) is the longest text, the
     * descriptions are cut off with "…". Removes the counters and the page name; counters alone
     * (reels without caption: `3 comments`) aren't text at all.
     */
    internal fun cleanFacebookMetaText(text: String): String {
        val trimmed = text.trim()
        if(FACEBOOK_COUNTERS_ONLY.matches(trimmed)) return ""

        val withoutCounters = trimmed.replace(FACEBOOK_COUNTERS_PREFIX, "")
        if(withoutCounters == trimmed) return trimmed

        return withoutCounters.replace(FACEBOOK_PAGE_SUFFIX, "")
    }

    internal fun cleanInstagramMetaCaption(text: String): String =
        INSTAGRAM_META_CAPTION.find(text.trim())?.groupValues?.get(1) ?: text

    private fun tiktok(snapshot: SocialMediaPageSnapshot): SocialMediaExtraction {
        snapshot.dataScripts.mapNotNull(::parseJson).forEach { root ->
            if(root !is JsonObject) return@forEach

            // __UNIVERSAL_DATA_FOR_REHYDRATION__
            root.obj("__DEFAULT_SCOPE__")?.obj("webapp.video-detail")?.let { detail ->
                val item = detail.obj("itemInfo")?.obj("itemStruct")
                if(item != null) return SocialMediaExtraction.Found(tiktokPost(item, snapshot))

                val status = detail.long("statusCode")
                if(status != null && status != 0L) return SocialMediaExtraction.Unavailable
            }

            // SIGI_STATE (older web app)
            root.obj("ItemModule")?.values?.firstNotNullOfOrNull { it as? JsonObject }?.let { item ->
                return SocialMediaExtraction.Found(tiktokPost(item, snapshot))
            }
        }

        return fromMeta(SocialMediaPlatform.TIKTOK, snapshot)
    }

    private fun tiktokPost(item: JsonObject, snapshot: SocialMediaPageSnapshot): SocialMediaPost {
        val author = item.obj("author")?.string("uniqueId") ?: item.string("author")

        // photo posts have no video cover
        val imageUrl = item.obj("imagePost")?.array("images")?.firstOrNull()
            ?.let { it as? JsonObject }?.obj("imageURL")?.array("urlList")?.firstOrNull()
            ?.let { (it as? JsonPrimitive)?.contentOrNull }
            ?: item.obj("video")?.let { video ->
                video.string("originCover")?.ifBlank { null }
                    ?: video.string("cover")?.ifBlank { null }
                    ?: video.string("dynamicCover")?.ifBlank { null }
            }
            ?: snapshot.metaImage()

        return SocialMediaPost(
            platform = SocialMediaPlatform.TIKTOK,
            caption = item.string("desc")?.trim().orEmpty(),
            author = author,
            imageUrl = imageUrl,
            structured = true
        )
    }

    private fun youtube(snapshot: SocialMediaPageSnapshot): SocialMediaExtraction {
        val details = snapshot.globals["youtubeVideoDetails"]?.let(::parseJson) as? JsonObject
            ?: return fromMeta(SocialMediaPlatform.YOUTUBE, snapshot)

        val caption = listOfNotNull(details.string("title"), details.string("shortDescription"))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n\n")

        val thumbnail = details.obj("thumbnail")?.array("thumbnails")?.lastOrNull()
            ?.let { it as? JsonObject }?.string("url")

        return SocialMediaExtraction.Found(
            SocialMediaPost(
                platform = SocialMediaPlatform.YOUTUBE,
                caption = caption,
                author = details.string("author"),
                imageUrl = thumbnail ?: snapshot.metaImage(),
                structured = true
            )
        )
    }

    private fun pinterest(snapshot: SocialMediaPageSnapshot): SocialMediaExtraction {
        // logged-out visitors are sometimes sent to a general page (/ideas/) instead of the pin;
        // its texts are Pinterest's, not the pin's (pin.it short links are still redirecting)
        val host = SocialMediaPlatform.hostOf(snapshot.url).orEmpty()
        val onPin = pathOf(snapshot.url).startsWith("/pin/")
        val redirectedAway = !onPin && host != "pin.it" && !host.endsWith(".pin.it")

        val linkedRecipeUrl = listOfNotNull(snapshot.meta["pinterestapp:source"], snapshot.meta["og:see_also"])
            .map { it.trim() }
            .firstOrNull { SocialMediaPlatform.hostOf(it) != null && SocialMediaPlatform.detect(it) == null }

        val headline = snapshot.jsonLd.mapNotNull(::parseJson)
            .flatMap { if(it is JsonArray) it.toList() else listOf(it) }
            .firstNotNullOfOrNull { (it as? JsonObject)?.string("headline") }

        val caption = listOfNotNull(headline, snapshot.meta["og:description"])
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("\n\n")

        if(redirectedAway) {
            // the pin's link is sometimes still there and can be trusted, its texts can't
            return linkedRecipeUrl?.let {
                SocialMediaExtraction.Found(
                    SocialMediaPost(
                        platform = SocialMediaPlatform.PINTEREST,
                        caption = "",
                        linkedRecipeUrl = it,
                        structured = true
                    )
                )
            } ?: SocialMediaExtraction.Unavailable
        }

        if(!onPin) return SocialMediaExtraction.Pending
        if(caption.isBlank() && linkedRecipeUrl == null) return SocialMediaExtraction.Pending

        return SocialMediaExtraction.Found(
            SocialMediaPost(
                platform = SocialMediaPlatform.PINTEREST,
                caption = caption,
                imageUrl = snapshot.metaImage(),
                linkedRecipeUrl = linkedRecipeUrl,
                structured = headline != null || linkedRecipeUrl != null
            )
        )
    }

    private fun generic(snapshot: SocialMediaPageSnapshot): SocialMediaExtraction {
        // a regular recipe website — Tandoor's scraper does a better job than AI
        if(snapshot.jsonLd.any { JSON_LD_RECIPE.containsMatchIn(it) }) {
            return SocialMediaExtraction.Found(
                SocialMediaPost(
                    platform = null,
                    caption = "",
                    linkedRecipeUrl = snapshot.url,
                    structured = true
                )
            )
        }

        return fromMeta(null, snapshot)
    }

    /** longest description-like `<meta>` tag, see [SocialMediaPost.structured] */
    private fun fromMeta(
        platform: SocialMediaPlatform?,
        snapshot: SocialMediaPageSnapshot,
        clean: (String) -> String = { it }
    ): SocialMediaExtraction {
        val caption = listOf("og:description", "twitter:description", "description", "og:title", "twitter:title")
            .mapNotNull { snapshot.meta[it] }
            .map { clean(it).trim() }
            .filter { it.isNotBlank() }
            .maxByOrNull { it.length }
            ?: return SocialMediaExtraction.Pending

        return SocialMediaExtraction.Found(
            SocialMediaPost(
                platform = platform,
                caption = caption,
                imageUrl = snapshot.metaImage(),
                structured = false
            )
        )
    }

    private fun SocialMediaPageSnapshot.metaImage(): String? =
        (meta["og:image"] ?: meta["twitter:image"])?.trim()?.takeIf { SocialMediaPlatform.hostOf(it) != null }

    private fun pathOf(url: String): String = try {
        Url(url).encodedPath
    } catch(e: IllegalArgumentException) {
        ""
    } catch(e: IllegalStateException) {
        ""
    }

    private fun parseJson(text: String): JsonElement? = try {
        json.parseToJsonElement(text)
    } catch(e: SerializationException) {
        null
    }

    /** calls [visit] for every object in [element], with the key it's stored under */
    private fun walk(element: JsonElement, key: String? = null, visit: (key: String?, obj: JsonObject) -> Unit) {
        when(element) {
            is JsonObject -> {
                visit(key, element)
                element.forEach { (k, v) -> walk(v, k, visit) }
            }

            is JsonArray -> element.forEach { walk(it, key, visit) }
            else -> Unit
        }
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray
    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
    private fun JsonElement?.isNullOrJsonNull(): Boolean = this == null || this is JsonNull
}
