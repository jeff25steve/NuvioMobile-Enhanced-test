package com.nuvio.app.features.home.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Density
import com.kyant.backdrop.Backdrop
import com.nuvio.app.core.ui.glass.LiquidGlassBackdropHost

/**
 * The hero's tiny source is an analytic tonal wash, not a bitmap. Draw the
 * same procedure into the visible source and the pinned Kyant lens directly.
 * In particular, do not record a second GraphicsLayer for the source: both
 * custom and upstream recorded sources have lost their child content under
 * positive refraction in actual native-host evidence.
 *
 * The source and lens must be attached siblings in the same layout root.
 * The lens uses its actual measured position, including RTL/physical pager
 * placement; no independently animated or inferred dp position is involved.
 */
@Stable
internal class HeroIndicatorProceduralBackdrop(
    private val sourceDraw: DrawScope.(Size) -> Unit,
) : Backdrop, LiquidGlassBackdropHost {
    // Draw observers need the actual position even when the coordinates
    // object stays identical. Compositional readiness must *not* observe every
    // placement callback: it changes only on valid source attach/detach/size.
    private var sourceOwner: Any? = null
    private var sourceCoordinates: LayoutCoordinates? by mutableStateOf(null, neverEqualPolicy())
    private var ready by mutableStateOf(false)

    override val isCoordinatesDependent: Boolean = true
    override val isReady: Boolean get() = ready

    internal fun attachSource(owner: Any, coordinates: LayoutCoordinates) {
        if (!coordinates.isAttached) {
            detachSource(owner)
            return
        }
        sourceOwner = owner
        sourceCoordinates = coordinates
        ready = coordinates.size.width > 0 && coordinates.size.height > 0
    }

    internal fun detachSource(owner: Any) {
        if (sourceOwner !== owner) return
        sourceOwner = null
        sourceCoordinates = null
        ready = false
    }

    internal fun drawVisibleSource(scope: DrawScope) = sourceDraw(scope, scope.size)

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        // This local hero strip has no independent Kyant layer transform.
        // Fail closed rather than sampling an unsupported transformed source.
        if (layerBlock != null) return
        val source = sourceCoordinates ?: return
        val target = coordinates ?: return
        if (!source.isAttached || !target.isAttached ||
            target.size.width <= 0 || target.size.height <= 0
        ) return
        val offset = try {
            if (source.findRootCoordinates() !== target.findRootCoordinates()) return
            source.localPositionOf(target, Offset.Zero)
        } catch (_: IllegalArgumentException) {
            return
        } catch (_: IllegalStateException) {
            return
        }
        if (!offset.isSpecified || !offset.x.isFinite() || !offset.y.isFinite()) return
        val sourceSize = Size(source.size.width.toFloat(), source.size.height.toFloat())
        if (sourceSize.width <= 0f || sourceSize.height <= 0f) return
        withTransform({ translate(-offset.x, -offset.y) }) {
            sourceDraw(sourceSize)
        }
    }
}

@Composable
internal fun rememberHeroIndicatorProceduralBackdrop(
    sourceDraw: DrawScope.(Size) -> Unit,
): HeroIndicatorProceduralBackdrop {
    val latest = rememberUpdatedState(sourceDraw)
    return remember { HeroIndicatorProceduralBackdrop { sourceSize -> latest.value(this, sourceSize) } }
}

internal fun Modifier.heroIndicatorProceduralSource(
    backdrop: HeroIndicatorProceduralBackdrop,
): Modifier = this then HeroIndicatorSourceElement(backdrop)

private data class HeroIndicatorSourceElement(
    val backdrop: HeroIndicatorProceduralBackdrop,
) : ModifierNodeElement<HeroIndicatorSourceNode>() {
    override fun create() = HeroIndicatorSourceNode(backdrop)

    override fun update(node: HeroIndicatorSourceNode) {
        node.update(backdrop)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "heroIndicatorProceduralSource"
    }
}

private class HeroIndicatorSourceNode(
    private var backdrop: HeroIndicatorProceduralBackdrop,
) : DrawModifierNode, GlobalPositionAwareModifierNode, Modifier.Node() {
    private var coordinates: LayoutCoordinates? = null

    fun update(next: HeroIndicatorProceduralBackdrop) {
        if (backdrop !== next) {
            backdrop.detachSource(this)
            backdrop = next
            coordinates?.let { backdrop.attachSource(this, it) }
        }
        invalidateDraw()
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        backdrop.attachSource(this, coordinates)
    }

    override fun ContentDrawScope.draw() {
        backdrop.drawVisibleSource(this)
        drawContent()
    }

    override fun onDetach() {
        backdrop.detachSource(this)
        coordinates = null
    }
}

@Composable
internal fun rememberHeroIndicatorTonalBackdrop(
    baseColor: () -> Color,
    onBackground: Color,
): HeroIndicatorProceduralBackdrop {
    val painter = remember { HeroIndicatorTonalPainter() }
    return rememberHeroIndicatorProceduralBackdrop { sourceSize ->
        painter.draw(this, sourceSize, baseColor(), onBackground)
    }
}

/** One locally retained brush, refreshed only for a new actual size/color. */
private class HeroIndicatorTonalPainter {
    private var previousSize = Size.Unspecified
    private var previousBase = Color.Unspecified
    private var previousOnBackground = Color.Unspecified
    private var previousBrush: Brush? = null

    fun draw(scope: DrawScope, sourceSize: Size, baseColor: Color, onBackground: Color) {
        val width = sourceSize.width
        val height = sourceSize.height
        val radius = width / 2f
        if (radius <= 0f || height <= 0f) return
        val base = baseColor.copy(alpha = 1f)
        val center = Offset(radius, height / 2f)
        val tonalStrip = previousBrush?.takeIf {
            previousSize == sourceSize && previousBase == base && previousOnBackground == onBackground
        } ?: Brush.radialGradient(
            0f to lerp(base, onBackground, 0.025f),
            0.75f to base,
            0.84f to base,
            1f to base.copy(alpha = 0f),
            center = center,
            radius = radius,
        ).also {
            previousSize = sourceSize
            previousBase = base
            previousOnBackground = onBackground
            previousBrush = it
        }
        with(scope) {
            scale(1f, height / width, center) {
                drawRect(tonalStrip, Offset(0f, center.y - radius), Size(width, width))
            }
        }
    }
}
