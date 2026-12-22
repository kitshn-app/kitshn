package de.kitshn.ui.route.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.DefaultNavTransitions
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import de.kitshn.KitshnViewModel
import de.kitshn.ui.IOSBackGestureHandler
import de.kitshn.ui.route.RouteParameters
import de.kitshn.ui.route.predictivePopEnterTransition
import de.kitshn.ui.route.predictivePopExitTransition
import de.kitshn.ui.route.routes
import de.kitshn.util.saveBreadcrumb

@Composable
fun PrimaryNavigation(
    vm: KitshnViewModel
) {
    val controller = rememberNavController()
    vm.navHostController = controller

    val destination by controller.currentBackStackEntryAsState()
    LaunchedEffect(destination) {
        val route = destination?.destination?.route ?: ""
        saveBreadcrumb("navRoute", route)
    }

    NavHost(
        modifier = Modifier.fillMaxSize(),
        navController = controller,
        startDestination = "main",
        predictivePopEnterTransition = routes.predictivePopEnterTransition(DefaultNavTransitions.enterTransition),
        predictivePopExitTransition = routes.predictivePopExitTransition(DefaultNavTransitions.exitTransition)
    ) {
        routes.forEach { route ->
            composable(
                route = route.route,
                arguments = route.arguments,
                deepLinks = route.deepLinks,
                content = {
                    IOSBackGestureHandler(
                        isEnabled = controller.previousBackStackEntry != null,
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