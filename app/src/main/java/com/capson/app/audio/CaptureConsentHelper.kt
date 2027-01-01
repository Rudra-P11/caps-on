package com.capson.app.audio

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import com.capson.app.diagnostics.DiagnosticLogRepository
import com.capson.app.models.PrewarmedModelsCache

object CaptureConsentHelper {
    /**
     * Builds Android's screen capture consent Intent.
     * On Android 14+ (API 34+), requests default-display audio capture directly so the OS
     * skips the "Single app vs Entire screen" picker that often interrupts switching apps.
     */
    fun buildScreenCaptureIntent(context: Context): Intent {
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val defaultDisplayIntent = runCatching {
                manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            }.getOrNull()
            if (defaultDisplayIntent != null) return defaultDisplayIntent
        }
        return manager.createScreenCaptureIntent()
    }

    fun handleActivityResult(context: Context, resultCode: Int, data: Intent?): Boolean {
        if (resultCode == Activity.RESULT_OK && data != null) {
            PrewarmedModelsCache.prewarmIfNeeded(context)
            CaptureService.startWithProjection(context, resultCode, data)
            return true
        }
        DiagnosticLogRepository.log(
            "Capture",
            "MediaProjection consent cancelled or blocked by system (resultCode=$resultCode)",
            isError = true
        )
        CaptureRepository.setIdle(
            error = "Screen cast permission was cancelled or blocked by this phone. Tap Live Cast to retry or switch to Speaker Mic.",
            castBlockedBySystem = true
        )
        return false
    }
}
