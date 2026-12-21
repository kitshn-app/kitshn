package de.kitshn.ui.route.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import de.kitshn.KitshnViewModel
import de.kitshn.saveBreadcrumb
import de.kitshn.ui.IOSBackGestureHandler
import de.kitshn.ui.dialog.LocalMutationReview
import de.kitshn.ui.dialog.MutationReviewHost
import de.kitshn.ui.route.RouteParameters
import de.kitshn.ui.route.routes

@Composable
fun PrimaryNavigation(
    vm: KitshnViewModel
) {
    val controller = rememberNavController()
    vm.navHostController = controller

    val destination by controller.currentBackStackEntryAsState()
    val routeName = destination?.destination?.route
    LaunchedEffect(destination) {
        val route = destination?.destination?.route ?: ""
        saveBreadcrumb("navRoute", route)
    }

    MutationReviewHost(
        enabled = vm.tandoorClient != null && (routeName == "main" || routeName == "shopping/shoppingMode"),
    ) {
        NavHost(
            modifier = Modifier.fillMaxSize(),
            navController = controller,
            startDestination = "main"
        ) {
            routes.forEach { route ->
                composable(
                    route = route.route,
                    arguments = route.arguments,
                    deepLinks = route.deepLinks,
                    content = {
                        IOSBackGestureHandler(
                            isEnabled = controller.previousBackStackEntry != null && !LocalMutationReview.current.showing,
                            onBack = {
                                controller.popBackStack()
                            }
                        ) {
                            val p = RouteParameters(vm, it, { controller.popBackStack() })
                            route.content(this, p)
                        }
                    },
                    enterTransition = route.animation.enterTransition,
                    exitTransition = route.animation.exitTransition,
                    popEnterTransition = route.animation.popEnterTransition,
                    popExitTransition = route.animation.popExitTransition
                )
            }
        }
    }
}
