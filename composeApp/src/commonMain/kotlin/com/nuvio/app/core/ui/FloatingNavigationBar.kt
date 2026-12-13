package com.nuvio.app.core.ui

import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import com.nuvio.app.core.ui.glass.LiquidGlassStyle
import com.nuvio.app.core.ui.glass.SolidGlassBar
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.glass.isLiquidRefractionSupported
import com.nuvio.app.core.ui.glass.LiquidGlassEffectDefaults
import com.nuvio.app.core.ui.glass.LiquidGlassEffectSettings
import com.nuvio.app.core.ui.glass.effectiveLiquidGlassCornerRadiusPercent
import com.nuvio.app.core.ui.glass.LiquidGlassIconRefractionSurface
import com.nuvio.app.core.ui.glass.KeyedLiquidGlassRadius
import com.nuvio.app.core.ui.glass.LiquidGlassFrostedBar
import com.nuvio.app.core.ui.glass.LiquidGlassSelectionSurface
import com.nuvio.app.core.ui.glass.shouldCaptureFloatingBar
import com.nuvio.app.core.ui.glass.shouldCaptureTabIcons
import com.nuvio.app.core.ui.jelly.JellyMotion
import com.nuvio.app.core.ui.jelly.JellyTabRow
import com.nuvio.app.core.ui.jelly.JellyTabTargets
import com.nuvio.app.core.ui.jelly.drawJellyGlow
import com.nuvio.app.core.ui.jelly.drawJellyPill
import com.nuvio.app.core.ui.jelly.jellyPillPath
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jetbrains.compose.resources.DrawableResource

internal class FloatingNavigationItem(
    val label: String,
    val selected: Boolean,
    val onClick: () -> Unit,
    val icon: ImageVector? = null,
    val drawable: DrawableResource? = null,
    val content: (@Composable (onClick: () -> Unit, defaultIconColorOverride: Color?) -> Unit)? = null,
    val onLongClick: (() -> Unit)? = null,
    val delegateLongPressToChild: Boolean = false,
    val longPressTimeoutMillis: Long? = null,
    val testTag: String? = null,
)

/**
 * Whether the pill's accent glow can be switched off. Where it cannot, the glow stays on
 * (see [FloatingNavigationBar]).
 */
internal val LocalNuvioTabletNavLayout = staticCompositionLocalOf { false }

// Non-voice navigation surfaces use a stable, permanently silent level by default.
// The active Search surface still receives VoiceSearchCoordinator.audioLevel explicitly.
private val idleVoiceSearchLevel: StateFlow<Float> = MutableStateFlow(0f).asStateFlow()

internal expect val floatingNavigationGlowSupported: Boolean

@Composable
internal fun floatingNavigationBarPadding(): PaddingValues = PaddingValues(
    bottom = nuvioBottomNavigationBarInsets().asPaddingValues().calculateBottomPadding() +
        nuvioBottomNavigationExtraVerticalPadding + 8.dp,
)

