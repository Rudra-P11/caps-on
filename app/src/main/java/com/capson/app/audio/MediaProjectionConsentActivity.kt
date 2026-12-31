package com.capson.app.audio

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Transparent consent launcher so tapping Start Captions from the floating CC bubble
 * over another app can request MediaProjection consent cleanly on Android 11-15.
 */
class MediaProjectionConsentActivity : ComponentActivity() {

    private var launchedPrompt = false

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            CaptureService.startWithProjection(this, result.resultCode, data)
        } else {
            CaptureRepository.setIdle("Screen/audio capture permission was cancelled.")
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && !launchedPrompt) {
            launchedPrompt = true
            PrewarmedModelsCache.prewarmIfNeeded(this)
            CaptureRepository.setRequestingConsent()
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projectionLauncher.launch(manager.createScreenCaptureIntent())
        }
    }

    companion object {
        fun launch(context: Context) {
            val intent = Intent(context, MediaProjectionConsentActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            context.startActivity(intent)
        }
    }
}
