package de.kitshn.actions.handlers

import com.eygraber.uri.Uri
import de.kitshn.util.extractUrl
import kitshn.shared.BuildConfig

/**
 * What a kitshn app link (`kitshn://…` or the share wrapper URL) points to.
 */
sealed interface AppLink {

    /** `kitshn://import/<text containing a recipe url>` */
    data class ImportRecipe(val url: String) : AppLink

    /** Recipe on another Tandoor server, opened without an account via its share token. */
    data class SharedRecipe(
        val instanceUrl: String,
        val recipeId: String,
        val shareToken: String?
    ) : AppLink

    /**
     * Recipe on the user's own Tandoor server. [shareToken] is set for share links: the recipe may
     * be in another space the user can't see, then it's opened via the token (see handleAppLink).
     */
    data class Recipe(val recipeId: String, val shareToken: String? = null) : AppLink

    /** Link to a Tandoor server the user isn't signed in to and that isn't a share link. */
    data object InaccessibleInstance : AppLink
}

/**
 * Parses [data] into an [AppLink], or `null` if it isn't a kitshn app link.
 *
 * Supported recipe links (also wrapped as `kitshn://<link>` or `<share wrapper><link>`,
 * where the wrapper may drop the scheme's colon, e.g. `https//host/…`):
 * - Tandoor 2: `/recipe/{id}/` and shared `/recipe/{id}/?share={token}`
 * - legacy: `/view/recipe/{id}/` and shared `/view/recipe/{id}/{token}`
 *
 * @param ownInstanceUrl the signed-in Tandoor server, if any. Links to the same
 * host and port are treated as the user's own recipes (share links keep their token).
 */
fun parseAppLink(
    data: String,
    ownInstanceUrl: String?,
    shareWrapperUrl: String = BuildConfig.SHARE_WRAPPER_URL
): AppLink? {
    if(data.startsWith("kitshn://import/")) {
        val text = data.removePrefix("kitshn://import/")
        val url = text.extractUrl() ?: text.extractUrl("\n") ?: return null
        return AppLink.ImportRecipe(url)
    }

    val linkUrl = when {
        data.startsWith("kitshn://") -> data.removePrefix("kitshn://")
        data.startsWith(shareWrapperUrl) -> data.removePrefix(shareWrapperUrl)
        else -> return null
    }

    val linkUri = Uri.parse(
        when {
            linkUrl.startsWith("https//") -> linkUrl.replaceFirst("https//", "https://")
            linkUrl.startsWith("http//") -> linkUrl.replaceFirst("http//", "http://")
            linkUrl.startsWith("http://") || linkUrl.startsWith("https://") -> linkUrl
            else -> "https://$linkUrl"
        }
    )

    val linkArgs = linkUri.path?.split("/")?.toMutableList() ?: mutableListOf()
    if(linkArgs.firstOrNull()?.isBlank() == true) linkArgs.removeFirstOrNull()
    if(linkArgs.lastOrNull()?.isBlank() == true) linkArgs.removeLastOrNull()

    val ownInstance = ownInstanceUrl?.let { Uri.parse(it) }
    val isOwnInstance = ownInstance != null && ownInstance.isSameServerAs(linkUri)

    if(!isOwnInstance) {
        // legacy: /view/recipe/{id}/{token}
        if(linkArgs.size == 4 && linkArgs[0] == "view" && linkArgs[1] == "recipe")
            return AppLink.SharedRecipe(linkUri.origin(), linkArgs[2], linkArgs[3])

        // v2: /recipe/{id}/?share={token}
        if(linkArgs.size == 2 && linkArgs[0] == "recipe")
            return AppLink.SharedRecipe(linkUri.origin(), linkArgs[1], linkUri.getQueryParameter("share"))

        return AppLink.InaccessibleInstance
    }

    // legacy: /view/recipe/{id}/ and shared /view/recipe/{id}/{token}
    if((linkArgs.size == 3 || linkArgs.size == 4) && linkArgs[0] == "view" && linkArgs[1] == "recipe")
        return AppLink.Recipe(linkArgs[2], linkArgs.getOrNull(3)?.takeIf { it.isNotBlank() })

    // v2: /recipe/{id}/ and shared /recipe/{id}/?share={token}
    if((linkArgs.size == 2 || linkArgs.size == 3) && linkArgs[0] == "recipe")
        return AppLink.Recipe(linkArgs[1], linkUri.getQueryParameter("share")?.takeIf { it.isNotBlank() })

    return null
}

/** `scheme://host[:port]`, keeping non-default ports (e.g. self-hosted Tandoor on :8080). */
private fun Uri.origin(): String = buildString {
    append(scheme).append("://").append(host)
    if(port != -1) append(":").append(port)
}

private fun Uri.effectivePort(): Int = when {
    port != -1 -> port
    scheme == "http" -> 80
    scheme == "https" -> 443
    else -> -1
}

private fun Uri.isSameServerAs(other: Uri): Boolean =
    host.equals(other.host, ignoreCase = true) && effectivePort() == other.effectivePort()
