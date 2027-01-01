package de.kitshn.actions.handlers

import androidx.lifecycle.viewModelScope
import de.kitshn.KitshnViewModel
import de.kitshn.api.tandoor.TandoorApiException
import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorCredentials
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * handle app links before credentials and onboarding checks
 */
fun KitshnViewModel.handleAppLink(
    credentials: TandoorCredentials?,
    data: String
): Boolean {
    return handleAppLinkImpl(
        credentials = credentials,
        beforeCheck = true,
        data = data
    )
}

/**
 * handle app links after credentials and onboarding checks
 */
fun KitshnViewModel.handleAppLink(
    data: String
): Boolean {
    return handleAppLinkImpl(
        credentials = tandoorClient?.credentials,
        beforeCheck = false,
        data = data
    )
}

private fun KitshnViewModel.handleAppLinkImpl(
    credentials: TandoorCredentials?,
    beforeCheck: Boolean,
    data: String
): Boolean {
    val link = parseAppLink(data, credentials?.instanceUrl) ?: return false

    // public share links work without an account, so they're handled before the checks
    if(link is AppLink.SharedRecipe) {
        viewModelScope.launch {
            openSharedRecipe(TandoorCredentials(instanceUrl = link.instanceUrl), link.recipeId, link.shareToken)
        }
        return true
    }

    // everything else needs a signed-in user
    if(credentials == null || beforeCheck) return false

    when(link) {
        is AppLink.ImportRecipe -> {
            navigateTo("main", "home")
            uiState.importRecipeUrl.set(link.url)
        }

        is AppLink.Recipe -> {
            val shareToken = link.shareToken
            if(shareToken == null) {
                navHostController?.navigate("recipe/${link.recipeId}/view")
            } else {
                viewModelScope.launch { openOwnServerShareLink(credentials, link.recipeId, shareToken) }
            }
        }

        AppLink.InaccessibleInstance -> navHostController?.navigate("alert/inaccessibleInstance")
        is AppLink.SharedRecipe -> Unit // handled above
    }
    return true
}

/**
 * Share link to the signed-in server: opens the normal recipe view if the own account can see the
 * recipe, otherwise the shared view with the token (e.g. a recipe from another space, #463).
 *
 * Recipe ids are unique across the whole Tandoor instance: all spaces share one recipe table and
 * the space is just a column of it, so two spaces can never have a recipe with the same id. If the
 * own account can load the id, it's exactly the recipe the link points to. If it can't, the recipe
 * is in another space (or private to someone else) and only the share token gives access.
 */
private suspend fun KitshnViewModel.openOwnServerShareLink(
    credentials: TandoorCredentials,
    recipeId: String,
    shareToken: String
) {
    val ownAccountCanOpen = try {
        recipeId.toIntOrNull()?.let { tandoorClient?.canOpenRecipe(it) } ?: true
    } catch(_: TandoorApiException) {
        // e.g. offline: the share token wouldn't help, the normal view shows the error
        true
    }

    if(ownAccountCanOpen) {
        navHostController?.navigate("recipe/$recipeId/view")
    } else {
        // same server, but without signing in: keep what's needed to reach it (custom headers, mTLS)
        openSharedRecipe(
            credentials.copy(username = "", password = "", token = null, cookie = null),
            recipeId,
            shareToken
        )
    }
}

private suspend fun KitshnViewModel.openSharedRecipe(
    credentials: TandoorCredentials,
    recipeId: String,
    shareToken: String?
) {
    uiState.shareClient = TandoorClient(credentials)

    delay(100)
    navHostController?.navigate("recipe/$recipeId/public/$shareToken") {
        popUpTo("main") {
            inclusive = true
        }
    }
}

/**
 * `false` if the signed-in account can't see recipe [id] (Tandoor answers 404, or 403), e.g.
 * because it's in another space. Other errors (offline, server errors) are thrown.
 */
internal suspend fun TandoorClient.canOpenRecipe(id: Int): Boolean = try {
    recipe.retrieve(id)
    true
} catch(e: TandoorApiException.Http) {
    if(e.status != HttpStatusCode.NotFound && e.status != HttpStatusCode.Forbidden) throw e
    false
}
