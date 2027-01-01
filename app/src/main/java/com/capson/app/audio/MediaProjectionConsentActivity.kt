package com.capson.app.audio

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.capson.app.diagnostics.DiagnosticLogRepository
import com.capson.app.models.PrewarmedModelsCache

class MediaProjectionConsentActivity : ComponentActivity() {
    private var launchedPrompt = false

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            CaptureConsentHelper.handleActivityResult(this, result.resultCode, result.data)
            finish()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && !launchedPrompt) {
            launchedPrompt = true
            PrewarmedModelsCache.prewarmIfNeeded(this)
            CaptureRepository.setRequestingConsent()
            runCatching {
                projectionLauncher.launch(CaptureConsentHelper.buildScreenCaptureIntent(this))
            }.onFailure { err ->
                DiagnosticLogRepository.log(
                    "Capture",
                    "Failed to launch MediaProjection prompt from background: ${err.message}",
                    isError = true
                )
                CaptureRepository.setIdle(
                    error = "This phone blocked launching the screen-cast prompt over another app. Start Live Cast inside CapsOn or switch to Speaker Mic.",
                    castBlockedBySystem = true
                )
                finish()
            }
        }
    }

    companion object {
        fun launch(context: Context) {
            val intent = Intent(context, MediaProjectionConsentActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            runCatching {
                context.startActivity(intent)
            }.onFailure { err ->
                DiagnosticLogRepository.log(
                    "Capture",
                    "OS blocked background launch of MediaProjectionConsentActivity: ${err.message}",
                    isError = true
                )
                CaptureRepository.setIdle(
                    error = "Background screen-cast prompt was blocked by your phone. Open CapsOn and tap Live Cast On, or allow background pop-ups.",
                    castBlockedBySystem = true
                )
            }
        }
    }
}
