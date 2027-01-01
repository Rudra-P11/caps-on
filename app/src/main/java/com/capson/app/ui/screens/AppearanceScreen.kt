package com.capson.app.ui.screens

import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.capson.app.audio.CaptureState
import com.capson.app.models.DeviceCompatibility
import com.capson.app.overlay.BubbleColorPreset
import com.capson.app.overlay.BubbleLabelStyle
import com.capson.app.overlay.BubbleShapeStyle
import com.capson.app.overlay.CaptionBgWidthMode
import com.capson.app.overlay.CaptionFontFamily
import com.capson.app.overlay.CaptionFontWeight
import com.capson.app.overlay.CaptionPositionPreset
import com.capson.app.overlay.CaptionStyleConfig
import com.capson.app.overlay.CaptionTextAlign
import com.capson.app.overlay.OverlayRepository
import com.capson.app.overlay.OverlayService
import com.capson.app.overlay.OverlayState
import com.capson.app.overlay.SubtitleFlowMode
import com.capson.app.overlay.SubtitleOverlayView
import com.capson.app.ui.components.CoachTourController
import com.capson.app.ui.components.TourTargetId
import com.capson.app.ui.components.coachTarget
import java.util.Locale
import kotlin.math.roundToInt

private val textSwatches = listOf(
    "White" to 0xFFFFFFFF.toInt(),
    "Warm Yellow" to 0xFFFDE047.toInt(),
    "Cyan" to 0xFF67E8F9.toInt(),
    "Mint" to 0xFF6EE7B7.toInt(),
    "Black" to 0xFF0F172A.toInt()
)

private val outlineSwatches = listOf(
    "Black" to 0xFF000000.toInt(),
    "Navy" to 0xFF0F172A.toInt(),
    "White" to 0xFFFFFFFF.toInt()
)

