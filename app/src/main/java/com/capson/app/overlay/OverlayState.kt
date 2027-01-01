package com.capson.app.overlay

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import kotlin.math.roundToInt

enum class CaptionFontFamily {
    SANS_SERIF,
    SERIF,
    MONOSPACE,
    CASUAL
}

enum class CaptionFontWeight(val weightValue: Int, val label: String) {
    NORMAL(400, "Regular"),
    MEDIUM(500, "Medium"),
    SEMI_BOLD(600, "SemiBold"),
    BOLD(700, "Bold")
}

enum class CaptionTextAlign {
    LEFT,
    CENTER,
    RIGHT
}

enum class CaptionBgWidthMode {
    WRAP_TEXT,
    FILL_MAX_WIDTH
}

enum class CaptionPositionPreset {
    BOTTOM,
    TOP,
    CUSTOM
}

enum class SubtitleFlowMode(val label: String, val subtitle: String) {
    TELEPROMPTER(
        "Smooth Roll-Up",
        "Words stay still on screen while completed lines glide up one row"
    ),
    SMOOTH_TICKER(
        "Smooth Ticker",
        "Continuous single-line horizontal glide with zero sudden jumps"
    ),
    PAGE_FLIP(
        "Clean Paging",
        "Stationary blocks that advance cleanly when full"
    )
}

enum class BubbleShapeStyle(val label: String) {
    CIRCLE("Circle"),
    PILL("Rounded Square"),
    RING("Minimal Ring")
}

enum class BubbleColorPreset(val label: String, val fillArgb: Int, val strokeArgb: Int) {
    BLUE("Ocean Blue", 0xFF1D4ED8.toInt(), 0xFF93C5FD.toInt()),
    EMERALD("Emerald", 0xFF047857.toInt(), 0xFF6EE7B7.toInt()),
    AMBER("Amber", 0xFFB45309.toInt(), 0xFFFDE68A.toInt()),
    SLATE("Graphite", 0xFF1E293B.toInt(), 0xFF94A3B8.toInt())
}

enum class BubbleLabelStyle(val label: String) {
    CC("CC Badge"),
    LIVE_DOT("CC • Live")
}