// Shared by Android and iOS (the iPad pill and iPhone before iOS 26): the jelly pill with
// drag-to-select, spring motion and haze glass. Only the glass backdrop is per platform.
@Composable
internal fun FloatingNavigationBar(
    items: List<FloatingNavigationItem>,
    modifier: Modifier = Modifier,
    scrollState: NuvioNavBarScrollState? = null,
    backdrop: Backdrop? = null,
    glassStyle: LiquidGlassStyle = LiquidGlassStyle.Default,
    contentPadding: PaddingValues = floatingNavigationBarPadding(),
    compactSize: Boolean = false,
    glowEnabled: Boolean = true,
    liquidGlassBarEffects: LiquidGlassEffectSettings = LiquidGlassEffectDefaults.floatingBar,
    liquidGlassSelectionEffects: LiquidGlassEffectSettings = LiquidGlassEffectDefaults.selectionLens,
    inlineLabels: Boolean = false,
    defaultIconColorOverride: Color? = null,
    scrollBounceTrigger: Int = 0,
    scrollBounceDirection: Float = 0f,
    voiceSearchActive: Boolean = false,
    voiceSearchLevel: StateFlow<Float> = idleVoiceSearchLevel,
    onVoiceSearchCancel: (() -> Unit)? = null,
    voiceSearchAccessibilityDescription: String = "Voice search active. Say a movie or TV show title.",
    labelsOnly: Boolean = false,
) {
    if (items.isEmpty()) return
    val showGlow = !floatingNavigationGlowSupported || glowEnabled
    val glowStrength by animateFloatAsState(
        targetValue = if (showGlow) 1f else 0f,
        animationSpec = tween(420, easing = NuvioTokens.Motion.standard),
        label = "nav_glow_strength",
    )
    val tokens = MaterialTheme.nuvio
    val accentColor = tokens.colors.accent
    val selectionHighlightBase = tokens.colors.surface.copy(alpha = NuvioTokens.Opacity.medium)
    val selectionHighlightFill = accentColor.copy(alpha = accentColor.alpha * 0.2f)
    val selectionHighlightRim = remember(accentColor) {
        Brush.verticalGradient(
            listOf(
                accentColor.copy(alpha = accentColor.alpha * 0.6f),
                accentColor.copy(alpha = accentColor.alpha * 0.15f),
            ),
        )
    }
    val labelFraction by animateFloatAsState(
        targetValue = scrollState?.labelVisibility ?: 1f,
        animationSpec = tween(NuvioTokens.Motion.sheetEnterMillis, easing = NuvioTokens.Motion.standard),
        label = "jelly_labels",
    )
    val layoutDirection = LocalLayoutDirection.current
    val isRtl = layoutDirection == LayoutDirection.Rtl
    val selectedIndex = items.indexOfFirst { it.selected }
    val visualSelectedIndex = visualNavIndex(selectedIndex, items.size, isRtl)
    val motion = remember(items.size, isRtl) { JellyMotion(visualSelectedIndex, items.size) }
    val lastScrollBounceTrigger = remember(motion) { mutableIntStateOf(scrollBounceTrigger) }
    LaunchedEffect(motion, scrollBounceTrigger) {
        if (scrollBounceTrigger == lastScrollBounceTrigger.intValue) return@LaunchedEffect
        lastScrollBounceTrigger.intValue = scrollBounceTrigger
        motion.bounce(scrollBounceDirection)
    }
    val glassMode = resolveNavigationGlass(
        style = glassStyle,
        hasBackdrop = backdrop != null,
        hasSelection = selectedIndex >= 0,
        glassSupported = isLiquidGlassSupported(),
        refractionSupported = isLiquidRefractionSupported(),
    )
    val floatingBarEffects = liquidGlassBarEffects.sanitized(
        LiquidGlassEffectDefaults.floatingBar,
        LiquidGlassEffectDefaults.floatingBarLimits,
    ).forNavigationMaterial(glassStyle, glassMode.barRefraction)
    val selectionLensEffects = liquidGlassSelectionEffects.sanitized(
        LiquidGlassEffectDefaults.selectionLens,
        LiquidGlassEffectDefaults.selectionLensLimits,
    )
    val liquidGlassBarBackdrop = if (glassMode.selectionLens && selectionLensEffects.shouldCaptureFloatingBar()) {
        rememberLayerBackdrop()
    } else {
        null
    }
    val liquidGlassIconsBackdrop = if (glassMode.selectionLens && selectionLensEffects.shouldCaptureTabIcons()) {
        rememberLayerBackdrop()
    } else {
        null
    }
    val floatingBarCornerRadiusPercent = if (glassMode.bar) {
        effectiveLiquidGlassCornerRadiusPercent(floatingBarEffects.cornerRadiusPercent)
    } else {
        50
    }
    val selectionLensCornerRadiusPercent = if (glassMode.selectionLens) {
        effectiveLiquidGlassCornerRadiusPercent(selectionLensEffects.cornerRadiusPercent)
    } else {
        50
    }
    val floatingBarShape = remember(floatingBarCornerRadiusPercent) {
        RoundedCornerShape(floatingBarCornerRadiusPercent)
    }
    val selectionLensShape = remember(selectionLensCornerRadiusPercent) {
        RoundedCornerShape(selectionLensCornerRadiusPercent)
    }
    // The primary lens always samples the screen. Only the optional floating-bar source is
    // composited into this pass; tab icons use a separate refraction-only overlay below so the
    // selected-lens blur cannot smear glyphs when icon refraction is enabled.
    val liquidGlassSelectionBackdrop = if (glassMode.selectionLens) {
        val screenBackdrop = backdrop!!
        if (liquidGlassBarBackdrop != null) {
            rememberCombinedBackdrop(screenBackdrop, liquidGlassBarBackdrop)
        } else {
            screenBackdrop
        }
    } else {
        null
    }
    val selectionPillCornerRadiusPercent = selectionLensCornerRadiusPercent.toFloat()
    val currentItems by rememberUpdatedState(items)
    val currentIsRtl by rememberUpdatedState(isRtl)
    val currentVoiceSearchActive by rememberUpdatedState(voiceSearchActive)
    val density = LocalDensity.current
    val trackHeight = when {
        labelsOnly -> 48.dp
        inlineLabels -> 48.dp + 4.dp * labelFraction
        else -> 48.dp + (if (compactSize) 8.dp else 16.dp) * labelFraction
    }
    // Normalize against this layout variant's expanded track height, then forward the
    // existing label-visibility animation directly; Voice Search owns no duplicate nav state.
    val expandedTrackHeight = when {
        labelsOnly -> 48f
        inlineLabels -> 52f
        compactSize -> 56f
        else -> 64f
    }
    val voiceWaveformPresentationScale = (trackHeight.value / expandedTrackHeight).coerceIn(0.70f, 1f)
    val horizontalPadding = if (labelsOnly) 12.dp else 58.dp - 30.dp * labelFraction
    // Inline (tablet) pill: expanded fits icon + label per tab, compact shrinks to icon-only
    // slots instead of keeping most of the expanded width.
    val inlineMaxWidth = run {
        val compactWidth = 64.dp * items.size + 8.dp
        val expandedWidth = 640.dp
        compactWidth + (expandedWidth - compactWidth) * labelFraction
    }

    SideEffect {
        if (visualSelectedIndex >= 0 && motion.lastDragCommit == visualSelectedIndex) {
            motion.snap(visualSelectedIndex)
        }
    }
    LaunchedEffect(visualSelectedIndex, items.size) {
        if (motion.lastDragCommit == visualSelectedIndex) {
            motion.snap(visualSelectedIndex)
        } else {
            motion.select(visualSelectedIndex)
        }
    }
    LaunchedEffect(motion.running) {
        if (!motion.running) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (motion.running) {
            withFrameNanos { now ->
                motion.advance((now - previous) / 1_000_000_000.0)
                previous = now
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(contentPadding)
            .padding(horizontal = horizontalPadding),
        contentAlignment = if (labelsOnly) Alignment.Center else Alignment.BottomCenter,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .widthIn(max = if (inlineLabels) inlineMaxWidth else 400.dp)
                .fillMaxWidth()
                .height(trackHeight)
                .onSizeChanged {
                    motion.resize(it.width / density.density, it.height / density.density, items.size)
                }
                // The full, unchanged glass pill is the cancel target, matching native iOS.
                // Descendant waveform semantics merge into one accessible button action.
                .then(
                    if (voiceSearchActive && onVoiceSearchCancel != null) {
                        Modifier.clickable(
                            role = Role.Button,
                            onClickLabel = "Cancel voice search",
                            onClick = onVoiceSearchCancel,
                        )
                    } else {
                        Modifier
                    },
                )
                .pointerInput(motion, density, items.size, isRtl) {
                    // Voice Search activation must not restart this handler mid-gesture:
                    // it still owns the finger-up event that must not select the Search tab.
                    detectJellyTabGestures(
                        motion,
                        density.density,
                        { currentItems },
                        { currentIsRtl },
                        { currentVoiceSearchActive },
                    )
                },
            contentAlignment = Alignment.TopStart,
        ) {
            val liquidGlassSelectionTabWidth = ((maxWidth - 8.dp) / items.size).coerceAtLeast(0.dp)
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val frame = motion.frame
                        scaleX = frame.trackScale
                        scaleY = frame.trackScale
                    },
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            val frame = motion.frame
                            transformOrigin = TransformOrigin(
                                if (size.width > 0) frame.originX * density.density / size.width else 0.5f,
                                0.5f,
                            )
                            scaleX = frame.trackScaleX
                            translationY = frame.trackOffsetY * density.density
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer { translationX = motion.frame.panelOffset * density.density },
                    ) {
                        Box(Modifier.matchParentSize()) {
                            KeyedLiquidGlassRadius(
                                cornerRadiusPercent = floatingBarCornerRadiusPercent.toFloat(),
                            ) {
                                Box(
                                    Modifier.matchParentSize()
                                        .drawWithContent {
                                            drawContent()
                                            val outline = floatingBarShape.createOutline(size, layoutDirection, this)
                                            clipPath(Path().apply { addOutline(outline) }) {
                                                drawJellyGlow(motion.frame, accentColor.copy(alpha = accentColor.alpha * glowStrength))
                                            }
                                        },
                                ) {
                                    if (glassMode.bar) {
                                        LiquidGlassFrostedBar(
                                            backdrop = backdrop!!,
                                            modifier = Modifier.matchParentSize(),
                                            glowStrength = glowStrength,
                                            settings = floatingBarEffects,
                                            style = glassStyle,
                                        )
                                        if (liquidGlassBarBackdrop != null) {
                                            // Capture the frosted glass surface without its own lens effect.
                                            // The selected lens then refracts this source once, rather than
                                            // sampling an already-refracted copy of the visible bar.
                                            Box(
                                                Modifier.matchParentSize()
                                                    .graphicsLayer { alpha = 0f }
                                                    .layerBackdrop(liquidGlassBarBackdrop),
                                            ) {
                                                LiquidGlassFrostedBar(
                                                    backdrop = backdrop!!,
                                                    modifier = Modifier.matchParentSize(),
                                                    glowStrength = glowStrength,
                                                    settings = floatingBarEffects,
                                                    style = glassStyle.copy(shadow = false),
                                                    includeRefraction = false,
                                                )
                                            }
                                        }
                                    } else {
                                        SolidGlassBar(Modifier.matchParentSize(), glassStyle.edgeHighlight)
                                    }
                                }
                            }
                            Crossfade(
                                targetState = voiceSearchActive,
                                // The tab rows and hit targets use matchParentSize; the Crossfade
                                // itself must occupy the full measured track or its intrinsic
                                // content (the compact waveform/selection lens) collapses the row.
                                // Establish the full track during parent measurement; matchParentSize alone
                                // defers sizing until the Box has already measured its content.
                                modifier = Modifier.fillMaxSize(),
                                animationSpec = tween(
                                    durationMillis = if (systemReduceMotionEnabled) 0 else 170,
                                    easing = NuvioTokens.Motion.standard,
                                ),
                                label = "voice_search_foreground",
                            ) { showVoiceSearch ->
                            // Crossfade's own content wrapper is wrap-content. Its branch must
                            // establish the full track size before matchParentSize tab layers
                            // and the independently positioned selection lens are measured.
                            Box(Modifier.fillMaxSize()) {
                            if (!showVoiceSearch) {
                                Box(
                                Modifier.matchParentSize().drawWithContent {
                                    if (selectedIndex >= 0) {
                                        clipPath(
                                            jellyPillPath(motion.frame, items.size, selectionPillCornerRadiusPercent),
                                            ClipOp.Difference,
                                        ) {
                                            this@drawWithContent.drawContent()
                                        }
                                    } else {
                                        drawContent()
                                    }
                                },
                            ) {
                                JellyTabRow(items, labelFraction, motion, active = false, compactSize = compactSize, modifier = Modifier.matchParentSize(), inlineLabels = inlineLabels, inactiveColorOverride = defaultIconColorOverride, labelsOnly = labelsOnly)
                            }
                            if (liquidGlassIconsBackdrop != null) {
                                // Capture the active tab row only when explicitly requested.
                                // It is a lens source, not a second visible set of icons.
                                Box(
                                    Modifier
                                        .matchParentSize()
                                        .clearAndSetSemantics {}
                                        .graphicsLayer { alpha = 0f }
                                        .layerBackdrop(liquidGlassIconsBackdrop),
                                ) {
                                    Box(Modifier.matchParentSize()) {
                                        // Match the visible row: inactive tabs must not remain
                                        // underneath the active icon source inside the selected pill.
                                        Box(
                                            Modifier.matchParentSize().drawWithContent {
                                                if (selectedIndex >= 0) {
                                                    clipPath(
                                                        jellyPillPath(
                                                            motion.frame,
                                                            items.size,
                                                            selectionPillCornerRadiusPercent,
                                                        ),
                                                        ClipOp.Difference,
                                                    ) {
                                                        this@drawWithContent.drawContent()
                                                    }
                                                } else {
                                                    drawContent()
                                                }
                                            },
                                        ) {
                                            JellyTabRow(
                                                items,
                                                labelFraction,
                                                motion,
                                                active = false,
                                                compactSize = compactSize,
                                                modifier = Modifier.matchParentSize(),
                                                inlineLabels = inlineLabels,
                                                labelsOnly = labelsOnly,
                                                inactiveColorOverride = defaultIconColorOverride,
                                            )
                                        }
                                        Box(
                                            Modifier.matchParentSize().drawWithContent {
                                                if (selectedIndex >= 0) {
                                                    clipPath(
                                                        jellyPillPath(
                                                            motion.frame,
                                                            items.size,
                                                            selectionPillCornerRadiusPercent,
                                                        ),
                                                    ) {
                                                        this@drawWithContent.drawContent()
                                                    }
                                                } else {
                                                    drawContent()
                                                }
                                            },
                                        ) {
                                            JellyTabRow(
                                                items,
                                                labelFraction,
                                                motion,
                                                active = true,
                                                compactSize = compactSize,
                                                modifier = Modifier.matchParentSize(),
                                                inlineLabels = inlineLabels,
                                                labelsOnly = labelsOnly,
                                            )
                                        }
                                    }
                                }
                            }
                        if (selectedIndex >= 0) {
                            if (liquidGlassSelectionBackdrop != null) {
                                KeyedLiquidGlassRadius(
                                    cornerRadiusPercent = selectionLensCornerRadiusPercent.toFloat(),
                                ) {
                                    Box(
                                        Modifier
                                            .width(liquidGlassSelectionTabWidth)
                                            .height(trackHeight - 8.dp),
                                    ) {
                                        LiquidGlassSelectionSurface(
                                            backdrop = liquidGlassSelectionBackdrop,
                                            pressProgress = { ((motion.frame.contentScale - 1f) / 0.2f).coerceIn(0f, 1f) },
                                            shape = { selectionLensShape },
                                            modifier = Modifier.matchParentSize(),
                                            settings = selectionLensEffects,
                                            layerBlock = {
                                                // Apply the moving lens transform inside drawBackdrop so
                                                // Kyant's backdrop sampler can invert it for source mapping.
                                                val frame = motion.frame
                                                // This lens is inside the same parent layer that applies panelOffset.
                                                translationX = liquidGlassSelectionTranslationX(
                                                    position = frame.position,
                                                    count = items.size,
                                                    tabWidthPx = liquidGlassSelectionTabWidth.toPx(),
                                                    insetPx = 4.dp.toPx(),
                                                    isRtl = isRtl,
                                                )
                                                translationY = 4.dp.toPx()
                                                scaleX = frame.pillScaleX
                                                scaleY = frame.pillScaleY
                                            },
                                        )
                                    }
                                }
                                Box(
                                    Modifier
                                        .matchParentSize()
                                        .clearAndSetSemantics {}
                                        .drawBehind {
                                            val frame = motion.frame
                                            val emphasis = 1f - 0.5f * ((frame.contentScale - 1f) / 0.2f).coerceIn(0f, 1f)
                                            val pill = jellyPillPath(frame, items.size, selectionPillCornerRadiusPercent)
                                            drawPath(pill, selectionHighlightBase, alpha = emphasis)
                                            drawPath(pill, selectionHighlightFill, alpha = emphasis)
                                            drawPath(
                                                path = pill,
                                                brush = selectionHighlightRim,
                                                style = Stroke(1.dp.toPx()),
                                                alpha = emphasis,
                                            )
                                        },
                                )
                            }

                            // Keep icon refraction separate from the main screen/bar lens: the
                            // configured lens blur must not blur this icon-only source a second time.
                            if (liquidGlassIconsBackdrop != null && motion.tabIconRefractionActive) {
                                Box(
                                    Modifier
                                        .width(liquidGlassSelectionTabWidth)
                                        .height(trackHeight - 8.dp),
                                ) {
                                    LiquidGlassIconRefractionSurface(
                                        backdrop = liquidGlassIconsBackdrop,
                                        shape = { selectionLensShape },
                                        modifier = Modifier.matchParentSize(),
                                        settings = selectionLensEffects,
                                        layerBlock = {
                                            val frame = motion.frame
                                            translationX = liquidGlassSelectionTranslationX(
                                                position = frame.position,
                                                count = items.size,
                                                tabWidthPx = liquidGlassSelectionTabWidth.toPx(),
                                                insetPx = 4.dp.toPx(),
                                                isRtl = isRtl,
                                            )
                                            translationY = 4.dp.toPx()
                                            scaleX = frame.pillScaleX
                                            scaleY = frame.pillScaleY
                                        },
                                    )
                                }
                            }
                            // Keep the selected row crisp at rest and during vertical scrolling.
                            // Hide this duplicate only while a horizontal lens drag is refracting
                            // the captured icon source.
                            if (liquidGlassIconsBackdrop == null || !motion.tabIconRefractionActive) {
                                Box(
                                    Modifier.matchParentSize()
                                        .clearAndSetSemantics {}
                                        .then(
                                            if (liquidGlassSelectionBackdrop != null) {
                                                Modifier.drawWithContent {
                                                    clipPath(
                                                        jellyPillPath(
                                                            motion.frame,
                                                            items.size,
                                                            selectionPillCornerRadiusPercent,
                                                        ),
                                                    ) {
                                                        this@drawWithContent.drawContent()
                                                    }
                                                }
                                            } else {
                                                Modifier.drawWithContent {
                                                    drawJellyPill(
                                                        motion.frame,
                                                        items.size,
                                                        SolidSelectionPillFill,
                                                        accentColor.copy(alpha = accentColor.alpha * glowStrength),
                                                    ) { this@drawWithContent.drawContent() }
                                                    drawPath(
                                                        path = jellyPillPath(motion.frame, items.size),
                                                        color = SolidSelectionPillEdge,
                                                        style = Stroke(1.dp.toPx()),
                                                    )
                                                }
                                            },
                                        ),
                                ) {
                                    JellyTabRow(items, labelFraction, motion, active = true, compactSize = compactSize, modifier = Modifier.matchParentSize(), inlineLabels = inlineLabels, labelsOnly = labelsOnly)
                                }
                            }
                        }
                        JellyTabTargets(
                            items,
                            labelFraction,
                            motion,
                            compactSize,
                            Modifier.matchParentSize(),
                            inlineLabels = inlineLabels,
                            defaultIconColorOverride = defaultIconColorOverride,
                            enabled = !voiceSearchActive,
                        )
                            } else {
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .fillMaxSize()
                                        .padding(horizontal = 24.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Mic,
                                        contentDescription = voiceSearchAccessibilityDescription,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = voiceSearchAccessibilityDescription.substringBefore('.'),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            }
                            }
                        }
                    }
                }
            }
        }
    }
}


