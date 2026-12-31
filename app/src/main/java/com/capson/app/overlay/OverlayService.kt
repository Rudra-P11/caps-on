package com.capson.app.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.capson.app.MainActivity
import com.capson.app.audio.CaptureRepository
import com.capson.app.audio.CaptureService
import com.capson.app.audio.CaptureState
import com.capson.app.audio.CaptureStatus
import com.capson.app.diagnostics.DiagnosticLogRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class OverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectorJob: Job? = null

    private lateinit var windowContext: Context
    private lateinit var windowManager: WindowManager
    private var bubbleView: FloatingBubbleView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var menuView: QuickControlPanelView? = null
    private var menuParams: WindowManager.LayoutParams? = null
    private var subtitleView: SubtitleOverlayView? = null
    private var subtitleParams: WindowManager.LayoutParams? = null

    private var latestOverlayState = OverlayState()
    private var latestCaptureState = CaptureState()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        initWindowContextAndManager()
        OverlayRepository.ensureLoaded(this)
        CaptureRepository.ensureLoaded(this)
        ensureNotificationChannel()
    }

    private fun initWindowContextAndManager() {
        val displayManager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        val ctx = if (display != null) {
            runCatching {
                createDisplayContext(display)
                    .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            }.getOrElse { this }
        } else {
            this
        }
        windowContext = ctx
        windowManager = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        promoteToForeground(OverlayRepository.state.value)

        when (intent?.action) {
            ACTION_STOP -> {
                OverlayRepository.setServiceRunning(false)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_CAPTIONS -> OverlayRepository.toggleCaptionVisible()
            ACTION_SHOW_BUBBLE -> OverlayRepository.setBubbleVisible(true)
            ACTION_TOGGLE_REPOSITION -> OverlayRepository.toggleRepositionMode()
            else -> {
                OverlayRepository.setBubbleVisible(true)
                OverlayRepository.setServiceRunning(true)
            }
        }

        if (collectorJob == null) {
            collectorJob = serviceScope.launch {
                combine(
                    OverlayRepository.state,
                    CaptureRepository.state
                ) { overlay, capture -> overlay to capture }
                    .collect { (overlay, capture) ->
                        latestOverlayState = overlay
                        latestCaptureState = capture
                        if (overlay.isOverlayServiceRunning) {
                            syncWindows(overlay, capture)
                            updateNotification(overlay)
                        }
                    }
            }
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (latestOverlayState.isOverlayServiceRunning) {
            syncWindows(latestOverlayState, latestCaptureState, forceReposition = true)
        }
    }

    override fun onDestroy() {
        collectorJob?.cancel()
        collectorJob = null
        removeAllViews()
        OverlayRepository.setServiceRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteToForeground(state: OverlayState) {
        val notification = buildNotification(state)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "CapsOn Floating Overlay",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps the CapsOn floating control button and subtitle overlay active."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun updateNotification(state: OverlayState) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun buildNotification(state: OverlayState): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val toggleCaptionsIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, OverlayService::class.java).setAction(ACTION_TOGGLE_CAPTIONS),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val showBubbleIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, OverlayService::class.java).setAction(ACTION_SHOW_BUBBLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            103,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val statusText = when {
            !state.isBubbleVisible -> "Floating button hidden • Tap Show Button to restore"
            state.isRepositionMode -> "Caption reposition mode active"
            state.isCaptionVisible -> "Overlay active (locked pass-through)"
            else -> "Captions hidden • Floating button ready"
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setContentTitle("CapsOn Overlay")
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(
                0,
                if (state.isCaptionVisible) "Hide Captions" else "Show Captions",
                toggleCaptionsIntent
            )

        if (!state.isBubbleVisible) {
            builder.addAction(0, "Show Button", showBubbleIntent)
        }
        builder.addAction(0, "Stop", stopIntent)
        return builder.build()
    }

    private fun syncWindows(
        overlayState: OverlayState,
        captureState: CaptureState,
        forceReposition: Boolean = false
    ) {
        val metrics = usableScreenMetrics()

        syncSubtitleWindow(overlayState, captureState, metrics, forceReposition)
        syncBubbleWindow(overlayState, captureState, metrics, forceReposition)
        syncQuickMenuWindow(overlayState, captureState, metrics)
    }

    private fun syncSubtitleWindow(
        state: OverlayState,
        captureState: CaptureState,
        metrics: ScreenMetrics,
        forceReposition: Boolean
    ) {
        val hasCaptureContent = captureState.isRunning || captureState.status == CaptureStatus.REQUESTING_CONSENT
        val shouldShow = state.isCaptionVisible &&
            (hasCaptureContent || state.isPreviewTextVisible || state.isRepositionMode)
        if (!shouldShow) {
            removeViewSafely(subtitleView)
            subtitleView = null
            subtitleParams = null
            return
        }

        val view = subtitleView ?: SubtitleOverlayView(
            context = windowContext,
            onDragBy = { dx, dy ->
                val params = subtitleParams ?: return@SubtitleOverlayView
                val v = subtitleView ?: return@SubtitleOverlayView
                val m = usableScreenMetrics()
                val viewW = v.width.coerceAtLeast(dp(180))
                val viewH = v.height.coerceAtLeast(dp(56))
                val margin = dp(8)
                params.x = (params.x + dx).coerceIn(
                    m.left + margin,
                    (m.right - viewW - margin).coerceAtLeast(m.left + margin)
                )
                params.y = (params.y + dy).coerceIn(
                    m.top + margin,
                    (m.bottom - viewH - margin).coerceAtLeast(m.top + margin)
                )
                runCatching { windowManager.updateViewLayout(v, params) }
            },
            onDragFinished = {
                val params = subtitleParams ?: return@SubtitleOverlayView
                val v = subtitleView ?: return@SubtitleOverlayView
                val m = usableScreenMetrics()
                val viewW = v.width.coerceAtLeast(dp(180))
                val viewH = v.height.coerceAtLeast(dp(56))
                val margin = dp(8)
                val xFrac = OverlayCoordinates.topLeftPxToFraction(
                    params.x - m.left, m.width, viewW, margin
                )
                val yFrac = OverlayCoordinates.topLeftPxToFraction(
                    params.y - m.top, m.height, viewH, margin
                )
                OverlayRepository.updateCaptionPosition(this, xFrac, yFrac)
            },
            onLockClicked = { OverlayRepository.setRepositionMode(false) }
        ).also { subtitleView = it }

        val style = state.captionStyle
        val horizMarginPx = dp(style.horizontalMarginDp)
        val availWidth = (metrics.width - (horizMarginPx * 2)).coerceAtLeast(dp(160))
        view.bind(state, captureState, availWidth)

        val (estimatedWidth, estimatedHeight) = measureExpectedSize(view, availWidth)

        val flags = if (state.isRepositionMode) {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }

        val params = subtitleParams ?: WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }.also { subtitleParams = it }

        params.flags = flags
        params.alpha = if (!state.isRepositionMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val inputManager = getSystemService(Context.INPUT_SERVICE) as? InputManager
            inputManager?.maximumObscuringOpacityForTouch ?: 0.8f
        } else {
            1.0f
        }

        if (view.parent == null || forceReposition || !state.isRepositionMode) {
            val xPos = when (style.positionPreset) {
                CaptionPositionPreset.CUSTOM -> metrics.left + OverlayCoordinates.fractionToTopLeftPx(
                    state.captionXFraction, metrics.width, estimatedWidth, dp(8)
                )
                CaptionPositionPreset.BOTTOM, CaptionPositionPreset.TOP -> when (style.horizontalAlignment) {
                    CaptionTextAlign.LEFT -> metrics.left + horizMarginPx
                    CaptionTextAlign.CENTER -> metrics.left + ((metrics.width - estimatedWidth) / 2)
                    CaptionTextAlign.RIGHT -> (metrics.right - horizMarginPx - estimatedWidth)
                        .coerceAtLeast(metrics.left + horizMarginPx)
                }
            }
            val vertOffsetPx = dp(style.verticalOffsetDp)
            val yPos = when (style.positionPreset) {
                CaptionPositionPreset.CUSTOM -> metrics.top + OverlayCoordinates.fractionToTopLeftPx(
                    state.captionYFraction, metrics.height, estimatedHeight, dp(8)
                )
                CaptionPositionPreset.TOP ->
                    (metrics.top + vertOffsetPx).coerceAtMost(
                        (metrics.bottom - estimatedHeight - dp(8)).coerceAtLeast(metrics.top)
                    )
                CaptionPositionPreset.BOTTOM ->
                    (metrics.bottom - estimatedHeight - vertOffsetPx).coerceAtLeast(metrics.top + dp(8))
            }
            params.x = xPos
            params.y = yPos
        }

        if (view.parent == null) {
            runCatching { windowManager.addView(view, params) }
                .onFailure { err ->
                    handleOverlayWindowBlocked(err)
                }
        } else {
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }

    private fun handleOverlayWindowBlocked(err: Throwable) {
        val message = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            "Floating overlay is restricted by Android. Open App Info → ⋮ → Allow restricted settings, or read live captions inside CapsOn."
        } else {
            "Enable Display over other apps to float subtitles over other apps, or view live captions inside CapsOn."
        }
        DiagnosticLogRepository.log("Overlay", "Overlay addView blocked (${err.javaClass.simpleName}): ${err.message}", isError = true)
        OverlayRepository.setServiceRunning(false, error = message)
        stopSelf()
    }

    private fun syncBubbleWindow(
        state: OverlayState,
        captureState: CaptureState,
        metrics: ScreenMetrics,
        forceReposition: Boolean
    ) {
        if (!state.isBubbleVisible) {
            removeViewSafely(bubbleView)
            bubbleView = null
            bubbleParams = null
            return
        }

        val bubblePx = dp(state.bubbleSizeDp)
        val margin = dp(8)
        val view = bubbleView ?: FloatingBubbleView(
            context = windowContext,
            onTap = { OverlayRepository.toggleQuickMenu() },
            onDragBy = { dx, dy ->
                val params = bubbleParams ?: return@FloatingBubbleView
                val v = bubbleView ?: return@FloatingBubbleView
                val m = usableScreenMetrics()
                params.x = (params.x + dx).coerceIn(
                    m.left + margin,
                    (m.right - bubblePx - margin).coerceAtLeast(m.left + margin)
                )
                params.y = (params.y + dy).coerceIn(
                    m.top + margin,
                    (m.bottom - bubblePx - margin).coerceAtLeast(m.top + margin)
                )
                runCatching { windowManager.updateViewLayout(v, params) }
                if (latestOverlayState.isQuickMenuOpen) {
                    OverlayRepository.closeQuickMenu()
                }
            },
            onDragFinished = {
                val params = bubbleParams ?: return@FloatingBubbleView
                val m = usableScreenMetrics()
                val xFrac = OverlayCoordinates.topLeftPxToFraction(
                    params.x - m.left, m.width, bubblePx, margin
                )
                val yFrac = OverlayCoordinates.topLeftPxToFraction(
                    params.y - m.top, m.height, bubblePx, margin
                )
                OverlayRepository.updateBubblePosition(this, xFrac, yFrac)
            }
        ).also { bubbleView = it }

        view.applyVisualState(state, captureState)

        val params = bubbleParams ?: WindowManager.LayoutParams(
            bubblePx,
            bubblePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }.also { bubbleParams = it }

        params.width = bubblePx
        params.height = bubblePx
        if (view.parent == null || forceReposition) {
            params.x = metrics.left + OverlayCoordinates.fractionToTopLeftPx(
                state.bubbleXFraction, metrics.width, bubblePx, margin
            )
            params.y = metrics.top + OverlayCoordinates.fractionToTopLeftPx(
                state.bubbleYFraction, metrics.height, bubblePx, margin
            )
        }

        if (view.parent == null) {
            runCatching { windowManager.addView(view, params) }
                .onFailure { err ->
                    handleOverlayWindowBlocked(err)
                }
        } else {
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }

    private fun syncQuickMenuWindow(
        state: OverlayState,
        captureState: CaptureState,
        metrics: ScreenMetrics
    ) {
        if (!state.isQuickMenuOpen || !state.isBubbleVisible) {
            removeViewSafely(menuView)
            menuView = null
            menuParams = null
            return
        }

        val view = menuView ?: QuickControlPanelView(
            context = windowContext,
            onStartOrTogglePauseCapture = {
                OverlayRepository.closeQuickMenu()
                when (latestCaptureState.status) {
                    CaptureStatus.CAPTURING, CaptureStatus.BLOCKED_OR_SILENT ->
                        CaptureService.pause(this)
                    CaptureStatus.PAUSED -> {
                        OverlayRepository.setCaptionVisible(true)
                        CaptureService.resume(this)
                    }
                    CaptureStatus.IDLE, CaptureStatus.ERROR -> {
                        OverlayRepository.setCaptionVisible(true)
                        CaptureService.startRequestedMode(this)
                    }
                    CaptureStatus.REQUESTING_CONSENT -> {}
                }
            },
            onStopCapture = {
                OverlayRepository.closeQuickMenu()
                CaptureService.stop(this)
            },
            onRedetectLanguage = {
                OverlayRepository.closeQuickMenu()
                CaptureRepository.enableAutoDetectAndApply(this)
            },
            onTogglePreview = {
                OverlayRepository.setPreviewTextVisible(this, !latestOverlayState.isPreviewTextVisible)
                OverlayRepository.closeQuickMenu()
            },
            onToggleCaptions = {
                OverlayRepository.toggleCaptionVisible()
                OverlayRepository.closeQuickMenu()
            },
            onToggleReposition = {
                OverlayRepository.toggleRepositionMode()
            },
            onHideBubble = {
                OverlayRepository.setBubbleVisible(false)
            },
            onOpenCaptionSettings = {
                OverlayRepository.closeQuickMenu()
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_OPEN_TAB, "style")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
            },
            onOpenApp = {
                OverlayRepository.closeQuickMenu()
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_OPEN_TAB, "home")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
            },
            onStopOverlay = {
                OverlayRepository.setServiceRunning(false)
                stopSelf()
            },
            onCloseMenu = {
                OverlayRepository.closeQuickMenu()
            }
        ).also { menuView = it }

        view.bind(state, captureState)

        val (panelWidth, panelHeight) = measureExpectedSize(view, metrics.width - dp(24))
        val bubblePx = dp(state.bubbleSizeDp)
        val bParams = bubbleParams
        val bubbleLeft = bParams?.x ?: (metrics.right - bubblePx - dp(12))
        val bubbleTop = bParams?.y ?: (metrics.top + metrics.height / 2)

        val placeLeftOfBubble = bubbleLeft > (metrics.left + metrics.width / 2)
        val targetX = if (placeLeftOfBubble) {
            (bubbleLeft - panelWidth - dp(8)).coerceAtLeast(metrics.left + dp(8))
        } else {
            (bubbleLeft + bubblePx + dp(8)).coerceAtMost(
                (metrics.right - panelWidth - dp(8)).coerceAtLeast(metrics.left + dp(8))
            )
        }
        val targetY = bubbleTop.coerceIn(
            metrics.top + dp(8),
            (metrics.bottom - panelHeight - dp(8)).coerceAtLeast(metrics.top + dp(8))
        )

        val params = menuParams ?: WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }.also { menuParams = it }

        params.x = targetX
        params.y = targetY

        if (view.parent == null) {
            runCatching { windowManager.addView(view, params) }
                .onFailure { err ->
                    handleOverlayWindowBlocked(err)
                }
        } else {
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }

    private fun measureExpectedSize(view: View, maxWidthPx: Int): Pair<Int, Int> {
        val wSpec = View.MeasureSpec.makeMeasureSpec(maxWidthPx, View.MeasureSpec.AT_MOST)
        val hSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        view.measure(wSpec, hSpec)
        return view.measuredWidth.coerceAtLeast(dp(120)) to view.measuredHeight.coerceAtLeast(dp(48))
    }

    private fun removeAllViews() {
        removeViewSafely(menuView)
        removeViewSafely(bubbleView)
        removeViewSafely(subtitleView)
        menuView = null
        menuParams = null
        bubbleView = null
        bubbleParams = null
        subtitleView = null
        subtitleParams = null
    }

    private fun removeViewSafely(view: View?) {
        if (view != null && view.parent != null) {
            runCatching { windowManager.removeViewImmediate(view) }
        }
    }

    private data class ScreenMetrics(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    ) {
        val width: Int get() = (right - left).coerceAtLeast(1)
        val height: Int get() = (bottom - top).coerceAtLeast(1)
    }

    private fun usableScreenMetrics(): ScreenMetrics {
        return runCatching {
            val wm = windowManager.currentWindowMetrics
            val bounds = wm.bounds
            val insets = wm.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.displayCutout()
            )
            val navInsets = wm.windowInsets.getInsets(WindowInsets.Type.navigationBars())
            ScreenMetrics(
                left = bounds.left + insets.left,
                top = bounds.top + insets.top,
                right = bounds.right - insets.right,
                bottom = bounds.bottom - insets.bottom - navInsets.bottom
            )
        }.getOrElse {
            val dm = resources.displayMetrics
            ScreenMetrics(
                left = 0,
                top = 0,
                right = dm.widthPixels,
                bottom = dm.heightPixels
            )
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).roundToInt()

    companion object {
        private const val CHANNEL_ID = "capson_overlay_channel"
        private const val NOTIFICATION_ID = 2001

        const val ACTION_START = "com.capson.app.overlay.ACTION_START"
        const val ACTION_STOP = "com.capson.app.overlay.ACTION_STOP"
        const val ACTION_TOGGLE_CAPTIONS = "com.capson.app.overlay.ACTION_TOGGLE_CAPTIONS"
        const val ACTION_SHOW_BUBBLE = "com.capson.app.overlay.ACTION_SHOW_BUBBLE"
        const val ACTION_TOGGLE_REPOSITION = "com.capson.app.overlay.ACTION_TOGGLE_REPOSITION"

        fun start(context: Context) {
            val intent = Intent(context, OverlayService::class.java).setAction(ACTION_START)
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onFailure { err ->
                    OverlayRepository.setServiceRunning(false, error = err.message)
                }
        }

        fun stop(context: Context) {
            val intent = Intent(context, OverlayService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }
    }
}
