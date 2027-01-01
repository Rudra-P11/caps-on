package com.capson.app.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

enum class TourTargetId {
    HOME_LIVE_CAST_BTN,
    HOME_LANGUAGE_CHIP,
    HOME_SOURCE_CHIP,
    HOME_SENSITIVITY_CHIP,
    HOME_OVERLAY_CARD,
    NAV_STYLE_TAB,
    STYLE_LIVE_PREVIEW,
    STYLE_QUICK_PRESETS,
    STYLE_TEXT_APPEARANCE,
    STYLE_BACKGROUND_BOX,
    STYLE_POSITION_FLOW,
    STYLE_BUBBLE_CONTROLS,
    NAV_MOVIES_TAB,
    MOVIES_PICK_BUTTON
}

data class CoachTourStep(
    val targetId: TourTargetId,
    val route: String,
    val scrollItemIndex: Int? = null,
    val title: String,
    val description: String,
    val nextLabel: String = "Next"
)

object CapsonGuidedTourCatalog {
    val fullTourSteps: List<CoachTourStep> = listOf(
        CoachTourStep(
            targetId = TourTargetId.HOME_LIVE_CAST_BTN,
            route = "home",
            scrollItemIndex = 1,
            title = "Start / Stop Live Cast",
            description = "Tap here to start live captions over YouTube, movies, reels, streams, or games. You can also turn Live Cast on or off anytime from the floating CC button.",
            nextLabel = "Next"
        ),
        CoachTourStep(
            targetId = TourTargetId.HOME_LANGUAGE_CHIP,
            route = "home",
            scrollItemIndex = 1,
            title = "Language & Auto-Detection",
            description = "Leave Auto-detect on so TinyLID identifies spoken speech automatically, or tap here to pick a specific language pack manually.",
            nextLabel = "Next"
        ),
        CoachTourStep(
            targetId = TourTargetId.HOME_SOURCE_CHIP,
            route = "home",
            scrollItemIndex = 1,
            title = "App Audio vs Speaker Mic",
            description = "App Audio captures clear internal playback. If an app or phone blocks casting (DRM), tap here to switch immediately to Speaker Mic mode.",
            nextLabel = "Next"
        ),
        CoachTourStep(
            targetId = TourTargetId.HOME_SENSITIVITY_CHIP,
            route = "home",
            scrollItemIndex = 1,
            title = "Voice Sensitivity Boost",
            description = "Cycle between Standard, Sensitive, and Whisper Boost whenever dialogue, soft voices, or background lines sound faint.",
            nextLabel = "Next"
        ),
        CoachTourStep(
            targetId = TourTargetId.HOME_OVERLAY_CARD,
            route = "home",
            scrollItemIndex = 3,
            title = "Floating CC Button & Overlay",
            description = "Turn on the draggable CC button here. Tap it inside any video app for 3 crisp switches: Live Cast On/Off, Captions On/Off, and Settings.",
            nextLabel = "Next"
        ),
        CoachTourStep(
            targetId = TourTargetId.NAV_STYLE_TAB,
            route = "home",
            scrollItemIndex = null,
            title = "Next: Subtitle Style Controls",
            description = "Let's open the Style tab so pointer arrows can show you every subtitle text, full-width background box, and line-flow setting.",
            nextLabel = "Go to Style"
        ),
        CoachTourStep(
            targetId = TourTargetId.STYLE_LIVE_PREVIEW,
            route = "style",
            scrollItemIndex = null,
            title = "Live Subtitle Preview",
            description = "Every change updates here live. Tap Preview Floating Overlay to test your subtitle bar directly over your screen.",
            nextLabel = "Next"
        ),
        CoachTourStep(
            targetId = TourTargetId.STYLE_QUICK_PRESETS,
            route = "style",
            scrollItemIndex = 0,
            title = "1-Tap Style Presets",
            description = "Switch fast between 1-Line Smooth Ticker, 2-Line Roll-Up, Cinematic Default (full-width bar), Transparent + Outline, or High-Contrast Yellow.",
            nextLabel = "Next"
        ),
        CoachTourStep(
            targetId = TourTargetId.STYLE_TEXT_APPEARANCE,
            route = "style",
            scrollItemIndex = 1,
            title = "Fonts, Colors & Outlines",
            description = "Customize font family, size, weight, text color, opacity, letter/line spacing, shadow, and text outline so subtitles pop cleanly on dark or bright scenes.",
            nextLabel = "Next"
        ),
        CoachTourStep(
            targetId = TourTargetId.STYLE_BACKGROUND_BOX,
            route = "style",
            scrollItemIndex = 2,
            title = "Cinema Box & Full-Width Mode",
            description = "Full Width bar is enabled by default for traditional movie subtitles. Adjust background color, opacity, padding, and corner radius—or make it transparent.",
            nextLabel = "Next"
        ),
        CoachTourStep(
            targetId = TourTargetId.STYLE_POSITION_FLOW,
            route = "style",
            scrollItemIndex = 3,
            title = "Position, Flow Mode & Line Count",
            description = "Move captions to Bottom or Top, adjust margins, and pick Smooth 1-Line Ticker (steady horizontal flow), Roll-Up Teleprompter, or Page Flip.",
            nextLabel = "Next"
        ),
        CoachTourStep(
            targetId = TourTargetId.STYLE_BUBBLE_CONTROLS,
            route = "style",
            scrollItemIndex = 4,
            title = "Floating Button Customization",
            description = "Resize, re-color, or change the transparency and edge position of the floating CC control button.",
            nextLabel = "Next"
        ),
        CoachTourStep(
            targetId = TourTargetId.NAV_MOVIES_TAB,
            route = "style",
            scrollItemIndex = null,
            title = "Next: Offline Movie Captions",
            description = "Let's check the Movies tab where you can pre-generate full subtitles for saved videos or audio files.",
            nextLabel = "Go to Movies"
        ),
        CoachTourStep(
            targetId = TourTargetId.MOVIES_PICK_BUTTON,
            route = "media",
            scrollItemIndex = 1,
            title = "Pre-Caption Any Video or Audio File",
            description = "Pick any movie, lecture, or podcast stored on your phone. Watch with synced subtitles, edit any dialogue line, or export timed .srt files—100% offline.",
            nextLabel = "Finish Tour"
        )
    )