internal data class NavigationGlassMode(
    val bar: Boolean,
    val barRefraction: Boolean,
    val selectionLens: Boolean,
)

/**
 * The material is the only nav bar switch: SOLID (or the app-wide glass toggle being off, or no
 * RenderEffect) draws the solid pill. Lens refraction needs RuntimeShader (Android 13+); below
 * that the bar keeps its blur and the selected tab falls back to the solid jelly pill.
 */
internal fun resolveNavigationGlass(
    style: LiquidGlassStyle,
    hasBackdrop: Boolean,
    hasSelection: Boolean,
    glassSupported: Boolean,
    refractionSupported: Boolean,
): NavigationGlassMode {
    val bar = hasBackdrop && style.usesBackdrop && glassSupported
    return NavigationGlassMode(
        bar = bar,
        barRefraction = bar && style.usesLens && refractionSupported,
        selectionLens = bar && refractionSupported && style.selectionLens && hasSelection,
    )
}

internal fun LiquidGlassEffectSettings.forNavigationMaterial(
    style: LiquidGlassStyle,
    refraction: Boolean,
): LiquidGlassEffectSettings = copy(
    blurRadiusDp = if (style.usesBlur) blurRadiusDp else 0f,
    refractionHeightDp = if (refraction) refractionHeightDp else 0f,
    refractionAmountDp = if (refraction) refractionAmountDp else 0f,
)

