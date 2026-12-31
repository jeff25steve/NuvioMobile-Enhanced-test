package com.nuvio.app.features.home.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.homeHeroIndicatorOpticalTopology
import com.nuvio.app.core.ui.glass.liquidGlassForSurface
import com.nuvio.app.core.ui.glass.liquidGlassShape
import kotlin.math.roundToInt

/**
 * Keep the compact visual carousel marks and direct page taps, without placing
 * overlapping expanded accessibility targets on each 8dp dot.
 *
 * The caller supplies localized labels and the settled item index. Animated
 * pager values are read only while drawing or resolving a physical tap.
 */
@Composable
internal fun AccessibleHeroPageIndicator(
    itemCount: Int,
    selectedIndex: Int,
    currentPage: () -> Int,
    currentOffset: () -> Float,
    contentLabel: String,
    positionLabel: String,
    previousLabel: String,
    nextLabel: String,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onFocusChanged: (Boolean) -> Unit = {},
    backdrop: Backdrop? = null,
    reduceMotion: Boolean = false,
    previewGlass: Boolean = false,
    gestureIdentity: Any? = null,
    neutralBackground: (() -> Color)? = null,
) {
    if (itemCount <= 1) return
    val selected = selectedIndex.coerceIn(0, itemCount - 1)
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val onSelection by rememberUpdatedState(onSelect)
    val page by rememberUpdatedState(currentPage)
    val offset by rememberUpdatedState(currentOffset)
    val onFocused by rememberUpdatedState(onFocusChanged)
    val latestSelected by rememberUpdatedState(selected)
    val reduced by rememberUpdatedState(reduceMotion)
    var focused by remember { mutableStateOf(false) }
    val color = MaterialTheme.colorScheme.onBackground
    // The adaptive glass film describes the dark/light canvas sampled by
    // the tiny lens, not the opaque foreground fallback. Keep those separate
    // so a near-black hero receives its normal sheen while disabled glass
    // still paints an unmistakable solid selected pill.
    val canvasColor = MaterialTheme.colorScheme.background
    // Light schemes need a little more neutral contrast against a pale
    // canvas, while dark schemes retain the quieter original marks.
    val neutralOpacity = if (canvasColor.luminance() > 0.5f) 0.50f else 0.42f
    val latestNeutralBackground by rememberUpdatedState(neutralBackground)
    // Observe the actual Home wash only in the drawing path. Recalculate for
    // a changed wash, not for pager motion; preview/unknown callers keep defaults.
    val adaptiveNeutralOpacity by remember(color, neutralOpacity) {
        derivedStateOf {
            latestNeutralBackground?.invoke()?.let { heroIndicatorNeutralOpacity(color, it, neutralOpacity) }
                ?: neutralOpacity
        }
    }
    val solidSelection = remember(color) { SolidColor(color) }
    DisposableEffect(Unit) {
        onDispose { if (focused) onFocused(false) }
    }

    val previous = { if (selected == 0) itemCount - 1 else selected - 1 }
    val next = { if (selected == itemCount - 1) 0 else selected + 1 }

    Box(
        modifier = modifier
            .width(maxOf(48f, heroIndicatorSpan(itemCount)).dp)
            .height(48.dp)
            .onFocusChanged {
                if (focused != it.isFocused) {
                    focused = it.isFocused
                    onFocused(focused)
                }
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val index = when (event.key) {
                    Key.DirectionLeft -> if (isRtl) next() else previous()
                    Key.DirectionRight -> if (isRtl) previous() else next()
                    else -> return@onKeyEvent false
                }
                onSelection(index)
                true
            }
            .focusable()
            .semantics {
                contentDescription = contentLabel
                stateDescription = positionLabel
                progressBarRangeInfo = ProgressBarRangeInfo(selected.toFloat(), 0f..(itemCount - 1).toFloat(), itemCount - 2)
                setProgress { value ->
                    if (!value.isFinite()) false
                    else {
                        val target = value.coerceIn(0f, (itemCount - 1).toFloat()).roundToInt()
                        if (target == selected) false else {
                            onSelection(target)
                            true
                        }
                    }
                }
                customActions = listOf(
                    CustomAccessibilityAction(previousLabel) { onSelection(previous()); true },
                    CustomAccessibilityAction(nextLabel) { onSelection(next()); true },
                )
            }
            // A remapped pager cancels a held index; ordinary motion retains its original press target.
            .pointerInput(itemCount, isRtl, gestureIdentity) {
                detectTapGestures(
                    onPress = { touch ->
                        // Resolve the logical target at press rather than release:
                        // a running pager animation may move the pill meanwhile.
                        val target = heroIndicatorDotAt(
                            x = touch.x,
                            itemCount = itemCount,
                            page = if (reduced) latestSelected else page(),
                            offset = if (reduced) 0f else offset(),
                            availableWidth = size.width.toFloat(),
                            unitPx = 1.dp.toPx(),
                            isRtl = isRtl,
                        )
                        if (tryAwaitRelease()) target?.let(onSelection)
                    },
                )
            },
    ) {
        // Both the decorative row and the single lens use the very same measured
        // width and live pager frame. No independent animation clock or backdrop
        // capture is created here. The caller supplies only the actual strip
        // behind this control; unavailable/disabled glass remains a solid pill.
        Canvas(Modifier.matchParentSize()) {
            val dotHeight = minOf(8.dp.toPx(), size.height)
            val top = (size.height - dotHeight) / 2f
            val framePage = if (reduced) latestSelected else page()
            val frameOffset = if (reduced) 0f else offset()
            val lens = heroIndicatorLensGeometry(itemCount, framePage, frameOffset, size.width, 1.dp.toPx(), isRtl)
            if (focused) {
                val stroke = 1.dp.toPx()
                val inset = stroke / 2f
                if (size.width > stroke && size.height > stroke) {
                    drawRoundRect(
                        color = color.copy(alpha = 0.85f),
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = CornerRadius(minOf(size.height, size.width) / 2f),
                        style = Stroke(stroke),
                    )
                }
            }
            val unit = minOf(1.dp.toPx(), size.width / heroIndicatorSpan(itemCount))
            val opacityForWash = adaptiveNeutralOpacity
            forEachHeroIndicatorDot(itemCount, framePage, frameOffset, size.width, 1.dp.toPx(), isRtl) { _, left, right, _ ->
                val center = (left + right) / 2f
                val width = 8f * unit
                val dotLeft = center - width / 2f
                val dotRight = center + width / 2f
                val opacity = heroIndicatorNeutralDotAlpha(dotLeft, dotRight, lens)
                drawRoundRect(
                    // Secondary marks remain visually quieter than the filled
                    // selected surface; direct hit geometry stays unchanged.
                    color = color.copy(alpha = color.alpha * opacityForWash * opacity),
                    topLeft = Offset(dotLeft, top),
                    size = Size(width, dotHeight),
                    cornerRadius = CornerRadius(minOf(width, dotHeight) / 2f),
                )
            }
        }

        val surface = LiquidGlassSurface.HOME_HERO_INDICATOR
        val rimShape = liquidGlassShape(surface, CircleShape, preview = previewGlass)
        // The layout node places the real single lens child in physical pixels,
        // before Backdrop samples its position. Do not translate a glass layer
        // outside drawBackdrop: that would sample the wrong source coordinates.
        // Native root evidence isolated the empty first frame to an existing
        // lens gaining refraction. Recreate only this tiny optical node at
        // resolved effect-topology boundaries, not across positive slider
        // magnitudes, pager frames, source color or focus.
        val opticalTopology = homeHeroIndicatorOpticalTopology(previewGlass, backdrop)
        key(opticalTopology) {
            Box(
                Modifier
                    .matchParentSize()
                    .layout { measurable, constraints ->
                        val width = constraints.maxWidth
                        val height = constraints.maxHeight
                        val dotHeight = minOf(8.dp.roundToPx(), height)
                        val lens = heroIndicatorLensGeometry(
                            itemCount = itemCount,
                            page = if (reduced) latestSelected else page(),
                            offset = if (reduced) 0f else offset(),
                            availableWidth = width.toFloat(),
                            unitPx = 1.dp.toPx(),
                            isRtl = isRtl,
                        )
                        if (lens == null || width <= 0 || dotHeight <= 0) {
                            layout(width, height) {}
                        } else {
                            val left = lens.left.roundToInt().coerceIn(0, width - 1)
                            val right = lens.right.roundToInt().coerceIn(left + 1, width)
                            val child = measurable.measure(Constraints.fixed(right - left, dotHeight))
                            layout(width, height) {
                                // Only seam opacity uses a layer; placement is absolute
                                // and carries the correct physical source coordinates.
                                val top = (height - dotHeight) / 2
                                if (lens.alpha < 1f) child.placeWithLayer(left, top) { alpha = lens.alpha }
                                else child.place(left, top)
                            }
                        }
                    }
                    // The explicit renderer appends its effect to the receiver.
                    // Keep the frame-positioning layout outside that receiver so
                    // the lens is measured exactly once, in the intended pixels.
                    .then(
                        Modifier.liquidGlassForSurface(
                            surface = surface,
                            shape = CircleShape,
                            tint = color,
                            fallback = canvasColor,
                            fallbackBrush = solidSelection,
                            explicitBackdrop = backdrop,
                            useExplicitBackdrop = true,
                            preview = previewGlass,
                        ),
                    )
                    .drawWithCache {
                        val path = Path().apply { addOutline(rimShape.createOutline(size, layoutDirection, this@drawWithCache)) }
                        val rim = 0.65.dp.toPx()
                        val rimLight = Brush.verticalGradient(
                            0f to color.copy(alpha = color.alpha * 0.88f),
                            1f to color.copy(alpha = color.alpha * 0.55f),
                            endY = size.height,
                        )
                        onDrawWithContent {
                            drawContent()
                            // The independent narrow rim keeps selected state legible
                            // even over a near-black scrim or a transparent recipe.
                            drawPath(path, brush = rimLight, style = Stroke(rim))
                        }
                    },
            )
        }
    }
}