    fun indexForRoute(route: String): Int {
        val idx = fullTourSteps.indexOfFirst { it.route == route }
        return if (idx >= 0) idx else 0
    }
}

@Stable
class CoachTourController(
    val steps: List<CoachTourStep> = CapsonGuidedTourCatalog.fullTourSteps
) {
    var isActive by mutableStateOf(false)
        private set

    var activeIndex by mutableIntStateOf(0)
        private set

    private val targetBoundsMap = mutableStateMapOf<TourTargetId, Rect>()

    val currentStep: CoachTourStep?
        get() = if (isActive && activeIndex in steps.indices) steps[activeIndex] else null

    fun start(startIndex: Int = 0) {
        activeIndex = startIndex.coerceIn(0, steps.lastIndex.coerceAtLeast(0))
        isActive = steps.isNotEmpty()
    }

    fun startAtRoute(route: String) {
        start(CapsonGuidedTourCatalog.indexForRoute(route))
    }

    fun next(onFinish: () -> Unit = {}) {
        if (!isActive) return
        if (activeIndex < steps.lastIndex) {
            activeIndex += 1
        } else {
            isActive = false
            onFinish()
        }
    }

    fun previous() {
        if (!isActive) return
        if (activeIndex > 0) {
            activeIndex -= 1
        }
    }

    fun dismiss(onFinish: () -> Unit = {}) {
        isActive = false
        onFinish()
    }

    fun reportTarget(id: TourTargetId, windowRect: Rect) {
        targetBoundsMap[id] = windowRect
    }

    fun boundsFor(id: TourTargetId): Rect? = targetBoundsMap[id]
}

fun Modifier.coachTarget(
    controller: CoachTourController?,
    id: TourTargetId
): Modifier = if (controller == null) {
    this
} else {
    this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            val rect = coords.boundsInWindow()
            if (rect.width > 1f && rect.height > 1f) {
                controller.reportTarget(id, rect)
            }
        }
    }
}

