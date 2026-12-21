package de.kitshn.ui.route

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDeepLink
import de.kitshn.ui.route.alerts.RouteAlertInaccessibleInstance
import de.kitshn.ui.route.alerts.RouteAlertOutdatedV1Instance
import de.kitshn.ui.route.main.RouteMain
import de.kitshn.ui.route.onboarding.RouteOnboarding
import de.kitshn.ui.route.onboarding.RouteOnboardingSignIn
import de.kitshn.ui.route.onboarding.RouteOnboardingSignInBrowser
import de.kitshn.ui.route.onboarding.RouteOnboardingWelcome
import de.kitshn.ui.route.recipe.RouteRecipePublic
import de.kitshn.ui.route.recipe.RouteRecipeView
import de.kitshn.ui.route.recipe.cook.RouteRecipeCook
import de.kitshn.ui.route.shopping.RouteShoppingMode
import kotlin.jvm.JvmSuppressWildcards

val routes = listOf(
    Route(
        "alert/inaccessibleInstance",
        Animation.SLIDE_VERTICAL
    ) { RouteAlertInaccessibleInstance(p = it) },
    Route(
        "alert/outdatedV1Instance",
        Animation.SLIDE_VERTICAL
    ) { RouteAlertOutdatedV1Instance(p = it) },

    Route("main", Animation.SLIDE_HORIZONTAL) { RouteMain(p = it) },

    Route(
        "recipe/{recipeId}/cook/{servings}",
        Animation.SLIDE_VERTICAL
    ) { RouteRecipeCook(p = it) },
    Route(
        "recipe/{recipeId}/view",
        Animation.SLIDE_VERTICAL
    ) { RouteRecipeView(p = it) },
    Route(
        "recipe/{recipeId}/public/{shareToken}",
        Animation.SLIDE_HORIZONTAL
    ) { RouteRecipePublic(p = it) },

    Route(
        "shopping/shoppingMode",
        Animation.SLIDE_VERTICAL
    ) { RouteShoppingMode(p = it) },

    Route("onboarding", Animation.SLIDE_HORIZONTAL) { RouteOnboarding(p = it) },
    Route("onboarding/signIn", Animation.SLIDE_HORIZONTAL) { RouteOnboardingSignIn(p = it) },
    Route(
        "onboarding/signIn/browser/{instanceUrl}",
        Animation.SLIDE_HORIZONTAL
    ) { RouteOnboardingSignInBrowser(p = it) },
    Route("onboarding/welcome", Animation.SLIDE_HORIZONTAL) { RouteOnboardingWelcome(p = it) },

    Route(
        "iOS/manageSubscription",
        Animation.SLIDE_HORIZONTAL
    ) { it.vm.manageIosSubscriptionView(it) }
)

data class Route(
    val route: String,
    val animation: Animation,
    val arguments: List<NamedNavArgument> = emptyList(),
    val deepLinks: List<NavDeepLink> = emptyList(),
    val content: @Composable AnimatedVisibilityScope.(RouteParameters) -> Unit
)

enum class Animation(
    val enterTransition: (@JvmSuppressWildcards AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition?)? = null,
    val exitTransition: (@JvmSuppressWildcards AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition?)? = null,
    val popEnterTransition: (@JvmSuppressWildcards AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition?)? = enterTransition,
    val popExitTransition: (@JvmSuppressWildcards AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition?)? = exitTransition,
) {
    SLIDE_HORIZONTAL(
        enterTransition = {
            slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = tween(500)
            )
        },
        exitTransition = {
            slideOutHorizontally(
                targetOffsetX = { -it },
                animationSpec = tween(500)
            )
        },
        popEnterTransition = {
            slideInHorizontally(
                initialOffsetX = { -it },
                animationSpec = tween(500)
            )
        },
        popExitTransition = {
            slideOutHorizontally(
                targetOffsetX = { it },
                animationSpec = tween(500)
            )
        }
    ),
    SLIDE_VERTICAL(
        enterTransition = {
            slideInVertically(
                initialOffsetY = { it },
                animationSpec = tween(500)
            )
        },
        exitTransition = {
            slideOutVertically(
                targetOffsetY = { -it },
                animationSpec = tween(500)
            )
        },
        popEnterTransition = {
            slideInVertically(
                initialOffsetY = { -it },
                animationSpec = tween(500)
            )
        },
        popExitTransition = {
            slideOutVertically(
                targetOffsetY = { it },
                animationSpec = tween(500)
            )
        }
    ),
    NONE
}
/**
 * Navigation 2.10 no longer uses the pop transitions for predictive back gestures and instead
 * falls back to a default scale-out that abruptly disappears on commit. Resolve the predictive
 * transitions from each route's own pop transitions so the gesture matches the regular back
 * animation (like it did in Navigation 2.9).
 */
fun List<Route>.predictivePopEnterTransition(
    fallback: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition
): AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> EnterTransition = {
    val route = targetState.destination.route
    firstOrNull { it.route == route }?.animation?.popEnterTransition?.invoke(this)
        ?: fallback(this)
}

fun List<Route>.predictivePopExitTransition(
    fallback: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition
): AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> ExitTransition = {
    val route = initialState.destination.route
    firstOrNull { it.route == route }?.animation?.popExitTransition?.invoke(this)
        ?: fallback(this)
}
