package com.capson.app.overlay

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextUtils
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.capson.app.audio.CaptionWordFormatter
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

private fun Context.dpFloat(value: Float): Float =
    TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value,
        resources.displayMetrics
    )

private fun applyAlphaToColor(argb: Int, opacity: Float): Int {
    val alpha = (opacity.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
    return (argb and 0x00FFFFFF) or (alpha shl 24)
}

class OutlinedSubtitleTextView(context: Context) : TextView(context) {
    private var outlineEnabled = false
    private var outlineWidthPx = 0f
    private var outlineColor = Color.BLACK
    private var fillColor = Color.WHITE

    fun configureOutline(enabled: Boolean, widthPx: Float, color: Int, textColor: Int) {
        outlineEnabled = enabled && widthPx > 0f
        outlineWidthPx = widthPx
        outlineColor = color
        fillColor = textColor
        setTextColor(textColor)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (outlineEnabled) {
            val savedStyle = paint.style
            val savedWidth = paint.strokeWidth
            val savedJoin = paint.strokeJoin

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = outlineWidthPx
            paint.strokeJoin = Paint.Join.ROUND
            setTextColor(outlineColor)
            super.onDraw(canvas)

            paint.style = savedStyle
            paint.strokeWidth = savedWidth
            paint.strokeJoin = savedJoin
            setTextColor(fillColor)
        }
        super.onDraw(canvas)
    }
}

private class TickerScrollView(context: Context) : HorizontalScrollView(context) {
    var maxViewportWidthPx: Int = Int.MAX_VALUE
    var fillViewportWidthPx: Int = 0

    init {
        isHorizontalScrollBarEnabled = false
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        isFillViewport = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val child = if (childCount > 0) getChildAt(0) else null
        if (child == null) {
            setMeasuredDimension(0, 0)
            return
        }
        val cap = maxViewportWidthPx.coerceAtLeast(1)
        child.measure(
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            heightMeasureSpec
        )
        val desiredW = if (fillViewportWidthPx > 0) {
            fillViewportWidthPx.coerceAtMost(cap)
        } else {
            child.measuredWidth.coerceAtMost(cap)
        }
        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(child.measuredHeight, heightMeasureSpec)
        )
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean = false
}

@SuppressLint("ViewConstructor")
class FloatingBubbleView(
    context: Context,
    private val onTap: () -> Unit,
    private val onDragBy: (dx: Int, dy: Int) -> Unit,
    private val onDragFinished: () -> Unit
) : FrameLayout(context) {

    private val labelView: TextView
    private val bgDrawable = GradientDrawable()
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        addView(
            labelView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
        applyVisualState(OverlayState(), CaptureState())
    }

    fun applyVisualState(overlayState: OverlayState, captureState: CaptureState) {
        val fillColor = when {
            overlayState.isRepositionMode -> Color.parseColor("#D97706")
            captureState.status == CaptureStatus.BLOCKED_OR_SILENT -> Color.parseColor("#DC2626")
            captureState.status == CaptureStatus.CAPTURING && captureState.vadSpeechProb >= 0.5f ->
                Color.parseColor("#059669")
            captureState.status == CaptureStatus.CAPTURING -> overlayState.bubbleColorPreset.fillArgb
            captureState.status == CaptureStatus.PAUSED -> Color.parseColor("#B45309")
            overlayState.isCaptionVisible -> overlayState.bubbleColorPreset.fillArgb
            else -> Color.parseColor("#334155")
        }
        val strokeColor = when {
            overlayState.isRepositionMode -> Color.parseColor("#FDE68A")
            captureState.status == CaptureStatus.BLOCKED_OR_SILENT -> Color.parseColor("#FCA5A5")
            captureState.status == CaptureStatus.CAPTURING && captureState.vadSpeechProb >= 0.5f ->
                Color.parseColor("#6EE7B7")
            overlayState.isCaptionVisible -> overlayState.bubbleColorPreset.strokeArgb
            else -> Color.parseColor("#64748B")
        }

        when (overlayState.bubbleShape) {
            BubbleShapeStyle.CIRCLE -> {
                bgDrawable.shape = GradientDrawable.OVAL
                bgDrawable.setColor(fillColor)
                bgDrawable.setStroke(context.dp(2), strokeColor)
            }
            BubbleShapeStyle.PILL -> {
                bgDrawable.shape = GradientDrawable.RECTANGLE
                bgDrawable.cornerRadius = context.dp(14).toFloat()
                bgDrawable.setColor(fillColor)
                bgDrawable.setStroke(context.dp(2), strokeColor)
            }
            BubbleShapeStyle.RING -> {
                bgDrawable.shape = GradientDrawable.OVAL
                bgDrawable.setColor(Color.parseColor("#CC0F172A"))
                bgDrawable.setStroke(context.dp(3), strokeColor)
            }
        }

        labelView.text = when (overlayState.bubbleLabelStyle) {
            BubbleLabelStyle.CC -> "CC"
            BubbleLabelStyle.LIVE_DOT ->
                if (captureState.status == CaptureStatus.CAPTURING) "CC•" else "CC"
        }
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
    private val onOpenCaptionSettings: () -> Unit,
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

        capturePrimaryButton = createMenuItem("Start Live Captions", onStartOrTogglePauseCapture, Color.parseColor("#93C5FD"))
        captureStopButton = createMenuItem("Stop Captions", onStopCapture, Color.parseColor("#FDE68A"))
        redetectLanguageButton = createMenuItem("Re-detect Language", onRedetectLanguage, Color.parseColor("#A7F3D0"))
        previewButton = createMenuItem("", onTogglePreview)
        captionsButton = createMenuItem("", onToggleCaptions)
        repositionButton = createMenuItem("", onToggleReposition)

        addView(capturePrimaryButton)
        addView(captureStopButton)
        addView(redetectLanguageButton)
        addView(previewButton)
        addView(captionsButton)
        addView(repositionButton)
        addView(createMenuItem("Subtitle Style", onOpenCaptionSettings))
        addView(createMenuItem("Hide Floating Button", onHideBubble))
        addView(createMenuItem("Open CapsOn", onOpenApp))
        addView(createMenuItem("Close Overlay", onStopOverlay, accentColor = Color.parseColor("#FCA5A5")))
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
            setPadding(context.dp(8), context.dp(7), context.dp(8), context.dp(7))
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
        val lang = captureState.languageState
        subtitleLabel.text = when {
            state.isRepositionMode -> "Reposition Mode (Drag subtitle box)"
            captureState.isRunning && lang.languageCode != null ->
                "${lang.displayLanguageName} • ${captureState.captionState.committedWordCount} words"
            captureState.isRunning || captureState.status == CaptureStatus.REQUESTING_CONSENT ->
                captureState.statusMessage
            state.isCaptionVisible && state.isPreviewTextVisible -> "Overlay Preview Ready"
            state.isCaptionVisible -> "Overlay Ready"
            else -> "Captions Hidden"
        }

        capturePrimaryButton.text = when (captureState.status) {
            CaptureStatus.CAPTURING, CaptureStatus.BLOCKED_OR_SILENT -> "Pause Captions"
            CaptureStatus.PAUSED -> "Resume Captions"
            CaptureStatus.REQUESTING_CONSENT -> "Waiting for Consent..."
            CaptureStatus.IDLE, CaptureStatus.ERROR ->
                if (captureState.settings.microphoneFallbackEnabled) {
                    "Start Captions (Mic)"
                } else {
                    "Start Live Captions"
                }
        }
        captureStopButton.visibility = if (captureState.isRunning) View.VISIBLE else View.GONE
        redetectLanguageButton.visibility = if (captureState.isRunning) View.VISIBLE else View.GONE
        previewButton.visibility = if (captureState.isRunning) View.GONE else View.VISIBLE

        previewButton.text = if (state.isPreviewTextVisible) "Hide Sample Preview" else "Show Sample Preview"
        captionsButton.text = if (state.isCaptionVisible) "Hide Subtitles" else "Show Subtitles"
        repositionButton.text = if (state.isRepositionMode) "Lock Position" else "Move Subtitles"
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
    private val cardViewportFrame: FrameLayout
    private val tickerScrollView: TickerScrollView
    private val subtitleCard: OutlinedSubtitleTextView
    private val cardBackground = GradientDrawable()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false
    private var allowDrag = false

    private var currentFlowMode: SubtitleFlowMode = SubtitleFlowMode.TELEPROMPTER
    private var lastVisibleLines: List<String> = emptyList()
    private var lastPageIndex: Int = -1
    private var wasLiveCaptionActive = false
    private var prevTickerText: String = ""
    private var tickerScrollAnimator: ObjectAnimator? = null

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

        cardViewportFrame = FrameLayout(context).apply {
            clipChildren = true
            clipToPadding = true
            background = cardBackground
        }
        tickerScrollView = TickerScrollView(context)
        subtitleCard = OutlinedSubtitleTextView(context)
        cardViewportFrame.addView(
            subtitleCard,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        addView(cardViewportFrame, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    fun bind(state: OverlayState, captureState: CaptureState, maxAllowedWidthPx: Int) {
        val style = state.captionStyle
        allowDrag = state.isRepositionMode
        editHeaderRow.visibility = if (state.isRepositionMode) View.VISIBLE else View.GONE

        val resolvedFlowMode = when {
            style.flowMode == SubtitleFlowMode.SMOOTH_TICKER -> SubtitleFlowMode.SMOOTH_TICKER
            !style.autoLineWrap || style.maxLines <= 1 -> SubtitleFlowMode.SMOOTH_TICKER
            else -> style.flowMode
        }
        currentFlowMode = resolvedFlowMode

        val contentWidthPx = applyCaptionStyle(
            style = style,
            flowMode = resolvedFlowMode,
            blockedSuspected = captureState.isBlockedOrDrmSuspected,
            repositionMode = state.isRepositionMode,
            maxAllowedWidthPx = maxAllowedWidthPx
        )

        val cap = captureState.captionState
        val lang = captureState.languageState
        val isLiveCaption = captureState.status == CaptureStatus.CAPTURING && cap.hasAnyCaptionText
        val styledText: CharSequence = when {
            captureState.status == CaptureStatus.BLOCKED_OR_SILENT ->
                "Audio capture blocked by active app or DRM (silence received)"
            captureState.status == CaptureStatus.PAUSED ->
                "Captions paused • Tap Resume in floating menu"
            captureState.status == CaptureStatus.REQUESTING_CONSENT ->
                "Waiting for Android screen/audio capture consent..."
            isLiveCaption ->
                buildStyledCaptionSpan(
                    committed = cap.committedTailText,
                    open = cap.partialOpenText,
                    tail = cap.partialTailText
                )
            captureState.status == CaptureStatus.CAPTURING && cap.isEngineLoadingModel ->
                "Loading ${lang.displayLanguageName} TinyASR model..."
            captureState.status == CaptureStatus.CAPTURING && lang.phase == LanguagePhase.DOWNLOADING_MODEL ->
                "${lang.statusDetail}\nCaptions start automatically when download completes."
            captureState.status == CaptureStatus.CAPTURING && lang.phase == LanguagePhase.MODEL_MISSING ->
                lang.statusDetail
            captureState.status == CaptureStatus.CAPTURING && lang.phase == LanguagePhase.MODEL_READY ->
                "Listening (${lang.displayLanguageName})..."
            captureState.status == CaptureStatus.CAPTURING ->
                lang.statusDetail
            state.isPreviewTextVisible -> state.activeSubtitleText
            state.isRepositionMode -> "Caption area unlocked — drag to desired spot"
            else -> ""
        }

        if (styledText.isEmpty()) {
            lastVisibleLines = emptyList()
            lastPageIndex = -1
            wasLiveCaptionActive = false
            prevTickerText = ""
            if (subtitleCard.text.isNotEmpty()) {
                subtitleCard.text = ""
            }
            return
        }

        when (resolvedFlowMode) {
            SubtitleFlowMode.SMOOTH_TICKER -> {
                val singleLineText = normalizeSingleLineSpan(styledText)
                val bounded = if (singleLineText.length > 240) {
                    val trimmed = CaptionWordFormatter.tailWindow(singleLineText.toString(), maxChars = 220)
                    val offset = (singleLineText.length - trimmed.length).coerceAtLeast(0)
                    singleLineText.subSequence(offset, singleLineText.length)
                } else {
                    singleLineText
                }
                val newTextStr = bounded.toString()
                if (!TextUtils.equals(subtitleCard.text, bounded)) {
                    val trimmedPrefixPx = computeTrimmedPrefixWidthPx(prevTickerText, newTextStr)
                    prevTickerText = newTextStr
                    subtitleCard.text = bounded
                    scheduleTickerAutoScroll(trimmedPrefixPx)
                }
                lastVisibleLines = emptyList()
                lastPageIndex = -1
                wasLiveCaptionActive = isLiveCaption
            }
            SubtitleFlowMode.TELEPROMPTER,
            SubtitleFlowMode.PAGE_FLIP -> {
                prevTickerText = ""
                val safeLineWidthPx = (contentWidthPx * 0.92f).roundToInt().coerceAtLeast(context.dp(72))
                val targetLines = if (!style.autoLineWrap) 1 else style.maxLines.coerceIn(1, 6)
                val layoutAlign = when (style.textAlignment) {
                    CaptionTextAlign.LEFT -> Layout.Alignment.ALIGN_NORMAL
                    CaptionTextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
                    CaptionTextAlign.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                }

                val staticLayout = StaticLayout.Builder
                    .obtain(styledText, 0, styledText.length, subtitleCard.paint, safeLineWidthPx)
                    .setAlignment(layoutAlign)
                    .setLineSpacing(0f, style.lineSpacingMultiplier)
                    .setIncludePad(false)
                    .build()

                val wrappedSlices = ArrayList<CharSequence>(staticLayout.lineCount)
                val wrappedStrings = ArrayList<String>(staticLayout.lineCount)
                for (i in 0 until staticLayout.lineCount) {
                    var start = staticLayout.getLineStart(i)
                    var end = staticLayout.getLineEnd(i)
                    while (start < end && (styledText[start] == ' ' || styledText[start] == '\n')) {
                        start++
                    }
                    while (end > start && (styledText[end - 1] == ' ' || styledText[end - 1] == '\n')) {
                        end--
                    }
                    if (end > start) {
                        val slice = styledText.subSequence(start, end)
                        wrappedSlices.add(slice)
                        wrappedStrings.add(slice.toString())
                    }
                }

                if (wrappedSlices.isEmpty()) {
                    if (!TextUtils.equals(subtitleCard.text, styledText)) {
                        subtitleCard.text = styledText
                    }
                    return
                }

                val indexedLines = wrappedSlices.indices.toList()
                val window = SubtitleLinePlanner.selectVisibleWindow(
                    allLines = indexedLines,
                    maxLines = targetLines,
                    flowMode = resolvedFlowMode
                )

                val displaySpan = SpannableStringBuilder()
                val visibleStrings = ArrayList<String>(window.visibleLines.size)
                for ((pos, lineIdx) in window.visibleLines.withIndex()) {
                    if (pos > 0) displaySpan.append('\n')
                    displaySpan.append(wrappedSlices[lineIdx])
                    visibleStrings.add(wrappedStrings[lineIdx])
                }

                val rolledUpOneLine = isLiveCaption &&
                    wasLiveCaptionActive &&
                    resolvedFlowMode == SubtitleFlowMode.TELEPROMPTER &&
                    targetLines >= 2 &&
                    lastVisibleLines.size >= 2 &&
                    visibleStrings.isNotEmpty() &&
                    visibleStrings.first() != lastVisibleLines.first() &&
                    visibleStrings.first() == lastVisibleLines.getOrNull(1)

                val flippedPage = isLiveCaption &&
                    wasLiveCaptionActive &&
                    resolvedFlowMode == SubtitleFlowMode.PAGE_FLIP &&
                    lastPageIndex >= 0 &&
                    window.pageIndex > lastPageIndex

                val textChanged = !TextUtils.equals(subtitleCard.text, displaySpan)
                if (textChanged) {
                    subtitleCard.text = displaySpan
                    if (rolledUpOneLine) {
                        animateLineRollUp()
                    } else if (flippedPage) {
                        animatePageFade()
                    }
                }

                lastVisibleLines = visibleStrings
                lastPageIndex = window.pageIndex
                wasLiveCaptionActive = isLiveCaption
            }
        }
    }

    private fun animateLineRollUp() {
        val shiftPx = subtitleCard.lineHeight.takeIf { it > 0 }?.toFloat()
            ?: context.dpFloat(20f)
        subtitleCard.animate().cancel()
        subtitleCard.alpha = 1f
        subtitleCard.translationY = shiftPx
        subtitleCard.animate()
            .translationY(0f)
            .setDuration(155L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun animatePageFade() {
        subtitleCard.animate().cancel()
        subtitleCard.translationY = 0f
        subtitleCard.alpha = 0.45f
        subtitleCard.animate()
            .alpha(1f)
            .setDuration(110L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun computeTrimmedPrefixWidthPx(previous: String, current: String): Int {
        if (previous.isEmpty() || current.length < 16 || previous.startsWith(current.take(16))) {
            return 0
        }
        val anchor = current.take(24)
        val idx = previous.indexOf(anchor)
        if (idx <= 0 || idx > 140) return 0
        return subtitleCard.paint.measureText(previous, 0, idx).roundToInt()
    }

    private fun scheduleTickerAutoScroll(trimmedPrefixPx: Int) {
        tickerScrollView.post {
            val childW = subtitleCard.width
            val viewportW = tickerScrollView.width
            val targetX = (childW - viewportW).coerceAtLeast(0)
            if (targetX <= 0) {
                tickerScrollAnimator?.cancel()
                if (tickerScrollView.scrollX != 0) {
                    tickerScrollView.scrollTo(0, 0)
                }
                return@post
            }
            val compensatedStartX = (tickerScrollView.scrollX - trimmedPrefixPx).coerceIn(0, targetX)
            if (trimmedPrefixPx > 0 && compensatedStartX != tickerScrollView.scrollX) {
                tickerScrollView.scrollTo(compensatedStartX, 0)
            }
            if (abs(targetX - compensatedStartX) <= 4) return@post
            tickerScrollAnimator?.cancel()
            tickerScrollAnimator = ObjectAnimator.ofInt(
                tickerScrollView,
                "scrollX",
                compensatedStartX,
                targetX
            ).apply {
                duration = 140L
                interpolator = DecelerateInterpolator()
                start()
            }
        }
    }

    private fun normalizeSingleLineSpan(text: CharSequence): CharSequence {
        if (text.indexOf('\n') < 0) return text
        val sb = SpannableStringBuilder(text)
        for (i in 0 until sb.length) {
            if (sb[i] == '\n') sb.replace(i, i + 1, " ")
        }
        return sb
    }

    private fun attachCardToMode(flowMode: SubtitleFlowMode) {
        val wantTicker = flowMode == SubtitleFlowMode.SMOOTH_TICKER
        val currentlyInTicker = subtitleCard.parent === tickerScrollView
        if (wantTicker && !currentlyInTicker) {
            subtitleCard.animate().cancel()
            subtitleCard.translationY = 0f
            subtitleCard.alpha = 1f
            (subtitleCard.parent as? FrameLayout)?.removeView(subtitleCard)
            tickerScrollView.removeAllViews()
            cardViewportFrame.removeAllViews()
            tickerScrollView.addView(
                subtitleCard,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
            cardViewportFrame.addView(
                tickerScrollView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
        } else if (!wantTicker && (currentlyInTicker || subtitleCard.parent !== cardViewportFrame)) {
            tickerScrollAnimator?.cancel()
            tickerScrollView.scrollTo(0, 0)
            tickerScrollView.removeAllViews()
            cardViewportFrame.removeAllViews()
            cardViewportFrame.addView(
                subtitleCard,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }
    }

    private fun applyCaptionStyle(
        style: CaptionStyleConfig,
        flowMode: SubtitleFlowMode,
        blockedSuspected: Boolean,
        repositionMode: Boolean,
        maxAllowedWidthPx: Int
    ): Int {
        attachCardToMode(flowMode)

        val baseFamily = when (style.fontFamily) {
            CaptionFontFamily.SANS_SERIF -> Typeface.SANS_SERIF
            CaptionFontFamily.SERIF -> Typeface.SERIF
            CaptionFontFamily.MONOSPACE -> Typeface.MONOSPACE
            CaptionFontFamily.CASUAL -> Typeface.create("casual", Typeface.NORMAL)
        }
        val effectiveWeight = if (style.isBold) 700 else style.fontWeight.weightValue
        subtitleCard.typeface = Typeface.create(baseFamily, effectiveWeight, style.isItalic)
        subtitleCard.setTextSize(TypedValue.COMPLEX_UNIT_SP, style.fontSizeSp)
        subtitleCard.letterSpacing = style.letterSpacingEm
        subtitleCard.setLineSpacing(0f, style.lineSpacingMultiplier)

        subtitleCard.gravity = when (style.textAlignment) {
            CaptionTextAlign.LEFT -> Gravity.START
            CaptionTextAlign.CENTER -> Gravity.CENTER_HORIZONTAL
            CaptionTextAlign.RIGHT -> Gravity.END
        }

        if (flowMode == SubtitleFlowMode.SMOOTH_TICKER) {
            subtitleCard.isSingleLine = true
            subtitleCard.maxLines = 1
            subtitleCard.ellipsize = null
            subtitleCard.setHorizontallyScrolling(true)
        } else {
            subtitleCard.isSingleLine = false
            subtitleCard.maxLines = style.maxLines.coerceIn(1, 6) + 1
            subtitleCard.ellipsize = null
            subtitleCard.setHorizontallyScrolling(false)
        }

        val resolvedTextColor = applyAlphaToColor(style.textColorArgb, style.textOpacity)
        if (style.textShadowEnabled) {
            subtitleCard.setShadowLayer(
                style.textShadowRadius,
                0f,
                2f,
                Color.argb(210, 0, 0, 0)
            )
        } else {
            subtitleCard.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        }

        subtitleCard.configureOutline(
            enabled = style.textOutlineEnabled,
            widthPx = context.dpFloat(style.textOutlineWidthDp),
            color = style.textOutlineColorArgb,
            textColor = resolvedTextColor
        )

        val resolvedBgColor = if (blockedSuspected) {
            Color.parseColor("#D97F1D1D")
        } else {
            applyAlphaToColor(style.backgroundColorArgb, style.effectiveBackgroundOpacity)
        }
        cardBackground.shape = GradientDrawable.RECTANGLE
        cardBackground.cornerRadius = context.dp(style.cornerRadiusDp).toFloat()
        cardBackground.setColor(resolvedBgColor)
        when {
            repositionMode -> cardBackground.setStroke(context.dp(2), Color.parseColor("#60A5FA"))
            blockedSuspected -> cardBackground.setStroke(context.dp(1), Color.parseColor("#FCA5A5"))
            else -> cardBackground.setStroke(0, Color.TRANSPARENT)
        }

        val padH = context.dp(style.paddingHorizontalDp)
        val padV = context.dp(style.paddingVerticalDp)
        cardViewportFrame.setPadding(padH, padV, padH, padV)
        subtitleCard.setPadding(0, 0, 0, 0)

        val targetMaxW = ((maxAllowedWidthPx * (style.maxWidthPercent / 100f)).roundToInt())
            .coerceAtLeast(context.dp(160))
        val innerMaxW = (targetMaxW - padH * 2).coerceAtLeast(context.dp(80))

        val frameLp = cardViewportFrame.layoutParams as LayoutParams
        if (style.backgroundWidthMode == CaptionBgWidthMode.FILL_MAX_WIDTH) {
            frameLp.width = targetMaxW
        } else {
            frameLp.width = LayoutParams.WRAP_CONTENT
        }
        cardViewportFrame.layoutParams = frameLp

        if (flowMode == SubtitleFlowMode.SMOOTH_TICKER) {
            subtitleCard.maxWidth = Int.MAX_VALUE
            subtitleCard.minWidth = 0
            tickerScrollView.maxViewportWidthPx = innerMaxW
            tickerScrollView.fillViewportWidthPx =
                if (style.backgroundWidthMode == CaptionBgWidthMode.FILL_MAX_WIDTH) innerMaxW else 0
        } else {
            subtitleCard.maxWidth = innerMaxW
            val cardLp = subtitleCard.layoutParams as FrameLayout.LayoutParams
            if (style.backgroundWidthMode == CaptionBgWidthMode.FILL_MAX_WIDTH) {
                cardLp.width = innerMaxW
                subtitleCard.minWidth = innerMaxW
            } else {
                cardLp.width = FrameLayout.LayoutParams.WRAP_CONTENT
                subtitleCard.minWidth = 0
            }
            subtitleCard.layoutParams = cardLp
        }
        return innerMaxW
    }

    private fun buildStyledCaptionSpan(
        committed: String,
        open: String,
        tail: String
    ): CharSequence {
        val sb = SpannableStringBuilder()
        if (committed.isNotEmpty()) {
            sb.append(committed)
        }
        val provisionalStart = sb.length
        if (open.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(open)
        }
        if (tail.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(tail)
        }
        if (sb.length > provisionalStart) {
            sb.setSpan(
                StyleSpan(Typeface.ITALIC),
                provisionalStart,
                sb.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return sb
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
