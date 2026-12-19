package com.agenticos.app.ui.navigation

import android.net.Uri
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.agenticos.app.ui.screens.auth.AuthRoute
import com.agenticos.app.ui.screens.profile.ProfileRoute
import com.agenticos.app.ui.screens.settings.SettingsRoute
import com.agenticos.app.ui.screens.workspace.WorkspaceRoute

object AosRoutes {
    const val AUTH = "auth"
    const val WORKSPACE = "workspace"
    const val PROFILE = "profile"
    const val SETTINGS = "settings"
}

@Composable
fun AosNavGraph(
    widthSizeClass: WindowWidthSizeClass,
    sharedText: String?,
    sharedImages: List<Uri>,
    targetConversationId: String?,
    onConsumeTargetConversation: () -> Unit,
    onConsumeShares: () -> Unit,
    initialStartDestination: String = AosRoutes.AUTH,
    navController: NavHostController = rememberNavController(),
) {
    NavHost(
        navController = navController,
        startDestination = initialStartDestination,
        enterTransition = { fadeIn(tween(180)) },
        exitTransition = { fadeOut(tween(140)) },
    ) {
        composable(AosRoutes.AUTH) {
            AuthRoute(
                onAuthenticated = {
                    navController.navigate(AosRoutes.WORKSPACE) {
                        popUpTo(AosRoutes.AUTH) { inclusive = true }
                    }
                },
            )
        }

        composable(AosRoutes.WORKSPACE) {
            WorkspaceRoute(
                widthSizeClass = widthSizeClass,
                sharedText = sharedText,
                sharedImages = sharedImages,
                targetConversationId = targetConversationId,
                onConsumeTargetConversation = onConsumeTargetConversation,
                onConsumeShares = onConsumeShares,
                onNavigateToAuth = {
                    navController.navigate(AosRoutes.AUTH) {
                        popUpTo(AosRoutes.WORKSPACE) { inclusive = true }
                    }
                },
                onNavigateToProfile = { navController.navigate(AosRoutes.PROFILE) },
                onNavigateToSettings = { navController.navigate(AosRoutes.SETTINGS) },
            )
        }

        composable(AosRoutes.PROFILE) {
            ProfileRoute(
                onBack = { navController.popBackStack() },
                onSignedOut = {
                    navController.navigate(AosRoutes.AUTH) {
                        popUpTo(AosRoutes.WORKSPACE) { inclusive = true }
                    }
                },
            )
        }

        composable(AosRoutes.SETTINGS) {
            SettingsRoute(
                onBack = { navController.popBackStack() },
            )
        }
    }
}