private val bgSwatches = listOf(
    "Cinema Dark" to 0xFF090D16.toInt(),
    "Pure Black" to 0xFF000000.toInt(),
    "Deep Slate" to 0xFF1E293B.toInt(),
    "Midnight Blue" to 0xFF0F172A.toInt(),
    "Light Frosted" to 0xFFF1F5F9.toInt()
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearanceScreen(
    tourController: CoachTourController? = null,
    onReplayStyleTour: () -> Unit = {},
    onOpenSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        OverlayRepository.ensureLoaded(context)
    }
    val overlayState by OverlayRepository.state.collectAsStateWithLifecycle()
    val style = overlayState.captionStyle
    val listState = rememberLazyListState()

    val tourStep = tourController?.currentStep
    LaunchedEffect(tourStep?.targetId) {
        if (tourStep?.route == "style" && tourStep.scrollItemIndex != null) {
            listState.animateScrollToItem(tourStep.scrollItemIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Subtitle Style",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Customize fonts, full-width box, line flow & floating CC bubble",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onReplayStyleTour) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                        contentDescription = "Tour Style Options"
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Settings"
                    )
                }
            }
        }

        // Pinned live preview so every slider/toggle change is immediately visible.
        LiveStylePreviewCard(
            overlayState = overlayState,
            modifier = Modifier.coachTarget(tourController, TourTargetId.STYLE_LIVE_PREVIEW),
            onToggleOverlayPreview = {
                if (!DeviceCompatibility.inspect(context).hasOverlayPermission) {
                    DeviceCompatibility.openOverlaySettings(context)
                } else if (overlayState.isOverlayServiceRunning) {
                    OverlayRepository.setCaptionVisible(true)
                    OverlayRepository.setPreviewTextVisible(context, true)
                } else {
                    OverlayRepository.setPreviewTextVisible(context, true)
                    OverlayService.start(context)
                }
            },
            onResetCinematic = {
                OverlayRepository.resetToCinematicDefaults(context)
            }
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Card(
                    modifier = Modifier.coachTarget(tourController, TourTargetId.STYLE_QUICK_PRESETS)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Quick Style Presets",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    OverlayRepository.updateCaptionStyle(context) {
                                        it.copy(
                                            flowMode = SubtitleFlowMode.SMOOTH_TICKER,
                                            autoLineWrap = false,
                                            maxLines = 1,
                                            paddingHorizontalDp = 16,
                                            paddingVerticalDp = 8
                                        )
                                    }
                                }
                            ) {
                                Text("1-Line Smooth Ticker")
                            }
                            OutlinedButton(
                                onClick = {
                                    OverlayRepository.updateCaptionStyle(context) {
                                        it.copy(
                                            flowMode = SubtitleFlowMode.TELEPROMPTER,
                                            autoLineWrap = true,
                                            maxLines = 2
                                        )
                                    }
                                }
                            ) {
                                Text("2-Line Roll-Up")
                            }
                            OutlinedButton(
                                onClick = { OverlayRepository.resetToCinematicDefaults(context) }
                            ) {
                                Text("Cinematic Default")
                            }
                            OutlinedButton(
                                onClick = {
                                    OverlayRepository.updateCaptionStyle(context) {
                                        it.copy(
                                            backgroundTransparent = true,
                                            textOutlineEnabled = true,
                                            textOutlineWidthDp = 2.2f,
                                            textShadowEnabled = true,
                                            textColorArgb = 0xFFFFFFFF.toInt()
                                        )
                                    }
                                }
                            ) {
                                Text("Transparent + Outline")
                            }
                            OutlinedButton(
                                onClick = {
                                    OverlayRepository.updateCaptionStyle(context) {
                                        it.copy(
                                            backgroundTransparent = false,
                                            backgroundColorArgb = 0xFF000000.toInt(),
                                            backgroundOpacity = 0.88f,
                                            textColorArgb = 0xFFFDE047.toInt(),
                                            fontWeight = CaptionFontWeight.SEMI_BOLD,
                                            textOutlineEnabled = false
                                        )
                                    }
                                }
                            ) {
                                Text("High-Contrast Yellow")
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.coachTarget(tourController, TourTargetId.STYLE_TEXT_APPEARANCE)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Text Appearance",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        Text("Font Family", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CaptionFontFamily.entries.forEach { family ->
                                FilterChip(
                                    selected = style.fontFamily == family,
                                    onClick = {
                                        OverlayRepository.updateCaptionStyle(context) {
                                            it.copy(fontFamily = family)
                                        }
                                    },
                                    label = {
                                        Text(
                                            when (family) {
                                                CaptionFontFamily.SANS_SERIF -> "Sans"
                                                CaptionFontFamily.SERIF -> "Serif"
                                                CaptionFontFamily.MONOSPACE -> "Mono"
                                                CaptionFontFamily.CASUAL -> "Casual"
                                            }
                                        )
                                    }
                                )
                            }
                        }

                        LabeledSlider(
                            label = "Font Size: ${style.fontSizeSp.roundToInt()} sp",
                            value = style.fontSizeSp,
                            range = 12f..32f,
                            onValueChange = { v ->
                                OverlayRepository.updateCaptionStyle(context) { it.copy(fontSizeSp = v) }
                            }
                        )

                        Text("Font Weight & Style", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CaptionFontWeight.entries.forEach { weight ->
                                FilterChip(
                                    selected = !style.isBold && style.fontWeight == weight,
                                    onClick = {
                                        OverlayRepository.updateCaptionStyle(context) {
                                            it.copy(fontWeight = weight, isBold = false)
                                        }
                                    },
                                    label = { Text(weight.label) }
                                )
                            }
                            FilterChip(
                                selected = style.isBold,
                                onClick = {
                                    OverlayRepository.updateCaptionStyle(context) {
                                        it.copy(isBold = !it.isBold)
                                    }
                                },
                                label = { Text("Bold") }
                            )
                            FilterChip(
                                selected = style.isItalic,
                                onClick = {
                                    OverlayRepository.updateCaptionStyle(context) {
                                        it.copy(isItalic = !it.isItalic)
                                    }
                                },
                                label = { Text("Italic") }
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        ColorSwatchRow(
                            title = "Text Color",
                            swatches = textSwatches,
                            selectedArgb = style.textColorArgb,
                            onSelect = { argb ->
                                OverlayRepository.updateCaptionStyle(context) {
                                    it.copy(textColorArgb = argb)
                                }
                            }
                        )

                        LabeledSlider(
                            label = "Text Opacity: ${(style.textOpacity * 100).roundToInt()}%",
                            value = style.textOpacity,
                            range = 0.3f..1.0f,
                            onValueChange = { v ->
                                OverlayRepository.updateCaptionStyle(context) { it.copy(textOpacity = v) }
                            }
                        )

                        Text("Text Alignment", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CaptionTextAlign.entries.forEach { align ->
                                FilterChip(
                                    selected = style.textAlignment == align,
                                    onClick = {
                                        OverlayRepository.updateCaptionStyle(context) {
                                            it.copy(textAlignment = align)
                                        }
                                    },
                                    label = { Text(align.name.lowercase().replaceFirstChar { it.uppercase() }) }
                                )
                            }
                        }

                        LabeledSlider(
                            label = String.format(Locale.US, "Letter Spacing: %.2f em", style.letterSpacingEm),
                            value = style.letterSpacingEm,
                            range = -0.02f..0.15f,
                            onValueChange = { v ->
                                OverlayRepository.updateCaptionStyle(context) { it.copy(letterSpacingEm = v) }
                            }
                        )

                        LabeledSlider(
                            label = String.format(Locale.US, "Line Spacing: %.2fx", style.lineSpacingMultiplier),
                            value = style.lineSpacingMultiplier,
                            range = 1.0f..1.8f,
                            onValueChange = { v ->
                                OverlayRepository.updateCaptionStyle(context) {
                                    it.copy(lineSpacingMultiplier = v)
                                }
                            }
                        )

                        StyleToggleRow(
                            title = "Text Shadow",
                            checked = style.textShadowEnabled,
                            onCheckedChange = { checked ->
                                OverlayRepository.updateCaptionStyle(context) {
                                    it.copy(textShadowEnabled = checked)
                                }
                            }
                        )
                        if (style.textShadowEnabled) {
                            LabeledSlider(
                                label = "Shadow Radius: ${style.textShadowRadius.roundToInt()} px",
                                value = style.textShadowRadius,
                                range = 1f..12f,
                                onValueChange = { v ->
                                    OverlayRepository.updateCaptionStyle(context) {
                                        it.copy(textShadowRadius = v)
                                    }
                                }
                            )
                        }

                        StyleToggleRow(
                            title = "Text Outline / Stroke",
                            checked = style.textOutlineEnabled,
                            onCheckedChange = { checked ->
                                OverlayRepository.updateCaptionStyle(context) {
                                    it.copy(textOutlineEnabled = checked)
                                }
                            }
                        )
                        if (style.textOutlineEnabled) {
                            LabeledSlider(
                                label = String.format(Locale.US, "Outline Width: %.1f dp", style.textOutlineWidthDp),
                                value = style.textOutlineWidthDp,
                                range = 1f..4f,
                                onValueChange = { v ->
                                    OverlayRepository.updateCaptionStyle(context) {
                                        it.copy(textOutlineWidthDp = v)
                                    }
                                }
                            )
                            ColorSwatchRow(
                                title = "Outline Color",
                                swatches = outlineSwatches,
                                selectedArgb = style.textOutlineColorArgb,
                                onSelect = { argb ->
                                    OverlayRepository.updateCaptionStyle(context) {
                                        it.copy(textOutlineColorArgb = argb)
                                    }
                                }
                            )
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.coachTarget(tourController, TourTargetId.STYLE_BACKGROUND_BOX)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Background Box",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        StyleToggleRow(
                            title = "Transparent Background",
                            checked = style.backgroundTransparent,
                            onCheckedChange = { checked ->
                                OverlayRepository.updateCaptionStyle(context) {
                                    it.copy(backgroundTransparent = checked)
                                }
                            }
                        )

                        if (!style.backgroundTransparent) {
                            ColorSwatchRow(
                                title = "Background Color",
                                swatches = bgSwatches,
                                selectedArgb = style.backgroundColorArgb,
                                onSelect = { argb ->
                                    OverlayRepository.updateCaptionStyle(context) {
                                        it.copy(backgroundColorArgb = argb)
                                    }
                                }
                            )
                            LabeledSlider(
                                label = "Background Opacity: ${(style.backgroundOpacity * 100).roundToInt()}%",
                                value = style.backgroundOpacity,
                                range = 0f..1f,
                                onValueChange = { v ->
                                    OverlayRepository.updateCaptionStyle(context) {
                                        it.copy(backgroundOpacity = v)
                                    }
                                }
                            )
                        }

                        LabeledSlider(
                            label = "Horizontal Padding: ${style.paddingHorizontalDp} dp",
                            value = style.paddingHorizontalDp.toFloat(),
                            range = 4f..28f,
                            onValueChange = { v ->
                                OverlayRepository.updateCaptionStyle(context) {
                                    it.copy(paddingHorizontalDp = v.roundToInt())
                                }
                            }
                        )
                        LabeledSlider(
                            label = "Vertical Padding: ${style.paddingVerticalDp} dp",
                            value = style.paddingVerticalDp.toFloat(),
                            range = 2f..20f,
                            onValueChange = { v ->
                                OverlayRepository.updateCaptionStyle(context) {
                                    it.copy(paddingVerticalDp = v.roundToInt())
                                }
                            }
                        )
                        LabeledSlider(
                            label = "Corner Radius: ${style.cornerRadiusDp} dp",
                            value = style.cornerRadiusDp.toFloat(),
                            range = 0f..24f,
                            onValueChange = { v ->
                                OverlayRepository.updateCaptionStyle(context) {
                                    it.copy(cornerRadiusDp = v.roundToInt())
                                }
                            }
                        )

                        Text("Background Width", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CaptionBgWidthMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = style.backgroundWidthMode == mode,
                                    onClick = {
                                        OverlayRepository.updateCaptionStyle(context) {
                                            it.copy(backgroundWidthMode = mode)
                                        }
                                    },
                                    label = {
                                        Text(
                                            if (mode == CaptionBgWidthMode.WRAP_TEXT) "Wrap Text" else "Full Width"
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.coachTarget(tourController, TourTargetId.STYLE_POSITION_FLOW)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Position & Layout",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        Text("Vertical Position", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CaptionPositionPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = style.positionPreset == preset,
                                    onClick = {
                                        OverlayRepository.updateCaptionStyle(context) {
                                            it.copy(positionPreset = preset)
                                        }
                                    },
                                    label = { Text(preset.name.lowercase().replaceFirstChar { it.uppercase() }) }
                                )
                            }
                        }

                        if (style.positionPreset != CaptionPositionPreset.CUSTOM) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("Horizontal Placement", style = MaterialTheme.typography.labelMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CaptionTextAlign.entries.forEach { align ->
                                    FilterChip(
                                        selected = style.horizontalAlignment == align,
                                        onClick = {
                                            OverlayRepository.updateCaptionStyle(context) {
                                                it.copy(horizontalAlignment = align)
                                            }
                                        },
                                        label = { Text(align.name.lowercase().replaceFirstChar { it.uppercase() }) }
                                    )
                                }
                            }
                            LabeledSlider(
                                label = "Vertical Offset: ${style.verticalOffsetDp} dp",
                                value = style.verticalOffsetDp.toFloat(),
                                range = 0f..180f,
                                onValueChange = { v ->
                                    OverlayRepository.updateCaptionStyle(context) {
                                        it.copy(verticalOffsetDp = v.roundToInt())
                                    }
                                }
                            )
                        }

                        LabeledSlider(
                            label = "Horizontal Margins: ${style.horizontalMarginDp} dp",
                            value = style.horizontalMarginDp.toFloat(),
                            range = 0f..48f,
                            onValueChange = { v ->
                                OverlayRepository.updateCaptionStyle(context) {
                                    it.copy(horizontalMarginDp = v.roundToInt())
                                }
                            }
                        )
                        LabeledSlider(
                            label = "Max Caption Width: ${style.maxWidthPercent}%",
                            value = style.maxWidthPercent.toFloat(),
                            range = 50f..100f,
                            onValueChange = { v ->
                                OverlayRepository.updateCaptionStyle(context) {
                                    it.copy(maxWidthPercent = v.roundToInt())
                                }
                            }
                        )

                        Text("Subtitle Flow Mode", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SubtitleFlowMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = style.flowMode == mode,
                                    onClick = {
                                        OverlayRepository.updateCaptionStyle(context) { cur ->
                                            when (mode) {
                                                SubtitleFlowMode.SMOOTH_TICKER -> cur.copy(
                                                    flowMode = mode,
                                                    autoLineWrap = false,
                                                    maxLines = 1
                                                )
                                                SubtitleFlowMode.TELEPROMPTER,
                                                SubtitleFlowMode.PAGE_FLIP -> cur.copy(
                                                    flowMode = mode,
                                                    autoLineWrap = true,
                                                    maxLines = if (cur.maxLines <= 1) 2 else cur.maxLines
                                                )
                                            }
                                        }
                                    },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                        Text(
                            text = style.flowMode.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(6.dp))
                        Text("Display Lines", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = style.flowMode == SubtitleFlowMode.SMOOTH_TICKER || !style.autoLineWrap || style.maxLines == 1,
                                onClick = {
                                    OverlayRepository.updateCaptionStyle(context) {
                                        it.copy(
                                            flowMode = SubtitleFlowMode.SMOOTH_TICKER,
                                            autoLineWrap = false,
                                            maxLines = 1
                                        )
                                    }
                                },
                                label = { Text("1 Line Ticker") }
                            )
                            listOf(2, 3, 4).forEach { count ->
                                FilterChip(
                                    selected = style.flowMode != SubtitleFlowMode.SMOOTH_TICKER && style.autoLineWrap && style.maxLines == count,
                                    onClick = {
                                        OverlayRepository.updateCaptionStyle(context) { cur ->
                                            val nextFlow = if (cur.flowMode == SubtitleFlowMode.SMOOTH_TICKER) {
                                                SubtitleFlowMode.TELEPROMPTER
                                            } else {
                                                cur.flowMode
                                            }
                                            cur.copy(
                                                flowMode = nextFlow,
                                                autoLineWrap = true,
                                                maxLines = count
                                            )
                                        }
                                    },
                                    label = { Text("$count Lines") }
                                )
                            }
                        }

                        StyleToggleRow(
                            title = "Multi-line Automatic Wrapping",
                            checked = style.autoLineWrap && style.maxLines > 1 && style.flowMode != SubtitleFlowMode.SMOOTH_TICKER,
                            onCheckedChange = { checked ->
                                OverlayRepository.updateCaptionStyle(context) { cur ->
                                    if (checked) {
                                        cur.copy(
                                            flowMode = if (cur.flowMode == SubtitleFlowMode.SMOOTH_TICKER) {
                                                SubtitleFlowMode.TELEPROMPTER
                                            } else {
                                                cur.flowMode
                                            },
                                            autoLineWrap = true,
                                            maxLines = if (cur.maxLines <= 1) 2 else cur.maxLines
                                        )
                                    } else {
                                        cur.copy(
                                            flowMode = SubtitleFlowMode.SMOOTH_TICKER,
                                            autoLineWrap = false,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        )

                        if (style.autoLineWrap && style.maxLines > 1) {
                            LabeledSlider(
                                label = "Max Displayed Lines: ${style.maxLines}",
                                value = style.maxLines.toFloat(),
                                range = 2f..6f,
                                steps = 3,
                                onValueChange = { v ->
                                    OverlayRepository.updateCaptionStyle(context) {
                                        it.copy(maxLines = v.roundToInt().coerceIn(2, 6))
                                    }
                                }
                            )
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.coachTarget(tourController, TourTargetId.STYLE_BUBBLE_CONTROLS)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Floating Control Button",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        LabeledSlider(
                            label = "Button Size: ${overlayState.bubbleSizeDp} dp",
                            value = overlayState.bubbleSizeDp.toFloat(),
                            range = 40f..72f,
                            onValueChange = { v ->
                                OverlayRepository.updateBubbleCustomization(
                                    context = context,
                                    sizeDp = v.roundToInt()
                                )
                            }
                        )
                        LabeledSlider(
                            label = "Button Opacity: ${(overlayState.bubbleOpacity * 100).roundToInt()}%",
                            value = overlayState.bubbleOpacity,
                            range = 0.35f..1f,
                            onValueChange = { v ->
                                OverlayRepository.updateBubbleCustomization(
                                    context = context,
                                    opacity = v
                                )
                            }
                        )

                        Text("Shape", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BubbleShapeStyle.entries.forEach { shape ->
                                FilterChip(
                                    selected = overlayState.bubbleShape == shape,
                                    onClick = {
                                        OverlayRepository.updateBubbleCustomization(context, shape = shape)
                                    },
                                    label = { Text(shape.label) }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Color Accent", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BubbleColorPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = overlayState.bubbleColorPreset == preset,
                                    onClick = {
                                        OverlayRepository.updateBubbleCustomization(
                                            context,
                                            colorPreset = preset
                                        )
                                    },
                                    label = { Text(preset.label) }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Button Label", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BubbleLabelStyle.entries.forEach { labelStyle ->
                                FilterChip(
                                    selected = overlayState.bubbleLabelStyle == labelStyle,
                                    onClick = {
                                        OverlayRepository.updateBubbleCustomization(
                                            context,
                                            labelStyle = labelStyle
                                        )
                                    },
                                    label = { Text(labelStyle.label) }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Quick Position Presets", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { OverlayRepository.updateBubblePosition(context, 0.02f, 0.45f) }
                            ) { Text("Left Edge") }
                            OutlinedButton(
                                onClick = { OverlayRepository.updateBubblePosition(context, 0.98f, 0.45f) }
                            ) { Text("Right Edge") }
                            OutlinedButton(
                                onClick = {
                                    OverlayRepository.setBubbleVisible(!overlayState.isBubbleVisible)
                                }
                            ) {
                                Text(if (overlayState.isBubbleVisible) "Hide Button" else "Show Button")
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun LiveStylePreviewCard(
    overlayState: OverlayState,
    modifier: Modifier = Modifier,
    onToggleOverlayPreview: () -> Unit,
    onResetCinematic: () -> Unit
) {
    val style = overlayState.captionStyle
    val previewState = overlayState.copy(isRepositionMode = false, isPreviewTextVisible = true)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(144.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF1E293B), Color(0xFF0F172A), Color(0xFF1E3A8A))
                        )
                    )
                    .padding(10.dp)
            ) {
                Text(
                    text = "LIVE PREVIEW",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.45f),
                    modifier = Modifier.align(Alignment.TopStart)
                )

                // Miniature floating bubble preview
                val bubbleShape = when (overlayState.bubbleShape) {
                    BubbleShapeStyle.CIRCLE, BubbleShapeStyle.RING -> CircleShape
                    BubbleShapeStyle.PILL -> RoundedCornerShape(12.dp)
                }
                val bubbleFill = if (overlayState.bubbleShape == BubbleShapeStyle.RING) {
                    Color(0xCC0F172A)
                } else {
                    Color(overlayState.bubbleColorPreset.fillArgb)
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size((overlayState.bubbleSizeDp * 0.72f).dp)
                        .alpha(overlayState.bubbleOpacity)
                        .clip(bubbleShape)
                        .background(bubbleFill)
                        .border(2.dp, Color(overlayState.bubbleColorPreset.strokeArgb), bubbleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (overlayState.bubbleLabelStyle == BubbleLabelStyle.LIVE_DOT) "CC•" else "CC",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                val vertAlign = when (style.positionPreset) {
                    CaptionPositionPreset.TOP -> Alignment.TopCenter
                    CaptionPositionPreset.BOTTOM, CaptionPositionPreset.CUSTOM -> Alignment.BottomCenter
                }

                AndroidView(
                    modifier = Modifier
                        .align(vertAlign)
                        .fillMaxWidth(),
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            val sub = SubtitleOverlayView(
                                context = ctx,
                                onDragBy = { _, _ -> },
                                onDragFinished = {},
                                onLockClicked = {}
                            )
                            val lp = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply {
                                gravity = Gravity.CENTER_HORIZONTAL
                            }
                            addView(sub, lp)
                        }
                    },
                    update = { container ->
                        val sub = container.getChildAt(0) as? SubtitleOverlayView ?: return@AndroidView
                        val lp = sub.layoutParams as FrameLayout.LayoutParams
                        lp.gravity = when (style.horizontalAlignment) {
                            CaptionTextAlign.LEFT -> Gravity.START
                            CaptionTextAlign.CENTER -> Gravity.CENTER_HORIZONTAL
                            CaptionTextAlign.RIGHT -> Gravity.END
                        }
                        sub.layoutParams = lp
                        val maxW = container.width.takeIf { it > 100 } ?: 720
                        sub.bind(previewState, CaptureState(), maxW)
                    }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onToggleOverlayPreview) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (overlayState.isOverlayServiceRunning) "Preview on Screen" else "Test in Overlay")
                }
                OutlinedButton(onClick = onResetCinematic) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Reset")
                }
            }
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.padding(top = 6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps
        )
    }
}

@Composable
private fun StyleToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorSwatchRow(
    title: String,
    swatches: List<Pair<String, Int>>,
    selectedArgb: Int,
    onSelect: (Int) -> Unit
) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium)
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            swatches.forEach { (name, argb) ->
                val isSelected = selectedArgb == argb
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            shape = RoundedCornerShape(16.dp)
                        )
                        .clickable { onSelect(argb) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(1.dp, Color.Gray.copy(alpha = 0.5f), CircleShape)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(name, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
