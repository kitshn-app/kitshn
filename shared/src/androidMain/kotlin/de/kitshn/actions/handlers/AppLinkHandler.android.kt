package de.kitshn.actions.handlers

import android.content.Intent
import de.kitshn.KitshnViewModel
import de.kitshn.api.tandoor.TandoorCredentials

/**
 * handle app links before credentials and onboarding checks
 */
fun KitshnViewModel.handleAppLink(
    credentials: TandoorCredentials?,
    intent: Intent
): Boolean {
    val data = intent.appLinkData() ?: return false
    return handleAppLink(credentials, data)
}

/**
 * handle app links after credentials and onboarding checks
 */
fun KitshnViewModel.handleAppLink(
    intent: Intent
): Boolean {
    val data = intent.appLinkData() ?: return false
    return handleAppLink(data)
}

private fun Intent.appLinkData(): String? =
    dataString.takeIf { action == Intent.ACTION_VIEW }
