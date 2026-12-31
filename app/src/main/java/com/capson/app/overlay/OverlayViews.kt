package com.capson.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.capson.app.audio.CaptureState
import com.capson.app.audio.CaptureStatus
import com.capson.app.audio.LanguagePhase
import kotlin.math.abs
import kotlin.math.roundToInt

private fun Context.dp(value: Int): Int =
    TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics
    ).roundToInt()

@SuppressLint("ViewConstructor")
class FloatingBubbleView(
    context: Context,
    private val onTap: () -> Unit,
    private val onDragBy: (dx: Int, dy: Int) -> Unit,
    private val onDragFinished: () -> Unit
) : FrameLayout(context) {

    private val labelView: TextView
    private val bgDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
    }
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false

    init {
        background = bgDrawable
        elevation = context.dp(6).toFloat()

        labelView = TextView(context).apply {
            text = "CC"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        addView(
            labelView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
        applyVisualState(
            overlayState = OverlayState(),
            captureState = CaptureState()
        )
    }

    fun applyVisualState(overlayState: OverlayState, captureState: CaptureState) {
        val fillColor = when {
            overlayState.isRepositionMode -> Color.parseColor("#D97706")
            captureState.status == CaptureStatus.BLOCKED_OR_SILENT -> Color.parseColor("#DC2626")
            captureState.status == CaptureStatus.CAPTURING && captureState.vadSpeechProb >= 0.5f ->
                Color.parseColor("#059669")
            captureState.status == CaptureStatus.CAPTURING -> Color.parseColor("#2563EB")
            captureState.status == CaptureStatus.PAUSED -> Color.parseColor("#B45309")
            overlayState.isCaptionVisible -> Color.parseColor("#1D4ED8")
            else -> Color.parseColor("#334155")
        }
        val strokeColor = when {
            overlayState.isRepositionMode -> Color.parseColor("#FDE68A")
            captureState.status == CaptureStatus.BLOCKED_OR_SILENT -> Color.parseColor("#FCA5A5")
            captureState.status == CaptureStatus.CAPTURING && captureState.vadSpeechProb >= 0.5f ->
                Color.parseColor("#6EE7B7")
            overlayState.isCaptionVisible -> Color.parseColor("#93C5FD")
            else -> Color.parseColor("#64748B")
        }
        bgDrawable.setColor(fillColor)
        bgDrawable.setStroke(context.dp(2), strokeColor)
        alpha = overlayState.bubbleOpacity.coerceIn(0.35f, 1f)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                dragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val totalDx = event.rawX - downRawX
                val totalDy = event.rawY - downRawY
                if (!dragging && (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop)) {
                    dragging = true
                }
                if (dragging) {
                    val stepDx = (event.rawX - lastRawX).roundToInt()
                    val stepDy = (event.rawY - lastRawY).roundToInt()
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    if (stepDx != 0 || stepDy != 0) {
                        onDragBy(stepDx, stepDy)
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    onDragFinished()
                } else {
                    onTap()
                }
                dragging = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    onDragFinished()
                }
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}

@SuppressLint("ViewConstructor")
class QuickControlPanelView(
    context: Context,
    private val onStartOrTogglePauseCapture: () -> Unit,
    private val onStopCapture: () -> Unit,
    private val onRedetectLanguage: () -> Unit,
    private val onTogglePreview: () -> Unit,
    private val onToggleCaptions: () -> Unit,
    private val onToggleReposition: () -> Unit,
    private val onHideBubble: () -> Unit,
    private val onOpenApp: () -> Unit,
    private val onStopOverlay: () -> Unit,
    private val onCloseMenu: () -> Unit
) : LinearLayout(context) {

    private val subtitleLabel: TextView
    private val capturePrimaryButton: TextView
    private val captureStopButton: TextView
    private val redetectLanguageButton: TextView
    private val previewButton: TextView
    private val captionsButton: TextView
    private val repositionButton: TextView

    init {
        orientation = VERTICAL
        val padH = context.dp(12)
        val padV = context.dp(10)
        setPadding(padH, padV, padH, padV)
        elevation = context.dp(10).toFloat()
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = context.dp(14).toFloat()
            setColor(Color.parseColor("#EB0F172A"))
            setStroke(context.dp(1), Color.parseColor("#334155"))
        }

        val headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                TextView(context).apply {
                    text = "CapsOn"
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                },
                LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            )
            addView(
                TextView(context).apply {
                    text = "✕"
                    setTextColor(Color.parseColor("#94A3B8"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setPadding(context.dp(8), context.dp(2), context.dp(2), context.dp(2))
                    setOnClickListener { onCloseMenu() }
                }
            )
        }
        addView(headerRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        subtitleLabel = TextView(context).apply {
            setTextColor(Color.parseColor("#93C5FD"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(0, context.dp(2), 0, context.dp(6))
        }
        addView(subtitleLabel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        capturePrimaryButton = createMenuItem("Start Audio Capture", onStartOrTogglePauseCapture, Color.parseColor("#93C5FD"))
        captureStopButton = createMenuItem("Stop Audio Capture", onStopCapture, Color.parseColor("#FDE68A"))
        redetectLanguageButton = createMenuItem("Re-detect Language (TinyLID)", onRedetectLanguage, Color.parseColor("#A7F3D0"))
        previewButton = createMenuItem("", onTogglePreview)
        captionsButton = createMenuItem("", onToggleCaptions)
        repositionButton = createMenuItem("", onToggleReposition)

        addView(capturePrimaryButton)
        addView(captureStopButton)
        addView(redetectLanguageButton)
        addView(previewButton)
        addView(captionsButton)
        addView(repositionButton)
        addView(createMenuItem("Hide Floating Button", onHideBubble))
        addView(createMenuItem("Open CapsOn App", onOpenApp))
        addView(createMenuItem("Stop Overlay", onStopOverlay, accentColor = Color.parseColor("#FCA5A5")))
    }

    private fun createMenuItem(
        label: String,
        action: () -> Unit,
        accentColor: Int = Color.parseColor("#E2E8F0")
    ): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(accentColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
            minimumWidth = context.dp(196)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = context.dp(8).toFloat()
                setColor(Color.parseColor("#1E293B"))
            }
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(4)
            }
            setOnClickListener { action() }
        }
    }

    fun bind(state: OverlayState, captureState: CaptureState) {
        subtitleLabel.text = when {
            state.isRepositionMode -> "Reposition Mode (Drag subtitle box)"
            captureState.isRunning || captureState.status == CaptureStatus.REQUESTING_CONSENT ->
                captureState.statusMessage
            state.isCaptionVisible && state.isPreviewTextVisible -> "Overlay Preview Ready"
            state.isCaptionVisible -> "Overlay Ready"
            else -> "Captions Hidden"
        }

        capturePrimaryButton.text = when (captureState.status) {
            CaptureStatus.CAPTURING, CaptureStatus.BLOCKED_OR_SILENT -> "Pause Capture"
            CaptureStatus.PAUSED -> "Resume Capture"
            CaptureStatus.REQUESTING_CONSENT -> "Waiting for Consent..."
            CaptureStatus.IDLE, CaptureStatus.ERROR ->
                if (captureState.settings.microphoneFallbackEnabled) {
                    "Start Mic Fallback Capture"
                } else {
                    "Start Audio Capture"
                }
        }
        captureStopButton.visibility = if (captureState.isRunning) View.VISIBLE else View.GONE
        redetectLanguageButton.visibility = if (captureState.isRunning) View.VISIBLE else View.GONE
        previewButton.visibility = if (captureState.isRunning) View.GONE else View.VISIBLE

        previewButton.text = if (state.isPreviewTextVisible) "Hide Sample Preview" else "Show Sample Preview"
        captionsButton.text = if (state.isCaptionVisible) "Hide Caption Overlay" else "Show Caption Overlay"
        repositionButton.text = if (state.isRepositionMode) "Lock Caption Position" else "Move Caption Position"
    }
}

@SuppressLint("ViewConstructor")
class SubtitleOverlayView(
    context: Context,
    private val onDragBy: (dx: Int, dy: Int) -> Unit,
    private val onDragFinished: () -> Unit,
    private val onLockClicked: () -> Unit
) : LinearLayout(context) {

    private val editHeaderRow: LinearLayout
    private val subtitleCard: TextView
    private val cardBackground = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = context.dp(10).toFloat()
    }
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false
    private var allowDrag = false

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL

        editHeaderRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(10), context.dp(4), context.dp(6), context.dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = context.dp(8).toFloat()
                setColor(Color.parseColor("#E61E293B"))
                setStroke(context.dp(1), Color.parseColor("#60A5FA"))
            }

            addView(
                TextView(context).apply {
                    text = "Drag subtitles"
                    setTextColor(Color.parseColor("#DBEAFE"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    typeface = Typeface.create(Typeface.DEFAULT, 500, false)
                },
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = context.dp(10)
                }
            )
            addView(
                TextView(context).apply {
                    text = "Lock"
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    setPadding(context.dp(10), context.dp(4), context.dp(10), context.dp(4))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = context.dp(6).toFloat()
                        setColor(Color.parseColor("#2563EB"))
                    }
                    setOnClickListener { onLockClicked() }
                }
            )
        }
        addView(
            editHeaderRow,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = context.dp(6)
            }
        )

        subtitleCard = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            gravity = Gravity.CENTER
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(4f, 0f, 2f, Color.BLACK)
            setPadding(context.dp(14), context.dp(8), context.dp(14), context.dp(8))
            background = cardBackground
        }
        addView(subtitleCard, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    fun bind(state: OverlayState, captureState: CaptureState, maxCardWidthPx: Int) {
        allowDrag = state.isRepositionMode
        editHeaderRow.visibility = if (state.isRepositionMode) View.VISIBLE else View.GONE

        val bgColor = if (captureState.isBlockedOrDrmSuspected) {
            Color.parseColor("#D97F1D1D")
        } else {
            Color.parseColor("#C2090D16")
        }
        cardBackground.setColor(bgColor)
        when {
            state.isRepositionMode -> cardBackground.setStroke(context.dp(2), Color.parseColor("#60A5FA"))
            captureState.isBlockedOrDrmSuspected -> cardBackground.setStroke(context.dp(1), Color.parseColor("#FCA5A5"))
            else -> cardBackground.setStroke(0, Color.TRANSPARENT)
        }

        subtitleCard.maxWidth = maxCardWidthPx.coerceAtLeast(context.dp(180))
        val lang = captureState.languageState
        subtitleCard.text = when {
            captureState.status == CaptureStatus.BLOCKED_OR_SILENT ->
                "Audio capture blocked by active app or DRM (silence received)"
            captureState.status == CaptureStatus.PAUSED ->
                "Capture paused • Permission kept alive (tap Resume)"
            captureState.status == CaptureStatus.CAPTURING && lang.phase == LanguagePhase.DOWNLOADING_MODEL ->
                "${lang.statusDetail}\nCaptions will begin as soon as the model is ready."
            captureState.status == CaptureStatus.CAPTURING && lang.phase == LanguagePhase.MODEL_READY ->
                "${lang.statusDetail}\nLive streaming transcription activates in Milestone 5."
            captureState.status == CaptureStatus.CAPTURING && lang.phase != LanguagePhase.IDLE ->
                lang.statusDetail
            captureState.status == CaptureStatus.CAPTURING ->
                "${captureState.statusMessage} • Live transcription arrives in M5"
            captureState.status == CaptureStatus.REQUESTING_CONSENT ->
                "Waiting for Android screen/audio capture consent..."
            state.isPreviewTextVisible -> state.activeSubtitleText
            state.isRepositionMode -> "Caption box position unlocked — drag anywhere"
            else -> ""
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!allowDrag) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                dragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val totalDx = event.rawX - downRawX
                val totalDy = event.rawY - downRawY
                if (!dragging && (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop)) {
                    dragging = true
                }
                if (dragging) {
                    val stepDx = (event.rawX - lastRawX).roundToInt()
                    val stepDy = (event.rawY - lastRawY).roundToInt()
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    if (stepDx != 0 || stepDy != 0) {
                        onDragBy(stepDx, stepDy)
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    onDragFinished()
                }
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