@Composable
fun CoachMarkOverlay(
    controller: CoachTourController,
    rootOriginInWindow: Offset,
    onFinishTour: () -> Unit,
    modifier: Modifier = Modifier
) {
    val step = controller.currentStep ?: return
    val rawWindowRect = controller.boundsFor(step.targetId)
    val localTargetRect = rawWindowRect
        ?.translate(-rootOriginInWindow.x, -rootOriginInWindow.y)

    val density = LocalDensity.current
    var measuredCardHeightPx by remember { mutableFloatStateOf(with(density) { 210.dp.toPx() }) }
    val pulseTransition = rememberInfiniteTransition(label = "coachPulse")
    val pulseRatio by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    val fallbackRect = Rect(0f, 0f, 0f, 0f)
    val animatedTarget by animateRectAsState(
        targetValue = localTargetRect ?: fallbackRect,
        animationSpec = tween(durationMillis = 220),
        label = "spotlightBounds"
    )
    val hasValidTarget = localTargetRect != null && localTargetRect.width > 2f && localTargetRect.height > 2f

    val accentColor = MaterialTheme.colorScheme.primary
    val arrowFillColor = MaterialTheme.colorScheme.surface

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { /* consume scrim taps cleanly */ }
            )
    ) {
        val screenW = constraints.maxWidth.toFloat()
        val screenH = constraints.maxHeight.toFloat()
        val marginPx = with(density) { 16.dp.toPx() }
        val padPx = with(density) { 6.dp.toPx() }
        val radiusPx = with(density) { 14.dp.toPx() }
        val arrowHeightPx = with(density) { 14.dp.toPx() }
        val arrowHalfWidthPx = with(density) { 13.dp.toPx() }
        val effectiveCardHeightPx = measuredCardHeightPx.coerceAtLeast(with(density) { 120.dp.toPx() })

        val paddedSpotlight = if (hasValidTarget) {
            Rect(
                left = (animatedTarget.left - padPx).coerceAtLeast(marginPx * 0.25f),
                top = (animatedTarget.top - padPx).coerceAtLeast(marginPx * 0.25f),
                right = (animatedTarget.right + padPx).coerceAtMost(screenW - marginPx * 0.25f),
                bottom = (animatedTarget.bottom + padPx).coerceAtMost(screenH - marginPx * 0.25f)
            )
        } else {
            null
        }

        val spaceBelow = paddedSpotlight?.let { screenH - it.bottom } ?: screenH
        val spaceAbove = paddedSpotlight?.top ?: 0f
        val placeCardBelowTarget = paddedSpotlight == null || spaceBelow >= spaceAbove
        val arrowTipOffsetPx = with(density) { (4f * pulseRatio).dp.toPx() }

        val cardTopPx = if (paddedSpotlight == null) {
            ((screenH - effectiveCardHeightPx) * 0.5f).coerceIn(
                marginPx,
                (screenH - effectiveCardHeightPx - marginPx).coerceAtLeast(marginPx)
            )
        } else if (placeCardBelowTarget) {
            (paddedSpotlight.bottom + arrowHeightPx + with(density) { 8.dp.toPx() })
                .coerceAtMost((screenH - effectiveCardHeightPx - marginPx).coerceAtLeast(marginPx))
        } else {
            (paddedSpotlight.top - effectiveCardHeightPx - arrowHeightPx - with(density) { 8.dp.toPx() })
                .coerceAtLeast(marginPx)
        }

        // Scrim + glowing spotlight cutout + directional arrow
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        ) {
            drawRect(color = Color.Black.copy(alpha = 0.74f))

            if (paddedSpotlight != null) {
                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = paddedSpotlight.topLeft,
                    size = paddedSpotlight.size,
                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                    blendMode = BlendMode.Clear
                )

                val glowPad = with(density) { (3f * pulseRatio).dp.toPx() }
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.9f),
                    topLeft = Offset(paddedSpotlight.left - glowPad, paddedSpotlight.top - glowPad),
                    size = androidx.compose.ui.geometry.Size(
                        paddedSpotlight.width + glowPad * 2f,
                        paddedSpotlight.height + glowPad * 2f
                    ),
                    cornerRadius = CornerRadius(radiusPx + glowPad, radiusPx + glowPad),
                    style = Stroke(width = with(density) { 2.5.dp.toPx() })
                )

                val arrowBaseX = paddedSpotlight.center.x.coerceIn(
                    marginPx + arrowHalfWidthPx + 12f,
                    screenW - marginPx - arrowHalfWidthPx - 12f
                )

                val arrowPath = Path()
                if (placeCardBelowTarget && paddedSpotlight.bottom < cardTopPx) {
                    val tipY = (paddedSpotlight.bottom + with(density) { 4.dp.toPx() } - arrowTipOffsetPx)
                        .coerceAtMost(cardTopPx - 2f)
                    val baseY = cardTopPx + 4f
                    arrowPath.moveTo(arrowBaseX, tipY)
                    arrowPath.lineTo(arrowBaseX - arrowHalfWidthPx, baseY)
                    arrowPath.lineTo(arrowBaseX + arrowHalfWidthPx, baseY)
                    arrowPath.close()
                } else if (!placeCardBelowTarget && cardTopPx + effectiveCardHeightPx < paddedSpotlight.top) {
                    val cardBottom = cardTopPx + effectiveCardHeightPx
                    val tipY = (paddedSpotlight.top - with(density) { 4.dp.toPx() } + arrowTipOffsetPx)
                        .coerceAtLeast(cardBottom + 2f)
                    val baseY = cardBottom - 4f
                    arrowPath.moveTo(arrowBaseX, tipY)
                    arrowPath.lineTo(arrowBaseX - arrowHalfWidthPx, baseY)
                    arrowPath.lineTo(arrowBaseX + arrowHalfWidthPx, baseY)
                    arrowPath.close()
                }
                if (!arrowPath.isEmpty) {
                    drawPath(path = arrowPath, color = arrowFillColor)
                    drawPath(
                        path = arrowPath,
                        color = accentColor,
                        style = Stroke(width = with(density) { 1.5.dp.toPx() })
                    )
                }
            }
        }

        // Coach-mark explanatory card positioned accurately opposite the arrow
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, cardTopPx.roundToInt()) }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp,
                shadowElevation = 12.dp,
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .onSizeChanged { sz -> measuredCardHeightPx = sz.height.toFloat() }
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "Step ${controller.activeIndex + 1} of ${controller.steps.size}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        IconButton(
                            onClick = { controller.dismiss(onFinishTour) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close guide",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = step.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = step.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { controller.dismiss(onFinishTour) }) {
                            Text("Skip Tour")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (controller.activeIndex > 0) {
                                TextButton(onClick = { controller.previous() }) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Back")
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                            Button(onClick = { controller.next(onFinishTour) }) {
                                Text(step.nextLabel)
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
