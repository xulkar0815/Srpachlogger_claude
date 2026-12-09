package de.sprachki.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import de.sprachki.app.ui.DetailScreen
import de.sprachki.app.ui.HomeScreen
import de.sprachki.app.ui.SettingsScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as SprachkiApp
        setContent {
            MaterialTheme {
                AppNavigation(app)
            }
        }
    }
}

@Composable
private fun AppNavigation(app: SprachkiApp) {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                app = app,
                onOpenRecording = { id -> nav.navigate("recording/$id") },
                onOpenSettings = { nav.navigate("settings") },
            )
        }
        composable(
            "recording/{id}",
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { entry ->
            DetailScreen(
                app = app,
                recordingId = entry.arguments?.getLong("id") ?: 0L,
                onBack = { nav.popBackStack() },
                onOpenSettings = { nav.navigate("settings") },
            )
        }
        composable("settings") {
            SettingsScreen(app = app, onBack = { nav.popBackStack() })
        }
    }
}
