package de.kitshn.socialimport

import io.ktor.http.Url

/**
 * Platforms whose posts are imported with [de.kitshn.viewmodel.SocialMediaImportViewModel]
 * (load the post in a WebView, read its text, let Tandoor's AI turn it into a recipe) instead of
 * Tandoor's website scraper, which can't read them.
 */
enum class SocialMediaPlatform(
    val label: String,
    private val domains: List<String>
) {
    INSTAGRAM("Instagram", listOf("instagram.com", "instagr.am", "ig.me")),
    TIKTOK("TikTok", listOf("tiktok.com")),
    YOUTUBE("YouTube", listOf("youtube.com", "youtu.be")),
    FACEBOOK("Facebook", listOf("facebook.com", "fb.com", "fb.watch")),
    THREADS("Threads", listOf("threads.net", "threads.com")),

    /** has country domains (pinterest.de, pinterest.co.uk, …), matched by name in [matchesHost] */
    PINTEREST("Pinterest", listOf("pin.it"));

    /** [host] is one of [domains] or a subdomain of it (www., m., vm., vt., de., …) */
    fun matchesHost(host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        if(domains.any { h == it || h.endsWith(".$it") }) return true

        return this == PINTEREST && isPinterestHost(h)
    }

    /** pinterest.com, pinterest.de, pinterest.co.uk, pinterest.com.au, de.pinterest.com, … */
    private fun isPinterestHost(host: String): Boolean {
        val labels = host.split('.')
        if(!labels.contains("pinterest")) return false

        val suffix = labels.drop(labels.lastIndexOf("pinterest") + 1)
        return when(suffix.size) {
            1 -> true
            2 -> suffix[0] == "co" || suffix[0] == "com"
            else -> false
        }
    }

    companion object {
        /** the platform [url] belongs to, or `null` for other (or invalid) URLs */
        fun detect(url: String): SocialMediaPlatform? {
            val host = hostOf(url) ?: return null
            return entries.firstOrNull { it.matchesHost(host) }
        }

        internal fun hostOf(url: String): String? {
            val trimmed = url.trim()
            if(!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) return null

            return try {
                Url(trimmed).host.ifBlank { null }
            } catch(e: IllegalArgumentException) {
                null
            } catch(e: IllegalStateException) {
                // URLParserException
                null
            }
        }
    }
}
