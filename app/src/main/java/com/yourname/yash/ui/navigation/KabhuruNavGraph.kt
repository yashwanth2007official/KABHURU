package com.yourname.yash.ui.navigation

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.yourname.yash.ui.chat.ChatScreen
import com.yourname.yash.ui.contacts.ContactsScreen
import com.yourname.yash.ui.registration.RegistrationScreen
import com.yourname.yash.ui.splash.SplashScreen

sealed class Screen(val route: String) {
    object Splash : Screen("splash")
    object Registration : Screen("registration")
    object Contacts : Screen("contacts")
    object Chat : Screen("chat/{contactId}") {
        fun createRoute(contactId: String) = "chat/$contactId"
    }
}

@Composable
fun KabhuruNavGraph(
    navController: NavHostController,
    startDestination: String = Screen.Splash.route
) {
    val animationDuration = 500 // Increased from 300 for a smoother, slower transition

    NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = { 
            slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(animationDuration)) + 
            fadeIn(animationSpec = tween(animationDuration)) 
        },
        exitTransition = { 
            slideOutHorizontally(targetOffsetX = { -it }, animationSpec = tween(animationDuration)) + 
            fadeOut(animationSpec = tween(animationDuration)) 
        },
        popEnterTransition = { 
            slideInHorizontally(initialOffsetX = { -it }, animationSpec = tween(animationDuration)) + 
            fadeIn(animationSpec = tween(animationDuration)) 
        },
        popExitTransition = { 
            slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(animationDuration)) + 
            fadeOut(animationSpec = tween(animationDuration)) 
        }
    ) {
        composable(Screen.Splash.route) {
            SplashScreen(
                onNavigateToRegistration = {
                    navController.navigate(Screen.Registration.route) {
                        popUpTo(Screen.Splash.route) { inclusive = true }
                    }
                },
                onNavigateToMain = {
                    navController.navigate(Screen.Contacts.route) {
                        popUpTo(Screen.Splash.route) { inclusive = true }
                    }
                }
            )
        }
        composable(Screen.Registration.route) {
            RegistrationScreen(
                onRegistrationSuccess = {
                    navController.navigate(Screen.Contacts.route) {
                        popUpTo(Screen.Registration.route) { inclusive = true }
                    }
                }
            )
        }
        composable(Screen.Contacts.route) {
            ContactsScreen(
                onNavigateToChat = { contactId ->
                    navController.navigate(Screen.Chat.createRoute(contactId))
                }
            )
        }
        composable(
            route = Screen.Chat.route,
            arguments = listOf(navArgument("contactId") { type = NavType.StringType })
        ) { backStackEntry ->
            val contactId = backStackEntry.arguments?.getString("contactId") ?: ""
            ChatScreen(
                contactId = contactId,
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }
    }
}
