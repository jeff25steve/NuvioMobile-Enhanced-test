package com.nuvio.app.features.home.components

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.RuntimeShader
import android.graphics.RenderEffect as AndroidRenderEffect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.lens
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidRefractionSupported
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Isolated diagnostic only; deliberately independent of any Home renderer
 * changes. The first sampled coordinate-dependent source has
 * repeatedly disappeared under refraction, while a later coordinate-independent
 * CanvasBackdrop rendered real displacement. Vary allocation/physical row/
 * capture order independently, then isolate coordinate flag and outer transform.
 * Do not interpret transparent source disappearance as optical success.
 * This research test reports coordinate-source failures; it is not an
 * application qualification gate or evidence that the actual hero is fixed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeHeroGlassCoordinateIsolationTest {
    @get:Rule val compose = createComposeRule()

    private enum class Mode { PROCEDURAL, CANVAS, BAKED_COORDINATE, BAKED_EXTERNAL, TRANSFORM_EXTERNAL }

    private data class Scenario(
        val name: String,
        val allocation: List<Mode>,
        val rows: List<Mode>,
        val captures: List<Mode>,
    )

    @Test
    fun coordinateAndCanvasSourcesAreIndependentOfAllocationRowAndCaptureOrder() {
        val p = listOf(Mode.PROCEDURAL, Mode.CANVAS)
        val c = p.reversed()
        runScenarios(listOf(
            Scenario("baseline", p, p, p),
            Scenario("capture-reversed", p, p, c),
            Scenario("row-reversed", p, c, p),
            Scenario("allocation-reversed", c, p, p),
            Scenario("all-reversed", c, c, c),
        ))
    }

    @Test
    fun coordinateFlagAndOuterTransformDoNotEraseTheSameMeasuredSource() {
        val modes = listOf(Mode.CANVAS, Mode.BAKED_COORDINATE, Mode.BAKED_EXTERNAL, Mode.TRANSFORM_EXTERNAL, Mode.PROCEDURAL)
        runScenarios(listOf(Scenario("coordinate-transform", modes, modes, modes)))
    }

    @Test
    fun independentAndroidCoordinateShaderPositiveControl() {
        val enabled = mutableStateOf(false)
        compose.setContent {
            val effect = remember {
                val shader = RuntimeShader(
                    "uniform shader content; uniform float shift; half4 main(float2 p) { return content.eval(p + float2(0, shift)); }"
                )
                shader.setFloatUniform("shift", 6f)
                AndroidRenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
            }
            Canvas(Modifier.width(32.dp).height(8.dp).graphicsLayer {
                renderEffect = if (enabled.value) effect else null
            }.testTag("native-coordinate-control")) {
                drawRect(Color(0xFFDC1414))
                drawRect(Color(0xFF1460DC), topLeft = Offset(0f, size.height / 2f),
                    size = Size(size.width, size.height / 2f))
            }
        }
        val node = compose.onNodeWithTag("native-coordinate-control")
        val before = node.captureToImage().asAndroidBitmap()
        compose.runOnIdle { enabled.value = true }
        val after = node.captureToImage().asAndroidBitmap()
        try {
            saveEvidence("native-control-before", before)
            saveEvidence("native-control-after", after)
            val x = before.width / 2
            val y = before.height / 2 - 6
            val a = before.getPixel(x, y)
            val b = after.getPixel(x, y)
            println("HERO-COORDINATE native control center=($x,$y) $a->$b")
            assertTrue(AndroidColor.red(a) > AndroidColor.blue(a) + 60)
            assertTrue(AndroidColor.blue(b) > AndroidColor.red(b) + 60)
        } finally { before.recycle(); after.recycle() }
    }

    private class Trace {
        private val entries = linkedSetOf<String>()
        fun add(value: String) { if (entries.size < 48) entries.add(value) }
        fun drain(): List<String> = entries.toList().also { entries.clear() }
    }

    private class PositionHolder {
        var source: LayoutCoordinates? by mutableStateOf(null, neverEqualPolicy())
        var target: LayoutCoordinates? by mutableStateOf(null, neverEqualPolicy())
    }

    private class ProbedBackdrop(
        private val delegate: Backdrop,
        private val trace: Trace,
    ) : Backdrop {
        override val isCoordinatesDependent: Boolean get() = delegate.isCoordinatesDependent

        override fun DrawScope.drawBackdrop(
            density: Density,
            coordinates: LayoutCoordinates?,
            layerBlock: (GraphicsLayerScope.() -> Unit)?,
        ) {
            val position = coordinates?.takeIf { it.isAttached }?.positionInRoot()
            trace.add("target flag=$isCoordinatesDependent present=${coordinates != null} attached=${coordinates?.isAttached} position=$position size=$size layer=${layerBlock != null}")
            with(delegate) { drawBackdrop(density, coordinates, layerBlock) }
        }
    }

    /**
     * The same explicit source geometry; no source GraphicsLayer. Only
     * the flag and use of an outer translation vary. The external form
     * uses actual target coordinates from its own modifier, not inferred dp.
     */
    private class MatchedBackdrop(
        private val holder: PositionHolder,
        override val isCoordinatesDependent: Boolean,
        private val useOuterTransform: Boolean,
        private val trace: Trace,
        private val drawWitness: DrawScope.(Size, Offset) -> Unit,
    ) : Backdrop {
        override fun DrawScope.drawBackdrop(
            density: Density,
            coordinates: LayoutCoordinates?,
            layerBlock: (GraphicsLayerScope.() -> Unit)?,
        ) {
            val source = holder.source
            val target = if (isCoordinatesDependent) coordinates else holder.target
            if (source == null || target == null || !source.isAttached || !target.isAttached ||
                layerBlock != null || source.findRootCoordinates() !== target.findRootCoordinates()
            ) {
                trace.add("matched missing/retired source=${source?.isAttached} target=${target?.isAttached}")
                return
            }
            val offset = source.localPositionOf(target, Offset.Zero)
            if (!offset.isSpecified || !offset.x.isFinite() || !offset.y.isFinite()) {
                trace.add("matched invalid source offset=$offset")
                return
            }
            val sourceSize = Size(source.size.width.toFloat(), source.size.height.toFloat())
            val outerTarget = holder.target
            val externalOffset = outerTarget?.takeIf { it.isAttached }?.let {
                source.localPositionOf(it, Offset.Zero)
            }
            trace.add("matched flag=$isCoordinatesDependent transform=$useOuterTransform source=$sourceSize target=${target.size} offset=$offset externalOffset=$externalOffset")
            val origin = Offset(-offset.x, -offset.y)
            if (useOuterTransform) {
                withTransform({ translate(origin.x, origin.y) }) { drawWitness(sourceSize, Offset.Zero) }
            } else {
                drawWitness(sourceSize, origin)
            }
        }
    }

    private fun runScenarios(scenarios: List<Scenario>) {
        assertTrue(isLiquidGlassAvailable() && isLiquidRefractionSupported())
        val scenarioIndex = mutableIntStateOf(0)
        val amount = mutableFloatStateOf(0f)
        val traces = scenarios.map { scenario -> scenario.allocation.associateWith { Trace() } }
        compose.setContent {
            val index = scenarioIndex.intValue
            val scenario = scenarios[index]
            key(index) {
                Box(Modifier.width(320.dp).height((scenario.rows.size * 36).dp)) {
                    // Modifier.offset selects physical row independently from
                    // composition/node creation order. The rows never overlap.
                    for (mode in scenario.allocation) key(mode) {
                        val trace = traces[index].getValue(mode)
                        val holder = remember { PositionHolder() }
                        val source: Backdrop = when (mode) {
                            Mode.CANVAS -> rememberCanvasBackdrop {
                                trace.add("direct Canvas sampled draw=$size")
                                witness(size, Offset.Zero)
                            }
                            else -> remember {
                                MatchedBackdrop(
                                    holder = holder,
                                    isCoordinatesDependent = mode == Mode.BAKED_COORDINATE || mode == Mode.PROCEDURAL,
                                    useOuterTransform = mode == Mode.TRANSFORM_EXTERNAL || mode == Mode.PROCEDURAL,
                                    trace = trace,
                                    drawWitness = { dimensions, origin -> witness(dimensions, origin) },
                                )
                            }
                        }
                        val probed = remember(source) { ProbedBackdrop(source, trace) }
                        Box(
                            Modifier.offset(y = (scenario.rows.indexOf(mode) * 36).dp)
                                .width(320.dp).height(32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            when (mode) {
                                Mode.CANVAS -> Unit
                                else -> Box(Modifier.matchParentSize()
                                    .onGloballyPositioned { holder.source = it }
                                    .drawBehind { witness(size, Offset.Zero) })
                            }
                            Canvas(Modifier.matchParentSize()) { drawRect(Occluder) }
                            Box(
                                Modifier.width(32.dp).height(8.dp).testTag(mode.name)
                                    .onGloballyPositioned { holder.target = it }
                                    .drawPlainBackdrop(
                                        backdrop = probed,
                                        shape = { CircleShape },
                                        effects = {
                                            val h = 3.dp.toPx()
                                            val a = amount.floatValue.dp.toPx()
                                            if (size.isSpecified && a > 0) lens(h, a)
                                            if (size.isSpecified) trace.add("scope size=$size density=$density H=$h A=$a effect=${renderEffect != null}")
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
        val failures = mutableListOf<String>()
        for ((index, scenario) in scenarios.withIndex()) {
            compose.runOnIdle {
                amount.floatValue = 0f
                scenarioIndex.intValue = index
            }
            scenario.allocation.forEach { compose.onNodeWithTag(it.name).assertIsDisplayed() }
            val before = captureFrames(scenario.name, "zero", scenario.captures)
            val zeroTrace = compose.runOnIdle { traces[index].mapValues { it.value.drain() } }
            compose.runOnIdle { amount.floatValue = 5f }
            val first = captureFrames(scenario.name, "first-positive", scenario.captures)
            val firstTrace = compose.runOnIdle { traces[index].mapValues { it.value.drain() } }
            // Sample unchanged positive state again in reverse order. A later
            // success is evidence of a transient, not a way to excuse a failed
            // first presented sample.
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            val repeated = captureFrames(scenario.name, "repeated-positive", scenario.captures.reversed())
            val repeatTrace = compose.runOnIdle { traces[index].mapValues { it.value.drain() } }
            try {
                for (mode in scenario.allocation) {
                    val zero = before.getValue(mode)
                    val positive = first.getValue(mode)
                    val repeat = repeated.getValue(mode)
                    val prefix = "${scenario.name}/$mode"
                    println("HERO-COORDINATE $prefix zero=${zeroTrace[mode]} first=${firstTrace[mode]} repeated=${repeatTrace[mode]}")
                    checkSourceAndEffect("$prefix first", zero, positive, unit, mode == Mode.CANVAS, failures)
                    checkSourceAndEffect("$prefix repeated", zero, repeat, unit, mode == Mode.CANVAS, failures)
                }
            } finally {
                before.values.forEach(Bitmap::recycle)
                first.values.forEach(Bitmap::recycle)
                repeated.values.forEach(Bitmap::recycle)
            }
        }
        // The diagnostic requires structurally correct zero-source witnesses
        // and actual Canvas-positive controls, not absence of the defect under
        // investigation. Every coordinate mode's outcome is logged and saved.
        assertTrue(failures.isEmpty(), failures.joinToString("; "))
    }

    private fun captureFrames(scenario: String, phase: String, order: List<Mode>): Map<Mode, Bitmap> =
        order.associateWith { mode ->
            compose.onNodeWithTag(mode.name).captureToImage().asAndroidBitmap().also {
                saveEvidence("$scenario-$mode-$phase", it)
            }
        }

    private fun checkSourceAndEffect(
        label: String,
        zero: Bitmap,
        positive: Bitmap,
        unit: Float,
        requirePositiveControl: Boolean,
        failures: MutableList<String>,
    ) {
        if (zero.width != positive.width || zero.height != positive.height ||
            zero.width != (32f * unit).toInt() || zero.height != (8f * unit).toInt()
        ) {
            failures += "$label unexpected measured dimensions"
            return
        }
        val expectedLeft = AndroidColor.rgb(0, 85, 224)
        val expected = AndroidColor.rgb(0, 156, 168)
        val occluder = AndroidColor.rgb(224, 0, 192)
        val x = zero.width / 2
        val y = zero.height / 2
        var changed = 0
        var exposed = 0
        var total = 0
        var maxDelta = 0
        for (py in unit.toInt() until positive.height - unit.toInt()) {
            for (px in (4f * unit).toInt() until positive.width - (4f * unit).toInt()) {
                val p = positive.getPixel(px, py)
                val d = rgbDelta(zero.getPixel(px, py), p)
                if (d > 24) changed++
                if (rgbDelta(p, occluder) < 30) exposed++
                maxDelta = maxOf(maxDelta, d)
                total++
            }
        }
        val leftX = x - (4f * unit).toInt()
        val rightX = x + (4f * unit).toInt()
        val validZero = rgbDelta(zero.getPixel(leftX, y), expectedLeft) <= 30 &&
            rgbDelta(zero.getPixel(rightX, y), expected) <= 30
        val validPositive = rgbDelta(positive.getPixel(leftX, y), expectedLeft) <= 30 &&
            rgbDelta(positive.getPixel(rightX, y), expected) <= 30 && exposed == 0
        val warped = validPositive && changed >= (unit * unit).toInt()
        println("HERO-COORDINATE $label center=${zero.getPixel(x,y)}->${positive.getPixel(x,y)} zero=$validZero retained=$validPositive warped=$warped changed=$changed/$total max=$maxDelta occluder=$exposed/$total")
        if (!validZero) failures += "$label zero source registration missing"
        if (requirePositiveControl && !warped) failures += "$label Canvas positive control did not retain and warp actual source"
    }

    /** Source-local witness. Baked origin and outer translation draw identical geometry. */
    private fun DrawScope.witness(sourceSize: Size, origin: Offset) {
        val center = origin.y + sourceSize.height / 2f
        drawRect(Color(0xFF0055E0), topLeft = origin, size = sourceSize)
        drawRect(Color(0xFF009CA8),
            topLeft = Offset(origin.x + sourceSize.width / 2f, origin.y),
            size = Size(sourceSize.width / 2f, sourceSize.height))
        fun stripe(topDp: Float, bottomDp: Float, color: Color) {
            drawRect(color, topLeft = Offset(origin.x, center + topDp.dp.toPx()),
                size = Size(sourceSize.width, (bottomDp - topDp).dp.toPx()))
        }
        stripe(-3.65f, -3.2f, Color(0xFFEDF216))
        stripe(-2.25f, -1.0f, Color(0xFFF4AE12))
        stripe(0.35f, 1.15f, Color(0xFFEDF216))
        stripe(2.1f, 3.05f, Color(0xFFF4AE12))
    }

    private fun rgbDelta(a: Int, b: Int): Int =
        abs(AndroidColor.red(a) - AndroidColor.red(b)) +
            abs(AndroidColor.green(a) - AndroidColor.green(b)) +
            abs(AndroidColor.blue(a) - AndroidColor.blue(b))

    private fun saveEvidence(frame: String, bitmap: Bitmap) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "home-hero-coordinate-isolation-$frame.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private companion object {
        val Occluder = Color(0xFFE000C0)
    }
}
