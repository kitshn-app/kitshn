package de.kitshn.ui.route.main.subroute

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import de.kitshn.KitshnViewModel
import de.kitshn.ui.route.RouteParameters
import de.kitshn.ui.route.predictivePopEnterTransition
import de.kitshn.ui.route.predictivePopExitTransition

@Composable
fun MainSubrouteNavigation(
    vm: KitshnViewModel,
    controller: NavHostController
) {
    vm.mainSubNavHostController = controller

    NavHost(
        navController = controller,
        startDestination = if(vm.localOnlyMode) "shopping" else "home",
        enterTransition = { fadeIn() },
        exitTransition = { fadeOut() },
        predictivePopEnterTransition = mainSubroutes.predictivePopEnterTransition { fadeIn() },
        predictivePopExitTransition = mainSubroutes.predictivePopExitTransition { fadeOut() }
    ) {
        mainSubroutes.forEach { route ->
            composable(
                route = route.route,
                arguments = route.arguments,
                deepLinks = route.deepLinks,
                content = {
                    val p = RouteParameters(vm, it)
                    route.content(this, p)
                },
                enterTransition = route.animation.enterTransition,
                exitTransition = route.animation.exitTransition,
                popEnterTransition = route.animation.popEnterTransition,
                popExitTransition = route.animation.popExitTransition
            )
        }
    }
}