internal fun visualNavIndex(logicalIndex: Int, count: Int, isRtl: Boolean): Int =
    if (logicalIndex in 0 until count && isRtl) count - 1 - logicalIndex else logicalIndex

internal fun logicalNavIndex(visualIndex: Int, count: Int, isRtl: Boolean): Int =
    if (visualIndex in 0 until count && isRtl) count - 1 - visualIndex else visualIndex

/**
 * Converts the selected visual slot into an offset from Box's logical-start alignment.
 * That alignment is left in LTR and right in RTL, so the physical translation must mirror.
 */
/**
 * Converts a selected visual slot to an offset local to the already translated navigation row.
 * JellyMotion's physical panelOffset is applied once by the shared parent graphics layer; applying
 * it here as well would make the selected lens drift twice as far as the visible tabs.
 */
internal fun liquidGlassSelectionTranslationX(
    position: Float,
    count: Int,
    tabWidthPx: Float,
    insetPx: Float,
    isRtl: Boolean,
): Float = if (isRtl) {
    -insetPx - tabWidthPx * (count - 1 - position)
} else {
    insetPx + tabWidthPx * position
}

internal suspend fun PointerInputScope.detectJellyTabGestures(
    motion: JellyMotion,
    density: Float,
    currentItems: () -> List<FloatingNavigationItem>,
    isRtl: () -> Boolean,
    isVoiceSearchActive: () -> Boolean,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val initialItems = currentItems()
        val initialVisualIndex = motion.hitTestIndex(down.position.x / density)
        val initialLogicalIndex = logicalNavIndex(initialVisualIndex, initialItems.size, isRtl())
        val initialItem = initialItems.getOrNull(initialLogicalIndex)
        val longPressTimeoutMillis = initialItem?.longPressTimeoutMillis
            ?: viewConfiguration.longPressTimeoutMillis
        if (isVoiceSearchActive()) {
            // In Voice Search mode, leave taps available to the bar's cancel click target.
            // Do not consume this gesture; only wait for it to finish before re-arming.
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.none { it.pressed }) break
            }
            return@awaitEachGesture
        }
        motion.begin(down.position.x / density, down.position.y / density)
        var claimed = false
        var finished = false
        var longPressDeadlineReached = false
        var lastUptimeMillis = down.uptimeMillis
        try {
            while (true) {
                val remainingLongPressMillis =
                    (longPressTimeoutMillis - (lastUptimeMillis - down.uptimeMillis))
                        .coerceAtLeast(0L)
                val event = if (!claimed && !longPressDeadlineReached) {
                    withTimeoutOrNull(remainingLongPressMillis) {
                        awaitPointerEvent(PointerEventPass.Initial)
                    }
                } else {
                    awaitPointerEvent(PointerEventPass.Initial)
                }

                if (event == null) {
                    longPressDeadlineReached = true
                    val visualIndex = motion.hitTestIndex(down.position.x / density)
                    val items = currentItems()
                    val logicalIndex = logicalNavIndex(visualIndex, items.size, isRtl())
                    val item = items.getOrNull(logicalIndex)
                    if (!claimed && item?.onLongClick != null) {
                        val selectedIndex = items.indexOfFirst { it.selected }
                        motion.cancel(visualNavIndex(selectedIndex, items.size, isRtl()))
                        // Match the upward Jelly spring bounce used by navigation-bar settings.
                        motion.bounce(-1f)
                        // Claim the entire gesture, not only its original down event.
                        // Child selectable handlers have already seen down during Main pass;
                        // consuming each remaining change during Initial prevents the release
                        // from being interpreted as a normal tab click.
                        down.consume()
                        item.onLongClick.invoke()
                        while (true) {
                            val releaseEvent = awaitPointerEvent(PointerEventPass.Initial)
                            releaseEvent.changes.forEach { it.consume() }
                            if (releaseEvent.changes.none { it.pressed }) break
                        }
                        finished = true
                        break
                    }
                    // The profile tab owns a nested long-press-and-drag gesture. Yield this
                    // pointer stream before the parent consumes drag deltas, so the child can
                    // track the finger across its quick-switch popup.
                    if (item?.delegateLongPressToChild == true) {
                        return@awaitEachGesture
                    }
                    // Items without a long-press action retain their normal tap behavior.
                    continue
                }

                if (!motion.dragging) {
                    finished = true
                    break
                }
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                lastUptimeMillis = change.uptimeMillis
                if (event.changes.count { it.pressed } > 1) break
                val delta = change.position - down.position
                if (max(abs(delta.x), abs(delta.y)) > viewConfiguration.touchSlop) claimed = true
                if (claimed) change.consume()
                val mainEvent = awaitPointerEvent(PointerEventPass.Main)
                if (motion.hasHandledLongPress()) {
                    motion.clearHandledLongPress()
                    mainEvent.changes.forEach { pointer -> if (pointer.pressed) pointer.consume() }
                    finished = true
                    break
                }
                if (!motion.dragging) {
                    finished = true
                    break
                }
                val mainChange = mainEvent.changes.firstOrNull { it.id == down.id } ?: change
                if (mainChange.isConsumed && !claimed) break
                motion.drag(delta.x / density, delta.y / density)
                if (!mainChange.pressed) {
                    val visualIndex = motion.finish()
                    val items = currentItems()
                    val logicalIndex = logicalNavIndex(visualIndex, items.size, isRtl())
                    finished = true
                    items.getOrNull(logicalIndex)?.onClick?.invoke()
                    mainChange.consume()
                    break
                }
            }
        } finally {
            if (!finished) {
                val items = currentItems()
                val selectedIndex = items.indexOfFirst { it.selected }
                motion.cancel(visualNavIndex(selectedIndex, items.size, isRtl()))
            }
        }
    }
}

private val SolidSelectionPillFill = Color.Black.copy(alpha = 0.34f)
private val SolidSelectionPillEdge = Color.White.copy(alpha = 0.28f)
