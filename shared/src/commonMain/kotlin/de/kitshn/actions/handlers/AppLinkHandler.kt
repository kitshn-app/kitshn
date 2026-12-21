package de.kitshn.actions.handlers

import androidx.lifecycle.viewModelScope
import de.kitshn.KitshnViewModel
import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorCredentials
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
            uiState.shareClient = TandoorClient(TandoorCredentials(instanceUrl = link.instanceUrl))

            delay(100)
            navHostController?.navigate("recipe/${link.recipeId}/public/${link.shareToken}") {
                popUpTo("main") {
                    inclusive = true
                }
            }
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

        is AppLink.Recipe -> navHostController?.navigate("recipe/${link.recipeId}/view")
        AppLink.InaccessibleInstance -> navHostController?.navigate("alert/inaccessibleInstance")
        is AppLink.SharedRecipe -> Unit // handled above
    }
    return true
}
