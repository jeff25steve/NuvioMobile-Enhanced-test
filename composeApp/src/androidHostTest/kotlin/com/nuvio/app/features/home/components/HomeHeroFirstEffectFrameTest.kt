package com.nuvio.app.features.home.components

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import android.view.ViewTreeObserver
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.lens
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidRefractionSupported
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowView

/**
 * Standalone research diagnostic, independent of Home production code.
 * #839 showed that whichever node is captured first after enabling the
 * effect loses its source. Capture BOTH controls in the SAME first root
 * snapshot to distinguish a whole-frame loss from per-node ordering.
 *
 * The second test uses Robolectric's documented optional real ViewRoot
 * draw traversal: PixelCopy reads the rendered surface instead of asking
 * a separate renderer to redraw the view hierarchy. Both modes retain the
 * first sample; a later successful frame never excuses first-frame loss.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeHeroFirstEffectFrameTest {
    private val compose = createComposeRule()

    // Pinned Robolectric 4.18.1 does not relayout an existing window when
    // enabling real drawing. Apply this outer rule before Compose launches
    // its Activity; the inner rule tears it down before settings are reset.
    private val renderMode = TestRule { base, description ->
        object : Statement() {
            override fun evaluate() {
                val real = description.methodName == "firstSurfaceCaptureUsesActualRealDrawTraversals"
                if (real) {
                    ShadowView.setUseRealViewAnimations(true)
                    ShadowView.setUseRealDrawTraversals(true)
                }
                try {
                    base.evaluate()
                } finally {
                    if (real) {
                        ShadowView.setUseRealDrawTraversals(false)
                        ShadowView.setUseRealViewAnimations(false)
                    }
                }
            }
        }
    }

    @get:Rule val rules: RuleChain = RuleChain.outerRule(renderMode).around(compose)

    @Test
    fun firstRootCaptureContainsBothOpticalSourcesInTheSameFrame() {
        traceRootFrames("default-capture", realDraw = false)
    }

    @Test
    fun firstSurfaceCaptureUsesActualRealDrawTraversals() {
        // Supported SDK33+ native graphics path; pinned 4.18.1
        // ViewAnimationTest enables the settings before Activity setup.
        traceRootFrames("real-surface", realDraw = true)
    }

    private data class AppliedEffect(val heightPx: Float, val amountPx: Float, val hasRenderEffect: Boolean)

    private class Counters {
        val rootDraw = AtomicInteger()
        val coordSample = AtomicInteger()
        val canvasSample = AtomicInteger()
        val coordEffect = AtomicInteger()
        val canvasEffect = AtomicInteger()
        val coordPositiveEffect = AtomicInteger()
        val canvasPositiveEffect = AtomicInteger()
        val coordApplied = AtomicReference<AppliedEffect?>(null)
        val canvasApplied = AtomicReference<AppliedEffect?>(null)
        fun describe() = "rootDraw=${rootDraw.get()} coordSample=${coordSample.get()} canvasSample=${canvasSample.get()} coordEffect=${coordEffect.get()} canvasEffect=${canvasEffect.get()} coordPositive=${coordPositiveEffect.get()} canvasPositive=${canvasPositiveEffect.get()} coordApplied=${coordApplied.get()} canvasApplied=${canvasApplied.get()}"
    }

    private class CoordinateSource(private val counters: Counters) : Backdrop {
        var source: LayoutCoordinates? by mutableStateOf(null, neverEqualPolicy())
        override val isCoordinatesDependent: Boolean = true

        override fun DrawScope.drawBackdrop(
            density: Density,
            coordinates: LayoutCoordinates?,
            layerBlock: (GraphicsLayerScope.() -> Unit)?,
        ) {
            val from = source ?: return
            val to = coordinates ?: return
            if (!from.isAttached || !to.isAttached || layerBlock != null ||
                from.findRootCoordinates() !== to.findRootCoordinates()
            ) return
            val offset = from.localPositionOf(to, Offset.Zero)
            if (!offset.isSpecified || !offset.x.isFinite() || !offset.y.isFinite()) return
            val dimensions = Size(from.size.width.toFloat(), from.size.height.toFloat())
            counters.coordSample.incrementAndGet()
            withTransform({ translate(-offset.x, -offset.y) }) {
                witness(dimensions)
            }
        }
    }

    private data class Region(val left: Int, val top: Int, val width: Int, val height: Int)
    private data class Frame(val bitmap: Bitmap, val regions: Map<String, Region>)

    private fun traceRootFrames(prefix: String, realDraw: Boolean) {
        assertTrue(isLiquidGlassAvailable() && isLiquidRefractionSupported())
        val amount = mutableFloatStateOf(0f)
        val generation = mutableIntStateOf(0)
        val counters = Counters()
        compose.setContent {
            val view = LocalView.current
            DisposableEffect(view) {
                val listener = ViewTreeObserver.OnDrawListener { counters.rootDraw.incrementAndGet() }
                view.viewTreeObserver.addOnDrawListener(listener)
                onDispose {
                    if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnDrawListener(listener)
                }
            }
            // Match the supported production modifier path: composition observes the
            // changing value and supplies a fresh effect recipe. Reading only
            // inside the effect observer left both effects at zero in #839.
            val currentAmount = amount.floatValue
            key(generation.intValue) {
                val coordinate = remember { CoordinateSource(counters) }
                val canvas = rememberCanvasBackdrop {
                    counters.canvasSample.incrementAndGet()
                    witness(size)
                }
                Column(Modifier.width(320.dp).testTag(ROOT)) {
                    for ((tag, source) in listOf(CANVAS to canvas, COORDINATE to coordinate)) {
                        Box(Modifier.width(320.dp).height(32.dp), contentAlignment = Alignment.Center) {
                            if (tag == COORDINATE) {
                                Box(Modifier.matchParentSize().onGloballyPositioned { coordinate.source = it }
                                    .drawBehind { witness(size) })
                            }
                            Canvas(Modifier.matchParentSize()) { drawRect(Occluder) }
                            Box(
                                Modifier.width(32.dp).height(8.dp).testTag(tag)
                                    .drawPlainBackdrop(
                                        backdrop = source, shape = { CircleShape },
                                        effects = {
                                            val a = currentAmount.dp.toPx()
                                            val h = 3.dp.toPx()
                                            if (size.isSpecified) {
                                                if (a > 0) lens(h, a)
                                                val applied = AppliedEffect(h, a, renderEffect != null)
                                                if (tag == CANVAS) {
                                                    counters.canvasEffect.incrementAndGet()
                                                    counters.canvasApplied.set(applied)
                                                    if (a > 0) counters.canvasPositiveEffect.incrementAndGet()
                                                } else {
                                                    counters.coordEffect.incrementAndGet()
                                                    counters.coordApplied.set(applied)
                                                    if (a > 0) counters.coordPositiveEffect.incrementAndGet()
                                                }
                                            }
                                        },
                                    ),
                            )
                        }
                    }
                }
            }
        }
        val unit = with(compose.density) { 1.dp.toPx() }
        assertTrue(unit >= 2.5f)
        compose.onNodeWithTag(ROOT).assertIsDisplayed()
        if (realDraw) ShadowLooper.idleMainLooper()
        val baseline = captureRoot(prefix, "zero", counters)
        val initialCanvasApplied = counters.canvasApplied.get()
        val initialCoordinateApplied = counters.coordApplied.get()
        val frames = mutableListOf<Frame>()
        try {
            compose.runOnIdle { amount.floatValue = 5f }
            // In real surface mode, request one ordinary frame, then read
            // the rendered surface. No screenshot is discarded as warmup.
            if (realDraw) {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                ShadowLooper.idleMainLooper()
            }
            frames += captureRoot(prefix, "first-positive", counters)
            val firstCanvasEffect = counters.canvasPositiveEffect.get()
            val firstCoordinateEffect = counters.coordPositiveEffect.get()
            val firstCanvasApplied = counters.canvasApplied.get()
            val firstCoordinateApplied = counters.coordApplied.get()
            frames += captureRoot(prefix, "second-positive-same-state", counters)
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            if (realDraw) ShadowLooper.idleMainLooper()
            frames += captureRoot(prefix, "next-positive-frame", counters)
            // Startup with an already positive effect, matching the ordinary
            // enabled user setting rather than a Studio zero→positive toggle.
            compose.runOnIdle { generation.intValue++ }
            compose.waitForIdle()
            if (realDraw) ShadowLooper.idleMainLooper()
            frames += captureRoot(prefix, "initial-positive-new-composition", counters)

            val failures = mutableListOf<String>()
            val zeroRecipe = AppliedEffect(3f * unit, 0f, false)
            val positiveRecipe = AppliedEffect(3f * unit, 5f * unit, true)
            if (initialCanvasApplied != zeroRecipe || initialCoordinateApplied != zeroRecipe) {
                failures += "invalid zero recipe: canvas=$initialCanvasApplied coordinate=$initialCoordinateApplied"
            }
            if (firstCanvasApplied != positiveRecipe || firstCoordinateApplied != positiveRecipe) {
                failures += "first capture did not apply exact positive recipe: canvas=$firstCanvasApplied coordinate=$firstCoordinateApplied"
            }
            if (firstCanvasEffect <= 0 || firstCoordinateEffect <= 0) {
                failures += "first capture did not execute both positive effect recipes: canvas=$firstCanvasEffect coordinate=$firstCoordinateEffect"
            }
            for ((label, frame) in listOf(
                "first" to frames[0],
                "second" to frames[1],
                "next-frame" to frames[2],
                "initial-positive" to frames[3],
            )) {
                for (tag in listOf(CANVAS, COORDINATE)) {
                    val result = compare(baseline, frame, tag, unit)
                    println("HERO-FIRST-FRAME $prefix $label $tag $result")
                    if (!result.validZero) failures += "$tag invalid zero registration"
                    // Every captured positive frame must retain and refract its
                    // actual source. A later successful frame is not a waiver
                    // for the first root capture.
                    if (!result.warped) failures += "$label $tag did not genuinely warp retained source"
                }
            }
            if (realDraw && counters.rootDraw.get() <= 0) failures += "no actual root draw traversal was observed"
            println("HERO-FIRST-FRAME $prefix final counters ${counters.describe()}")
            assertTrue(failures.isEmpty(), failures.joinToString("; "))
        } finally {
            baseline.bitmap.recycle()
            frames.forEach { it.bitmap.recycle() }
        }
    }

    private fun captureRoot(prefix: String, label: String, counters: Counters): Frame {
        val root = compose.onNodeWithTag(ROOT)
        val bounds = root.fetchSemanticsNode().boundsInRoot
        val regions = listOf(CANVAS, COORDINATE).associateWith { tag ->
            val child = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            Region((child.left - bounds.left).roundToInt(), (child.top - bounds.top).roundToInt(),
                child.width.roundToInt(), child.height.roundToInt())
        }
        val before = counters.describe()
        // Exactly ONE root/window screenshot for both measured lens regions.
        val bitmap = root.captureToImage().asAndroidBitmap()
        println("HERO-FIRST-FRAME $prefix $label before=[$before] after=[${counters.describe()}] regions=$regions")
        saveEvidence("$prefix-$label", bitmap)
        return Frame(bitmap, regions)
    }

    private data class Difference(val validZero: Boolean, val retained: Boolean, val warped: Boolean,
        val changed: Int, val exposed: Int, val maximum: Int, val total: Int)

    private fun compare(before: Frame, after: Frame, tag: String, unit: Float): Difference {
        val a = before.regions.getValue(tag)
        val b = after.regions.getValue(tag)
        check(a.width == b.width && a.height == b.height)
        check(a.width == (32f * unit).roundToInt() && a.height == (8f * unit).roundToInt())
        fun pixel(frame: Frame, region: Region, x: Int, y: Int) =
            frame.bitmap.getPixel(region.left + x, region.top + y)
        val left = a.width / 2 - (4f * unit).toInt()
        val right = a.width / 2 + (4f * unit).toInt()
        val y = a.height / 2
        val blue = AndroidColor.rgb(0, 85, 224)
        val teal = AndroidColor.rgb(0, 156, 168)
        val occluder = AndroidColor.rgb(224, 0, 192)
        val validZero = rgbDelta(pixel(before, a, left, y), blue) <= 30 &&
            rgbDelta(pixel(before, a, right, y), teal) <= 30
        var changed = 0
        var exposed = 0
        var total = 0
        var maximum = 0
        for (py in unit.toInt() until b.height - unit.toInt()) {
            for (px in (4f * unit).toInt() until b.width - (4f * unit).toInt()) {
                val p = pixel(after, b, px, py)
                val d = rgbDelta(pixel(before, a, px, py), p)
                if (d > 24) changed++
                if (rgbDelta(p, occluder) < 30) exposed++
                total++
                maximum = maxOf(maximum, d)
            }
        }
        val retained = exposed == 0 &&
            rgbDelta(pixel(after, b, left, y), blue) <= 30 &&
            rgbDelta(pixel(after, b, right, y), teal) <= 30
        return Difference(validZero, retained, retained && changed >= (unit * unit).toInt(),
            changed, exposed, maximum, total)
    }

    private fun saveEvidence(frame: String, bitmap: Bitmap) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "home-hero-first-effect-frame-$frame.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private companion object {
        const val ROOT = "first-frame-root"
        const val CANVAS = "canvas"
        const val COORDINATE = "coordinate"
        val Occluder = Color(0xFFE000C0)

        fun rgbDelta(a: Int, b: Int): Int =
            abs(AndroidColor.red(a) - AndroidColor.red(b)) +
                abs(AndroidColor.green(a) - AndroidColor.green(b)) +
                abs(AndroidColor.blue(a) - AndroidColor.blue(b))

        fun DrawScope.witness(sourceSize: Size) {
            val center = sourceSize.height / 2f
            drawRect(Color(0xFF0055E0), size = sourceSize)
            drawRect(Color(0xFF009CA8), topLeft = Offset(sourceSize.width / 2f, 0f),
                size = Size(sourceSize.width / 2f, sourceSize.height))
            fun stripe(topDp: Float, bottomDp: Float, color: Color) {
                drawRect(color, topLeft = Offset(0f, center + topDp.dp.toPx()),
                    size = Size(sourceSize.width, (bottomDp - topDp).dp.toPx()))
            }
            stripe(-3.65f, -3.2f, Color(0xFFEDF216))
            stripe(-2.25f, -1.0f, Color(0xFFF4AE12))
            stripe(0.35f, 1.15f, Color(0xFFEDF216))
            stripe(2.1f, 3.05f, Color(0xFFF4AE12))
        }
    }
}
