package com.capson.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.capson.app.history.SrtFormatter
import com.capson.app.history.TranscriptRepository
import com.capson.app.media.MediaCaptionProject
import com.capson.app.media.MediaCaptionRepository
import com.capson.app.models.DeviceCompatibility
import com.capson.app.models.OnboardingPreferences
import com.capson.app.ui.screens.AppearanceScreen
import com.capson.app.ui.screens.FeatureGuideDialog
import com.capson.app.ui.screens.FirstLaunchLanguageDialog
import com.capson.app.ui.screens.HistoryScreen
import com.capson.app.ui.screens.HomeScreen
import com.capson.app.ui.screens.MediaCaptionsScreen
import com.capson.app.ui.screens.MediaPlayerScreen
import com.capson.app.ui.screens.ModelsScreen
import com.capson.app.ui.screens.PermissionSetupDialog
import com.capson.app.ui.screens.SettingsScreen
import com.capson.app.ui.theme.CapsOnTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var pendingTabRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingTabRoute = intent?.getStringExtra(EXTRA_OPEN_TAB)
        enableEdgeToEdge()
        setContent {
            CapsOnTheme {
                CapsOnApp(
                    requestedRoute = pendingTabRoute,
                    onConsumedRequestedRoute = { pendingTabRoute = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingTabRoute = intent.getStringExtra(EXTRA_OPEN_TAB)
    }

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
    }
}

private const val ROUTE_SETTINGS = "settings"

private enum class TopDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    Home("home", "Live", Icons.Rounded.Home),
    Media("media", "Movies", Icons.Rounded.Movie),
    Models("models", "Languages", Icons.Rounded.Translate),
    Style("style", "Style", Icons.Rounded.Subtitles),
    History("history", "History", Icons.Rounded.History)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CapsOnApp(
    requestedRoute: String?,
    onConsumedRequestedRoute: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val onboardingPrefs = remember { OnboardingPreferences(context) }

    var deviceSnapshot by remember { mutableStateOf(DeviceCompatibility.inspect(context)) }
    var showFeatureGuide by remember {
        mutableStateOf(!onboardingPrefs.hasSeenFeatureGuide)
    }
    var guideTriggeredManually by remember { mutableStateOf(false) }
    var showPermissionPopup by remember {
        mutableStateOf(
            !deviceSnapshot.areCorePermissionsGranted &&
                !onboardingPrefs.hasDismissedStartupPermissionPopup
        )
    }
    var showLanguageDialog by remember {
        mutableStateOf(
            !showPermissionPopup && !onboardingPrefs.hasCompletedFirstLaunchPrompt
        )
    }
    var preferredPacks by remember {
        mutableStateOf(onboardingPrefs.preferredPackFiles)
    }
    var activePlayerProject by remember { mutableStateOf<MediaCaptionProject?>(null) }
    var pendingPlayerSrtContent by remember { mutableStateOf<String?>(null) }

    val playerSrtExporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-subrip")
    ) { destUri ->
        val content = pendingPlayerSrtContent ?: return@rememberLauncherForActivityResult
        pendingPlayerSrtContent = null
        if (destUri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(destUri)?.use { os ->
                            os.write(content.toByteArray(Charsets.UTF_8))
                        } ?: error("Cannot write destination")
                    }.isSuccess
                }
                Toast.makeText(
                    context,
                    if (ok) "Saved .srt subtitle file" else "Failed to save .srt file",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val recordAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        deviceSnapshot = DeviceCompatibility.inspect(context)
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        deviceSnapshot = DeviceCompatibility.inspect(context)
    }

    var resumeTick by remember { mutableStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                deviceSnapshot = DeviceCompatibility.inspect(context)
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Android 11-15 updates AppOpsManager asynchronously when returning from Settings (~300-500ms lag).
    LaunchedEffect(resumeTick) {
        if (resumeTick > 0) {
            delay(450L)
            deviceSnapshot = DeviceCompatibility.inspect(context)
        }
    }

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    LaunchedEffect(requestedRoute) {
        val target = requestedRoute ?: return@LaunchedEffect
        activePlayerProject = null
        if (TopDestination.entries.any { it.route == target }) {
            navController.navigate(target) {
                popUpTo(TopDestination.Home.route) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        } else if (target == ROUTE_SETTINGS) {
            navController.navigate(ROUTE_SETTINGS) {
                launchSingleTop = true
            }
        }
        onConsumedRequestedRoute()
    }

    if (showFeatureGuide) {
        FeatureGuideDialog(
            isFirstTimeWelcome = !guideTriggeredManually,
            onDismiss = {
                onboardingPrefs.hasSeenFeatureGuide = true
                showFeatureGuide = false
                guideTriggeredManually = false
            }
        )
    } else if (showPermissionPopup) {
        PermissionSetupDialog(
            snapshot = deviceSnapshot,
            onGrantRecordAudio = {
                recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
            },
            onGrantNotifications = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
            onGrantOverlay = {
                DeviceCompatibility.openOverlaySettings(context)
            },
            onOpenAppInfo = {
                DeviceCompatibility.openAppDetailsSettings(context)
            },
            onRequestBatteryUnrestricted = {
                DeviceCompatibility.requestIgnoreBatteryOptimizations(context)
            },
            onDismiss = {
                onboardingPrefs.hasDismissedStartupPermissionPopup = true
                showPermissionPopup = false
                if (!onboardingPrefs.hasCompletedFirstLaunchPrompt) {
                    showLanguageDialog = true
                }
            }
        )
    } else if (showLanguageDialog) {
        FirstLaunchLanguageDialog(
            initialSelectedPacks = preferredPacks,
            onConfirmSelection = { chosen ->
                onboardingPrefs.preferredPackFiles = chosen
                onboardingPrefs.hasCompletedFirstLaunchPrompt = true
                preferredPacks = chosen
                showLanguageDialog = false
            },
            onSkipWithAutoDetect = {
                onboardingPrefs.hasCompletedFirstLaunchPrompt = true
                showLanguageDialog = false
            }
        )
    }

    val openSettings = {
        navController.navigate(ROUTE_SETTINGS) {
            launchSingleTop = true
        }
    }

    if (activePlayerProject != null) {
        val proj = activePlayerProject!!
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            modifier = Modifier.fillMaxSize()
        ) { inner ->
            Box(modifier = Modifier.padding(inner).fillMaxSize()) {
                MediaPlayerScreen(
                    project = proj,
                    onBack = { activePlayerProject = null },
                    onExportSrt = { targetProj ->
                        val srt = SrtFormatter.formatSrt(targetProj.words)
                        if (srt.isEmpty()) {
                            Toast.makeText(context, "No timed words in this subtitle project", Toast.LENGTH_SHORT).show()
                        } else {
                            pendingPlayerSrtContent = srt
                            playerSrtExporter.launch("${MediaCaptionRepository.suggestedSrtBaseName(targetProj)}.srt")
                        }
                    },
                    onSaveToHistory = { targetProj ->
                        TranscriptRepository.saveOrUpdateSessionAsync(
                            context = context,
                            id = "media_${targetProj.id}",
                            createdAtMs = targetProj.createdAtMs,
                            languageCode = targetProj.languageCode,
                            sourceMode = if (targetProj.hasVideo) "Movie/Video file" else "Audio file",
                            fullText = targetProj.fullText,
                            words = targetProj.words,
                            forceEvenIfDisabled = true
                        )
                        Toast.makeText(context, "Saved '${targetProj.title}' to History", Toast.LENGTH_SHORT).show()
                    }
                )
            }
        }
        return
    }

    val showBottomBar = currentRoute != ROUTE_SETTINGS
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            if (showBottomBar) {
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
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            NavHost(
                navController = navController,
                startDestination = TopDestination.Home.route
            ) {
                composable(TopDestination.Home.route) {
                    HomeScreen(
                        onOpenStyle = {
                            navController.navigate(TopDestination.Style.route) {
                                popUpTo(TopDestination.Home.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        onOpenPermissionPopup = { showPermissionPopup = true },
                        onOpenSettings = openSettings,
                        onOpenGuide = {
                            guideTriggeredManually = true
                            showFeatureGuide = true
                        }
                    )
                }
                composable(TopDestination.Media.route) {
                    MediaCaptionsScreen(
                        onOpenSettings = openSettings,
                        onWatchProject = { project -> activePlayerProject = project }
                    )
                }
                composable(TopDestination.Models.route) {
                    ModelsScreen(
                        preferredPacks = preferredPacks,
                        onEditPreferredPacks = { showLanguageDialog = true }
                    )
                }
                composable(TopDestination.Style.route) {
                    AppearanceScreen()
                }
                composable(TopDestination.History.route) {
                    HistoryScreen()
                }
                composable(ROUTE_SETTINGS) {
                    SettingsScreen(
                        onOpenLanguagePrompt = { showLanguageDialog = true },
                        onOpenPermissionPopup = { showPermissionPopup = true },
                        onBack = {
                            if (!navController.popBackStack()) {
                                navController.navigate(TopDestination.Home.route) {
                                    popUpTo(TopDestination.Home.route) { inclusive = true }
                                    launchSingleTop = true
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}
