package com.capson.app.overlay

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.capson.app.audio.CaptureRepository
import com.capson.app.audio.CaptureService
import com.capson.app.audio.CaptureStatus
import com.capson.app.audio.MediaProjectionConsentActivity

/**
 * Android Quick Settings pull-down tile for 1-tap Live Cast & floating subtitle control
 * from inside any video or streaming application.
 */
class CapsOnTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileVisual()
    }

    override fun onClick() {
        super.onClick()
        CaptureRepository.ensureLoaded(applicationContext)
        OverlayRepository.ensureLoaded(applicationContext)

        val capture = CaptureRepository.state.value
        val overlay = OverlayRepository.state.value

        when (capture.status) {
            CaptureStatus.CAPTURING, CaptureStatus.BLOCKED_OR_SILENT -> {
                CaptureService.pause(applicationContext)
                syncTileVisual()
            }
            CaptureStatus.PAUSED -> {
                OverlayRepository.setCaptionVisible(true)
                CaptureService.resume(applicationContext)
                syncTileVisual()
            }
            CaptureStatus.REQUESTING_CONSENT -> {
                syncTileVisual()
            }
            CaptureStatus.IDLE, CaptureStatus.ERROR -> {
                if (!overlay.isOverlayServiceRunning) {
                    OverlayService.start(applicationContext)
                }
                if (capture.settings.microphoneFallbackEnabled) {
                    CaptureService.startRequestedMode(applicationContext)
                    syncTileVisual()
                } else {
                    // Launch transparent consent activity cleanly through TileService collapse API.
                    val intent = Intent(applicationContext, MediaProjectionConsentActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        val pending = PendingIntent.getActivity(
                            applicationContext,
                            42,
                            intent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        runCatching { startActivityAndCollapse(pending) }
                    } else {
                        @Suppress("DEPRECATION")
                        runCatching { startActivityAndCollapse(intent) }
                    }
                }
            }
        }
    }

    private fun syncTileVisual() {
        val tile = qsTile ?: return
        val capture = CaptureRepository.state.value
        val overlay = OverlayRepository.state.value

        when {
            capture.status == CaptureStatus.CAPTURING -> {
                tile.state = Tile.STATE_ACTIVE
                tile.label = "Live Cast"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "Pause"
                }
            }
            capture.status == CaptureStatus.PAUSED -> {
                tile.state = Tile.STATE_ACTIVE
                tile.label = "Live Cast"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "Paused • Resume"
                }
            }
            overlay.isOverlayServiceRunning -> {
                tile.state = Tile.STATE_ACTIVE
                tile.label = "Live Cast"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "Overlay Ready"
                }
            }
            else -> {
                tile.state = Tile.STATE_INACTIVE
                tile.label = "CapsOn"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "Start Live Cast"
                }
            }
        }
        tile.updateTile()
    }

    companion object {
        fun requestRefresh(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, CapsOnTileService::class.java)
                )
            }
        }
    }
}
