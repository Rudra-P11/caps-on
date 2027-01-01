package com.capson.app.models

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

data class DeviceCompatibilitySnapshot(
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdkInt: Int,
    val supportedAbis: List<String>,
    val supportsArm64: Boolean,
    val isSamsungDevice: Boolean,
    val hasRecordAudioPermission: Boolean,
    val hasOverlayPermission: Boolean,
    val hasNotificationPermission: Boolean,
    val requiresNotificationRuntimePermission: Boolean,
    val isIgnoringBatteryOptimizations: Boolean
) {
    val canStartOverlay: Boolean
        get() = hasOverlayPermission

    // Overlay is recommended for floating over apps, but never mandatory for in-app live captions.
    val areCorePermissionsGranted: Boolean
        get() = hasRecordAudioPermission && hasNotificationPermission
}

object DeviceCompatibility {
    fun inspect(context: Context): DeviceCompatibilitySnapshot {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val requiresNotifications = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val hasNotification = if (requiresNotifications) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        return DeviceCompatibilitySnapshot(
            manufacturer = Build.MANUFACTURER ?: "Unknown",
            model = Build.MODEL ?: "Unknown",
            androidRelease = Build.VERSION.RELEASE ?: "Unknown",
            sdkInt = Build.VERSION.SDK_INT,
            supportedAbis = abis,
            supportsArm64 = abis.contains("arm64-v8a"),
            isSamsungDevice = Build.MANUFACTURER.equals("samsung", ignoreCase = true),
            hasRecordAudioPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED,
            hasOverlayPermission = Settings.canDrawOverlays(context),
            hasNotificationPermission = hasNotification,
            requiresNotificationRuntimePermission = requiresNotifications,
            isIgnoringBatteryOptimizations =
                powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
        )
    }

    fun openOverlaySettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations(context: Context) {
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { openBatteryOptimizationSettings(context) }
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

class OnboardingPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("capson_onboarding", Context.MODE_PRIVATE)

    var hasCompletedFirstLaunchPrompt: Boolean
        get() = prefs.getBoolean(KEY_COMPLETED_FIRST_LAUNCH, false)
        set(value) = prefs.edit().putBoolean(KEY_COMPLETED_FIRST_LAUNCH, value).apply()

    var hasDismissedStartupPermissionPopup: Boolean
        get() = prefs.getBoolean(KEY_DISMISSED_PERMISSION_POPUP, false)
        set(value) = prefs.edit().putBoolean(KEY_DISMISSED_PERMISSION_POPUP, value).apply()

    var preferredPackFiles: Set<String>
        get() = prefs.getStringSet(KEY_PREFERRED_PACKS, emptySet()).orEmpty()
        set(value) = prefs.edit().putStringSet(KEY_PREFERRED_PACKS, value.toSet()).apply()

    var hasSeenFeatureGuide: Boolean
        get() = prefs.getBoolean(KEY_SEEN_FEATURE_GUIDE, false)
        set(value) = prefs.edit().putBoolean(KEY_SEEN_FEATURE_GUIDE, value).apply()

    var hasDismissedHomeTips: Boolean
        get() = prefs.getBoolean(KEY_DISMISSED_HOME_TIPS, false)
        set(value) = prefs.edit().putBoolean(KEY_DISMISSED_HOME_TIPS, value).apply()

    companion object {
        private const val KEY_COMPLETED_FIRST_LAUNCH = "completed_first_launch"
        private const val KEY_DISMISSED_PERMISSION_POPUP = "dismissed_permission_popup"
        private const val KEY_PREFERRED_PACKS = "preferred_pack_files"
        private const val KEY_SEEN_FEATURE_GUIDE = "seen_feature_guide"
        private const val KEY_DISMISSED_HOME_TIPS = "dismissed_home_tips"
    }
}
