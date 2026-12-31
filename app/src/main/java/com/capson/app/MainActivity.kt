package com.capson.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.capson.app.models.OnboardingPreferences
import com.capson.app.ui.screens.FirstLaunchLanguageDialog
import com.capson.app.ui.screens.HomeScreen
import com.capson.app.ui.screens.ModelsScreen
import com.capson.app.ui.screens.SettingsScreen
import com.capson.app.ui.screens.UpcomingMilestoneScreen
import com.capson.app.ui.theme.CapsOnTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CapsOnTheme {
                CapsOnApp()
            }
        }
    }
}

private enum class TopDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    Home("home", "Home", Icons.Rounded.Home),
    Models("models", "Models", Icons.Rounded.Translate),
    Style("style", "Style", Icons.Rounded.Subtitles),
    History("history", "History", Icons.Rounded.History),
    Settings("settings", "Settings", Icons.Rounded.Settings)
}

@Composable
private fun CapsOnApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val onboardingPrefs = remember { OnboardingPreferences(context) }
    var showFirstLaunchDialog by remember {
        mutableStateOf(!onboardingPrefs.hasCompletedFirstLaunchPrompt)
    }
    var preferredPacks by remember {
        mutableStateOf(onboardingPrefs.preferredPackFiles)
    }

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    if (showFirstLaunchDialog) {
        FirstLaunchLanguageDialog(
            initialSelectedPacks = preferredPacks,
            onConfirmSelection = { chosen ->
                onboardingPrefs.preferredPackFiles = chosen
                onboardingPrefs.hasCompletedFirstLaunchPrompt = true
                preferredPacks = chosen
                showFirstLaunchDialog = false
            },
            onSkipWithAutoDetect = {
                onboardingPrefs.hasCompletedFirstLaunchPrompt = true
                showFirstLaunchDialog = false
            }
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            NavigationBar {
                TopDestination.entries.forEach { dest ->
                    NavigationBarItem(
                        selected = currentRoute == dest.route,
                        onClick = {
                            navController.navigate(dest.route) {
                                popUpTo(TopDestination.Home.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(imageVector = dest.icon, contentDescription = dest.label) },
                        label = { Text(dest.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            NavHost(
                navController = navController,
                startDestination = TopDestination.Home.route
            ) {
                composable(TopDestination.Home.route) {
                    HomeScreen(
                        preferredPacks = preferredPacks,
                        onOpenLanguagePrompt = { showFirstLaunchDialog = true }
                    )
                }
                composable(TopDestination.Models.route) {
                    ModelsScreen(
                        preferredPacks = preferredPacks,
                        onEditPreferredPacks = { showFirstLaunchDialog = true }
                    )
                }
                composable(TopDestination.Style.route) {
                    UpcomingMilestoneScreen(
                        title = "Caption & Button Style",
                        milestoneNumber = 6,
                        description = "Customize subtitle typography, outlines/shadows, background opacity, margins, line wrapping, and floating control appearance with a live preview.",
                        plannedItems = listOf(
                            "Cinematic subtitle default preset",
                            "Font family, size, weight, shadow, and stroke controls",
                            "Background color, padding, corner radius, and width",
                            "Floating button size, opacity, and drag-lock behavior"
                        )
                    )
                }
                composable(TopDestination.History.route) {
                    UpcomingMilestoneScreen(
                        title = "Caption History",
                        milestoneNumber = 7,
                        description = "Review locally saved session transcripts, copy full text, delete entries, and export subtitles as timestamped .srt files.",
                        plannedItems = listOf(
                            "On-device local transcript storage",
                            "Accurate .srt timings from TinyASR word timestamps",
                            "Transcript copy, share, and deletion controls"
                        )
                    )
                }
                composable(TopDestination.Settings.route) {
                    SettingsScreen(
                        onOpenLanguagePrompt = { showFirstLaunchDialog = true }
                    )
                }
            }
        }
    }
}
