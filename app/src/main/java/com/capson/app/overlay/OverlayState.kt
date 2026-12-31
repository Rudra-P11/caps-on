package com.capson.app.overlay

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

data class OverlayState(
    val isOverlayServiceRunning: Boolean = false,
    val isBubbleVisible: Boolean = true,
    val isCaptionVisible: Boolean = true,
    val isRepositionMode: Boolean = false,
    val isQuickMenuOpen: Boolean = false,
    val isPreviewTextVisible: Boolean = true,
    val bubbleXFraction: Float = 0.90f,
    val bubbleYFraction: Float = 0.45f,
    val captionXFraction: Float = 0.50f,
    val captionYFraction: Float = 0.84f,
    val bubbleSizeDp: Int = 52,
    val bubbleOpacity: Float = 0.92f,
    val lastError: String? = null
) {
    val activeSubtitleText: String
        get() = "CapsOn Subtitle Overlay Preview\n" +
            "Locked mode lets touches pass through to video controls underneath. " +
            "Live speech captions connect in Milestones 3–5."
}

object OverlayCoordinates {
    fun clampFraction(value: Float): Float = value.coerceIn(0f, 1f)

    fun fractionToTopLeftPx(
        fraction: Float,
        containerSpanPx: Int,
        viewSpanPx: Int,
        minMarginPx: Int
    ): Int {
        val usable = (containerSpanPx - viewSpanPx - (minMarginPx * 2)).coerceAtLeast(0)
        return minMarginPx + (clampFraction(fraction) * usable).roundToInt()
    }

    fun topLeftPxToFraction(
        topLeftPx: Int,
        containerSpanPx: Int,
        viewSpanPx: Int,
        minMarginPx: Int
    ): Float {
        val usable = (containerSpanPx - viewSpanPx - (minMarginPx * 2)).coerceAtLeast(1)
        return clampFraction((topLeftPx - minMarginPx).toFloat() / usable.toFloat())
    }
}

object OverlayRepository {
    private const val PREFS_NAME = "capson_overlay_prefs"
    private const val KEY_BUBBLE_X = "bubble_x_fraction"
    private const val KEY_BUBBLE_Y = "bubble_y_fraction"
    private const val KEY_CAPTION_X = "caption_x_fraction"
    private const val KEY_CAPTION_Y = "caption_y_fraction"
    private const val KEY_BUBBLE_SIZE_DP = "bubble_size_dp"
    private const val KEY_BUBBLE_OPACITY = "bubble_opacity"
    private const val KEY_PREVIEW_VISIBLE = "preview_visible"

    @Volatile
    private var initialized = false

    private val _state = MutableStateFlow(OverlayState())
    val state: StateFlow<OverlayState> = _state.asStateFlow()

    fun ensureLoaded(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _state.update { current ->
                current.copy(
                    bubbleXFraction = prefs.getFloat(KEY_BUBBLE_X, current.bubbleXFraction).coerceIn(0f, 1f),
                    bubbleYFraction = prefs.getFloat(KEY_BUBBLE_Y, current.bubbleYFraction).coerceIn(0f, 1f),
                    captionXFraction = prefs.getFloat(KEY_CAPTION_X, current.captionXFraction).coerceIn(0f, 1f),
                    captionYFraction = prefs.getFloat(KEY_CAPTION_Y, current.captionYFraction).coerceIn(0f, 1f),
                    bubbleSizeDp = prefs.getInt(KEY_BUBBLE_SIZE_DP, current.bubbleSizeDp).coerceIn(40, 72),
                    bubbleOpacity = prefs.getFloat(KEY_BUBBLE_OPACITY, current.bubbleOpacity).coerceIn(0.35f, 1f),
                    isPreviewTextVisible = prefs.getBoolean(KEY_PREVIEW_VISIBLE, current.isPreviewTextVisible)
                )
            }
            initialized = true
        }
    }

    fun setServiceRunning(running: Boolean, error: String? = null) {
        _state.update {
            it.copy(
                isOverlayServiceRunning = running,
                isQuickMenuOpen = if (running) it.isQuickMenuOpen else false,
                isRepositionMode = if (running) it.isRepositionMode else false,
                lastError = error
            )
        }
    }

    fun setBubbleVisible(visible: Boolean) {
        _state.update {
            it.copy(
                isBubbleVisible = visible,
                isQuickMenuOpen = if (visible) it.isQuickMenuOpen else false
            )
        }
    }

    fun toggleQuickMenu() {
        _state.update { it.copy(isQuickMenuOpen = !it.isQuickMenuOpen) }
    }

    fun closeQuickMenu() {
        _state.update { it.copy(isQuickMenuOpen = false) }
    }

    fun setCaptionVisible(visible: Boolean) {
        _state.update {
            it.copy(
                isCaptionVisible = visible,
                isRepositionMode = if (visible) it.isRepositionMode else false
            )
        }
    }

    fun toggleCaptionVisible() {
        _state.update {
            val next = !it.isCaptionVisible
            it.copy(
                isCaptionVisible = next,
                isRepositionMode = if (next) it.isRepositionMode else false
            )
        }
    }

    fun setRepositionMode(enabled: Boolean) {
        _state.update {
            it.copy(
                isRepositionMode = enabled,
                isCaptionVisible = if (enabled) true else it.isCaptionVisible,
                isQuickMenuOpen = false
            )
        }
    }

    fun toggleRepositionMode() {
        _state.update {
            val next = !it.isRepositionMode
            it.copy(
                isRepositionMode = next,
                isCaptionVisible = if (next) true else it.isCaptionVisible,
                isQuickMenuOpen = false
            )
        }
    }

    fun setPreviewTextVisible(context: Context, visible: Boolean) {
        ensureLoaded(context)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PREVIEW_VISIBLE, visible)
            .apply()
        _state.update {
            it.copy(
                isPreviewTextVisible = visible,
                isCaptionVisible = if (visible) true else it.isCaptionVisible
            )
        }
    }

    fun updateBubblePosition(context: Context, xFraction: Float, yFraction: Float) {
        val x = OverlayCoordinates.clampFraction(xFraction)
        val y = OverlayCoordinates.clampFraction(yFraction)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_BUBBLE_X, x)
            .putFloat(KEY_BUBBLE_Y, y)
            .apply()
        _state.update { it.copy(bubbleXFraction = x, bubbleYFraction = y) }
    }

    fun updateCaptionPosition(context: Context, xFraction: Float, yFraction: Float) {
        val x = OverlayCoordinates.clampFraction(xFraction)
        val y = OverlayCoordinates.clampFraction(yFraction)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_CAPTION_X, x)
            .putFloat(KEY_CAPTION_Y, y)
            .apply()
        _state.update { it.copy(captionXFraction = x, captionYFraction = y) }
    }

    fun resetPositions(context: Context) {
        val defaults = OverlayState()
        updateBubblePosition(context, defaults.bubbleXFraction, defaults.bubbleYFraction)
        updateCaptionPosition(context, defaults.captionXFraction, defaults.captionYFraction)
    }
}