data class CaptionStyleConfig(
    // Text customization
    val fontFamily: CaptionFontFamily = CaptionFontFamily.SANS_SERIF,
    val fontSizeSp: Float = 17f,
    val fontWeight: CaptionFontWeight = CaptionFontWeight.NORMAL,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val textColorArgb: Int = 0xFFFFFFFF.toInt(),
    val textOpacity: Float = 1.0f,
    val textAlignment: CaptionTextAlign = CaptionTextAlign.CENTER,
    val letterSpacingEm: Float = 0.0f,
    val lineSpacingMultiplier: Float = 1.2f,
    val textShadowEnabled: Boolean = true,
    val textShadowRadius: Float = 4f,
    val textOutlineEnabled: Boolean = false,
    val textOutlineWidthDp: Float = 1.5f,
    val textOutlineColorArgb: Int = 0xFF000000.toInt(),

    // Background customization
    val backgroundColorArgb: Int = 0xFF090D16.toInt(),
    val backgroundOpacity: Float = 0.78f,
    val backgroundTransparent: Boolean = false,
    val paddingHorizontalDp: Int = 14,
    val paddingVerticalDp: Int = 8,
    val cornerRadiusDp: Int = 10,
    val backgroundWidthMode: CaptionBgWidthMode = CaptionBgWidthMode.FILL_MAX_WIDTH,

    // Position & layout
    val positionPreset: CaptionPositionPreset = CaptionPositionPreset.BOTTOM,
    val horizontalAlignment: CaptionTextAlign = CaptionTextAlign.CENTER,
    val horizontalMarginDp: Int = 16,
    val verticalOffsetDp: Int = 24,
    val maxLines: Int = 2,
    val maxWidthPercent: Int = 90,
    val autoLineWrap: Boolean = true,
    val flowMode: SubtitleFlowMode = SubtitleFlowMode.TELEPROMPTER
) {
    val effectiveBackgroundOpacity: Float
        get() = if (backgroundTransparent) 0f else backgroundOpacity.coerceIn(0f, 1f)
}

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
    val captionYFraction: Float = 0.86f,
    val bubbleSizeDp: Int = 52,
    val bubbleOpacity: Float = 0.92f,
    val bubbleShape: BubbleShapeStyle = BubbleShapeStyle.CIRCLE,
    val bubbleColorPreset: BubbleColorPreset = BubbleColorPreset.BLUE,
    val bubbleLabelStyle: BubbleLabelStyle = BubbleLabelStyle.CC,
    val captionStyle: CaptionStyleConfig = CaptionStyleConfig(),
    val lastError: String? = null
) {
    val activeSubtitleText: String
        get() = "CapsOn Subtitle Preview — Cinematic Default\n" +
            "Locked mode passes touches through to video controls underneath."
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
    private const val KEY_BUBBLE_SHAPE = "bubble_shape"
    private const val KEY_BUBBLE_COLOR = "bubble_color"
    private const val KEY_BUBBLE_LABEL = "bubble_label"
    private const val KEY_PREVIEW_VISIBLE = "preview_visible"
    private const val KEY_CAPTION_STYLE_JSON = "caption_style_json"
    private const val KEY_STYLE_SCHEMA_VERSION = "caption_style_schema_version"
    private const val CURRENT_STYLE_SCHEMA_VERSION = 2

    @Volatile
    private var initialized = false

    private val _state = MutableStateFlow(OverlayState())
    val state: StateFlow<OverlayState> = _state.asStateFlow()

    fun ensureLoaded(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val styleJson = prefs.getString(KEY_CAPTION_STYLE_JSON, null)
            var loadedStyle = decodeStyle(styleJson)
            val savedSchema = prefs.getInt(KEY_STYLE_SCHEMA_VERSION, 0)
            if (savedSchema < CURRENT_STYLE_SCHEMA_VERSION) {
                loadedStyle = loadedStyle.copy(backgroundWidthMode = CaptionBgWidthMode.FILL_MAX_WIDTH)
                prefs.edit().putInt(KEY_STYLE_SCHEMA_VERSION, CURRENT_STYLE_SCHEMA_VERSION).apply()
            }
            _state.update { current ->
                current.copy(
                    bubbleXFraction = prefs.getFloat(KEY_BUBBLE_X, current.bubbleXFraction).coerceIn(0f, 1f),
                    bubbleYFraction = prefs.getFloat(KEY_BUBBLE_Y, current.bubbleYFraction).coerceIn(0f, 1f),
                    captionXFraction = prefs.getFloat(KEY_CAPTION_X, current.captionXFraction).coerceIn(0f, 1f),
                    captionYFraction = prefs.getFloat(KEY_CAPTION_Y, current.captionYFraction).coerceIn(0f, 1f),
                    bubbleSizeDp = prefs.getInt(KEY_BUBBLE_SIZE_DP, current.bubbleSizeDp).coerceIn(40, 72),
                    bubbleOpacity = prefs.getFloat(KEY_BUBBLE_OPACITY, current.bubbleOpacity).coerceIn(0.35f, 1f),
                    bubbleShape = enumByName(prefs.getString(KEY_BUBBLE_SHAPE, null), BubbleShapeStyle.CIRCLE),
                    bubbleColorPreset = enumByName(prefs.getString(KEY_BUBBLE_COLOR, null), BubbleColorPreset.BLUE),
                    bubbleLabelStyle = enumByName(prefs.getString(KEY_BUBBLE_LABEL, null), BubbleLabelStyle.CC),
                    isPreviewTextVisible = prefs.getBoolean(KEY_PREVIEW_VISIBLE, current.isPreviewTextVisible),
                    captionStyle = loadedStyle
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
        _state.update {
            it.copy(
                captionXFraction = x,
                captionYFraction = y,
                captionStyle = it.captionStyle.copy(positionPreset = CaptionPositionPreset.CUSTOM)
            )
        }
        saveStyle(context, _state.value.captionStyle)
    }

    fun updateBubbleCustomization(
        context: Context,
        sizeDp: Int? = null,
        opacity: Float? = null,
        shape: BubbleShapeStyle? = null,
        colorPreset: BubbleColorPreset? = null,
        labelStyle: BubbleLabelStyle? = null
    ) {
        ensureLoaded(context)
        val next = _state.value.let { cur ->
            cur.copy(
                bubbleSizeDp = (sizeDp ?: cur.bubbleSizeDp).coerceIn(40, 72),
                bubbleOpacity = (opacity ?: cur.bubbleOpacity).coerceIn(0.35f, 1f),
                bubbleShape = shape ?: cur.bubbleShape,
                bubbleColorPreset = colorPreset ?: cur.bubbleColorPreset,
                bubbleLabelStyle = labelStyle ?: cur.bubbleLabelStyle
            )
        }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_BUBBLE_SIZE_DP, next.bubbleSizeDp)
            .putFloat(KEY_BUBBLE_OPACITY, next.bubbleOpacity)
            .putString(KEY_BUBBLE_SHAPE, next.bubbleShape.name)
            .putString(KEY_BUBBLE_COLOR, next.bubbleColorPreset.name)
            .putString(KEY_BUBBLE_LABEL, next.bubbleLabelStyle.name)
            .apply()
        _state.value = next
    }

    fun updateCaptionStyle(context: Context, transform: (CaptionStyleConfig) -> CaptionStyleConfig) {
        ensureLoaded(context)
        val nextStyle = transform(_state.value.captionStyle)
        saveStyle(context, nextStyle)
        _state.update { it.copy(captionStyle = nextStyle) }
    }

    fun resetToCinematicDefaults(context: Context) {
        val defaultStyle = CaptionStyleConfig()
        saveStyle(context, defaultStyle)
        val defaults = OverlayState(
            isOverlayServiceRunning = _state.value.isOverlayServiceRunning,
            isBubbleVisible = _state.value.isBubbleVisible,
            isCaptionVisible = _state.value.isCaptionVisible,
            isPreviewTextVisible = _state.value.isPreviewTextVisible,
            captionStyle = defaultStyle
        )
        updateBubblePosition(context, defaults.bubbleXFraction, defaults.bubbleYFraction)
        updateBubbleCustomization(
            context = context,
            sizeDp = defaults.bubbleSizeDp,
            opacity = defaults.bubbleOpacity,
            shape = defaults.bubbleShape,
            colorPreset = defaults.bubbleColorPreset,
            labelStyle = defaults.bubbleLabelStyle
        )
        _state.update {
            it.copy(
                captionXFraction = 0.50f,
                captionYFraction = 0.86f,
                captionStyle = defaultStyle
            )
        }
    }

    fun resetPositions(context: Context) {
        val defaults = OverlayState()
        updateBubblePosition(context, defaults.bubbleXFraction, defaults.bubbleYFraction)
        _state.update {
            it.copy(
                captionXFraction = defaults.captionXFraction,
                captionYFraction = defaults.captionYFraction,
                captionStyle = it.captionStyle.copy(positionPreset = CaptionPositionPreset.BOTTOM)
            )
        }
        saveStyle(context, _state.value.captionStyle)
    }

    private fun saveStyle(context: Context, style: CaptionStyleConfig) {
        val obj = JSONObject()
            .put("fontFamily", style.fontFamily.name)
            .put("fontSizeSp", style.fontSizeSp.toDouble())
            .put("fontWeight", style.fontWeight.name)
            .put("isBold", style.isBold)
            .put("isItalic", style.isItalic)
            .put("textColorArgb", style.textColorArgb)
            .put("textOpacity", style.textOpacity.toDouble())
            .put("textAlignment", style.textAlignment.name)
            .put("letterSpacingEm", style.letterSpacingEm.toDouble())
            .put("lineSpacingMultiplier", style.lineSpacingMultiplier.toDouble())
            .put("textShadowEnabled", style.textShadowEnabled)
            .put("textShadowRadius", style.textShadowRadius.toDouble())
            .put("textOutlineEnabled", style.textOutlineEnabled)
            .put("textOutlineWidthDp", style.textOutlineWidthDp.toDouble())
            .put("textOutlineColorArgb", style.textOutlineColorArgb)
            .put("backgroundColorArgb", style.backgroundColorArgb)
            .put("backgroundOpacity", style.backgroundOpacity.toDouble())
            .put("backgroundTransparent", style.backgroundTransparent)
            .put("paddingHorizontalDp", style.paddingHorizontalDp)
            .put("paddingVerticalDp", style.paddingVerticalDp)
            .put("cornerRadiusDp", style.cornerRadiusDp)
            .put("backgroundWidthMode", style.backgroundWidthMode.name)
            .put("positionPreset", style.positionPreset.name)
            .put("horizontalAlignment", style.horizontalAlignment.name)
            .put("horizontalMarginDp", style.horizontalMarginDp)
            .put("verticalOffsetDp", style.verticalOffsetDp)
            .put("maxLines", style.maxLines)
            .put("maxWidthPercent", style.maxWidthPercent)
            .put("autoLineWrap", style.autoLineWrap)
            .put("flowMode", style.flowMode.name)

        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CAPTION_STYLE_JSON, obj.toString())
            .apply()
    }

    private fun decodeStyle(raw: String?): CaptionStyleConfig {
        if (raw.isNullOrBlank()) return CaptionStyleConfig()
        val defaults = CaptionStyleConfig()
        return runCatching {
            val obj = JSONObject(raw)
            val decodedMaxLines = obj.optInt("maxLines", defaults.maxLines).coerceIn(1, 6)
            val decodedAutoWrap = obj.optBoolean("autoLineWrap", defaults.autoLineWrap)
            val defaultFlowForLegacy = if (!decodedAutoWrap || decodedMaxLines <= 1) {
                SubtitleFlowMode.SMOOTH_TICKER
            } else {
                defaults.flowMode
            }
            CaptionStyleConfig(
                fontFamily = enumByName(obj.optString("fontFamily"), defaults.fontFamily),
                fontSizeSp = obj.optDouble("fontSizeSp", defaults.fontSizeSp.toDouble()).toFloat().coerceIn(12f, 32f),
                fontWeight = enumByName(obj.optString("fontWeight"), defaults.fontWeight),
                isBold = obj.optBoolean("isBold", defaults.isBold),
                isItalic = obj.optBoolean("isItalic", defaults.isItalic),
                textColorArgb = obj.optInt("textColorArgb", defaults.textColorArgb),
                textOpacity = obj.optDouble("textOpacity", defaults.textOpacity.toDouble()).toFloat().coerceIn(0.3f, 1f),
                textAlignment = enumByName(obj.optString("textAlignment"), defaults.textAlignment),
                letterSpacingEm = obj.optDouble("letterSpacingEm", defaults.letterSpacingEm.toDouble()).toFloat().coerceIn(-0.02f, 0.15f),
                lineSpacingMultiplier = obj.optDouble("lineSpacingMultiplier", defaults.lineSpacingMultiplier.toDouble()).toFloat().coerceIn(1.0f, 1.8f),
                textShadowEnabled = obj.optBoolean("textShadowEnabled", defaults.textShadowEnabled),
                textShadowRadius = obj.optDouble("textShadowRadius", defaults.textShadowRadius.toDouble()).toFloat().coerceIn(1f, 12f),
                textOutlineEnabled = obj.optBoolean("textOutlineEnabled", defaults.textOutlineEnabled),
                textOutlineWidthDp = obj.optDouble("textOutlineWidthDp", defaults.textOutlineWidthDp.toDouble()).toFloat().coerceIn(1f, 4f),
                textOutlineColorArgb = obj.optInt("textOutlineColorArgb", defaults.textOutlineColorArgb),
                backgroundColorArgb = obj.optInt("backgroundColorArgb", defaults.backgroundColorArgb),
                backgroundOpacity = obj.optDouble("backgroundOpacity", defaults.backgroundOpacity.toDouble()).toFloat().coerceIn(0f, 1f),
                backgroundTransparent = obj.optBoolean("backgroundTransparent", defaults.backgroundTransparent),
                paddingHorizontalDp = obj.optInt("paddingHorizontalDp", defaults.paddingHorizontalDp).coerceIn(4, 28),
                paddingVerticalDp = obj.optInt("paddingVerticalDp", defaults.paddingVerticalDp).coerceIn(2, 20),
                cornerRadiusDp = obj.optInt("cornerRadiusDp", defaults.cornerRadiusDp).coerceIn(0, 24),
                backgroundWidthMode = enumByName(obj.optString("backgroundWidthMode"), defaults.backgroundWidthMode),
                positionPreset = enumByName(obj.optString("positionPreset"), defaults.positionPreset),
                horizontalAlignment = enumByName(obj.optString("horizontalAlignment"), defaults.horizontalAlignment),
                horizontalMarginDp = obj.optInt("horizontalMarginDp", defaults.horizontalMarginDp).coerceIn(0, 48),
                verticalOffsetDp = obj.optInt("verticalOffsetDp", defaults.verticalOffsetDp).coerceIn(0, 180),
                maxLines = decodedMaxLines,
                maxWidthPercent = obj.optInt("maxWidthPercent", defaults.maxWidthPercent).coerceIn(50, 100),
                autoLineWrap = decodedAutoWrap,
                flowMode = if (obj.has("flowMode")) {
                    enumByName(obj.optString("flowMode"), defaultFlowForLegacy)
                } else {
                    defaultFlowForLegacy
                }
            )
        }.getOrDefault(defaults)
    }

    private inline fun <reified T : Enum<T>> enumByName(name: String?, fallback: T): T {
        if (name.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(name) }.getOrDefault(fallback)
    }
}
