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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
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
 * Research only: simultaneous real-root comparison of existing effect-node
 * mutation vs a node keyed solely by the immutable optical recipe. Both
 * coordinate-dependent and independent sources remain mounted. Every first
 * capture is retained; an explicit visible marker requests a distinct
 * ordinary root draw, not a second capture of the same surface.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeHeroRecipeKeyedEffectResearchTest {
    private val compose = createComposeRule()

    // Pinned Robolectric 4.18.1 does not relayout an existing window when
    // enabling real drawing. Apply this outer rule before Compose launches
    // its Activity; the inner rule tears it down before settings are reset.
    private val renderMode = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                ShadowView.setUseRealViewAnimations(true)
                ShadowView.setUseRealDrawTraversals(true)
                try {
                    base.evaluate()
                } finally {
                    ShadowView.setUseRealDrawTraversals(false)
                    ShadowView.setUseRealViewAnimations(false)
                }
            }
        }
    }

    @get:Rule val rules: RuleChain = RuleChain.outerRule(renderMode).around(compose)

    @Test
    fun compareLiveAndRecipeKeyedNodesOnActualRootDraws() {
        traceRecipeTransitions()
    }

    private data class Recipe(val heightDp: Float, val amountDp: Float)
    private data class AppliedEffect(val heightPx: Float, val amountPx: Float, val hasRenderEffect: Boolean)
    private enum class Lane(val coordinate: Boolean, val keyed: Boolean) {
        CANVAS_LIVE(false, false), COORD_LIVE(true, false),
        CANVAS_KEYED(false, true), COORD_KEYED(true, true),
    }
    private data class Registration(val width: Int, val height: Int, val offsetX: Float, val offsetY: Float)
    private data class LaneState(val samples: Int, val effects: Int, val mounts: Int,
        val disposals: Int, val sourceMounts: Int, val sourceDisposals: Int,
        val applied: AppliedEffect?, val registration: Registration?)

    private class LaneCounters {
        val samples = AtomicInteger()
        val effects = AtomicInteger()
        val mounts = AtomicInteger()
        val disposals = AtomicInteger()
        val sourceMounts = AtomicInteger()
        val sourceDisposals = AtomicInteger()
        val applied = AtomicReference<AppliedEffect?>(null)
        val registration = AtomicReference<Registration?>(null)
        fun snapshot() = LaneState(samples.get(), effects.get(), mounts.get(), disposals.get(),
            sourceMounts.get(), sourceDisposals.get(), applied.get(), registration.get())
    }
    private class Counters {
        val rootDraw = AtomicInteger()
        val lanes = Lane.entries.associateWith { LaneCounters() }
        fun snapshot() = lanes.mapValues { it.value.snapshot() }
        fun describe() = "rootDraw=${rootDraw.get()} lanes=${snapshot()}"
    }

    private class CoordinateSource(private val counters: LaneCounters) : Backdrop {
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
            counters.samples.incrementAndGet()
            counters.registration.set(Registration(from.size.width, from.size.height, offset.x, offset.y))
            withTransform({ translate(-offset.x, -offset.y) }) {
                witness(dimensions)
            }
        }
    }

    private data class Region(val left: Int, val top: Int, val width: Int, val height: Int)
    private data class Frame(val bitmap: Bitmap, val regions: Map<String, Region>)

    private data class Captured(val frame: Frame, val draws: Int, val lanes: Map<Lane, LaneState>)

    private fun traceRecipeTransitions() {
        val prefix = "recipe-keyed-real-surface"
        assertTrue(isLiquidGlassAvailable() && isLiquidRefractionSupported())
        val recipe = mutableStateOf(Recipe(3f, 0f))
        // Explicit fresh oracle control only. Normal keyed lane identity
        // changes solely with its optical recipe, never with the marker.
        val oracleEpoch = mutableIntStateOf(0)
        val marker = mutableIntStateOf(0)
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
            // Read in composition, matching the actual recipe update path.
            val currentRecipe = recipe.value
            val epoch = oracleEpoch.intValue
            Column(Modifier.width(320.dp).testTag(ROOT).drawWithContent {
                drawContent()
                val color = when (marker.intValue) {
                    0 -> Color.Red
                    1 -> Color.Green
                    else -> Color.Blue
                }
                drawRect(color, size = Size(6f, 6f))
            }) {
                for (lane in Lane.entries) key(lane) {
                    val count = counters.lanes.getValue(lane)
                    // Source ownership stays outside the recipe-keyed node.
                    val coordinate = remember { CoordinateSource(count) }
                    val canvas = rememberCanvasBackdrop {
                        count.samples.incrementAndGet()
                        count.registration.set(Registration(size.width.roundToInt(), size.height.roundToInt(), 0f, 0f))
                        witness(size)
                    }
                    val source: Backdrop = if (lane.coordinate) coordinate else canvas
                    DisposableEffect(source) {
                        count.sourceMounts.incrementAndGet()
                        onDispose { count.sourceDisposals.incrementAndGet() }
                    }
                    Box(Modifier.width(320.dp).height(32.dp), contentAlignment = Alignment.Center) {
                        if (lane.coordinate) {
                            Box(Modifier.matchParentSize().onGloballyPositioned { coordinate.source = it }
                                .drawBehind { witness(size) })
                        }
                        Canvas(Modifier.matchParentSize()) { drawRect(Occluder) }
                        key(if (lane.keyed) currentRecipe else null, epoch) {
                            DisposableEffect(Unit) {
                                count.mounts.incrementAndGet()
                                onDispose { count.disposals.incrementAndGet() }
                            }
                            Box(
                                Modifier.width(32.dp).height(8.dp).testTag(lane.name)
                                    .drawPlainBackdrop(
                                        backdrop = source, shape = { CircleShape },
                                        effects = {
                                            val a = currentRecipe.amountDp.dp.toPx()
                                            val h = currentRecipe.heightDp.dp.toPx()
                                            if (size.isSpecified) {
                                                if (a > 0) lens(h, a)
                                                count.effects.incrementAndGet()
                                                count.applied.set(AppliedEffect(h, a, renderEffect != null))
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
        ShadowLooper.idleMainLooper()
        val all = mutableListOf<Captured>()
        fun store(label: String): Captured =
            Captured(captureRoot(prefix, label, counters), counters.rootDraw.get(), counters.snapshot())
                .also { all += it }
        fun ordinaryFrame() {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            ShadowLooper.idleMainLooper()
        }
        val failures = mutableListOf<String>()
        try {
            val zero = store("fresh-zero")
            val zeroRecipe = AppliedEffect(3f * unit, 0f, false)
            for (lane in Lane.entries) {
                val state = zero.lanes.getValue(lane)
                if (state.applied != zeroRecipe || state.mounts != 1 || state.disposals != 0 ||
                    state.sourceMounts != 1 || state.sourceDisposals != 0 || state.registration == null ||
                    !compare(zero.frame, zero.frame, lane.name, unit).validZero
                ) failures += "$lane invalid genuinely mounted zero control: $state"
            }
            if (zero.frame.bitmap.getPixel(2, 2) != AndroidColor.RED) failures += "missing initial red marker"

            fun verifyTransition(from: Captured, target: Recipe, colorIndex: Int, markerColor: Int): Captured {
                val name = "H${target.heightDp}-A${target.amountDp}"
                compose.runOnIdle { recipe.value = target }
                ordinaryFrame()
                // Preserve the very first actual surface sample before asking
                // for any additional traversal, even if it is entirely lost.
                val first = store("$name-first")
                val beforeIndependent = counters.rootDraw.get()
                compose.runOnIdle { marker.intValue = colorIndex }
                ordinaryFrame()
                val independent = store("$name-independent-draw")
                // Fresh same-source exact recipe oracle. Source objects and
                // geometry stay mounted; reset only the two lens-node variants.
                compose.runOnIdle { oracleEpoch.intValue++ }
                ordinaryFrame()
                val fresh = store("$name-fresh-oracle")
                val wanted = AppliedEffect(target.heightDp * unit, target.amountDp * unit, true)
                if (first.draws <= from.draws || independent.draws <= beforeIndependent || fresh.draws <= independent.draws) {
                    failures += "$name missing actual separate traversals from=${from.draws} first=${first.draws} beforeIndependent=$beforeIndependent independent=${independent.draws} fresh=${fresh.draws}"
                }
                if (first.frame.bitmap.getPixel(2, 2) != from.frame.bitmap.getPixel(2, 2) ||
                    independent.frame.bitmap.getPixel(2, 2) != markerColor ||
                    fresh.frame.bitmap.getPixel(2, 2) != markerColor
                ) failures += "$name independent visible marker witness failed"
                for (lane in Lane.entries) {
                    val prior = from.lanes.getValue(lane)
                    val applied = first.lanes.getValue(lane)
                    val redraw = independent.lanes.getValue(lane)
                    val oracle = fresh.lanes.getValue(lane)
                    val expectedRemount = if (lane.keyed) 1 else 0
                    if (applied.applied != wanted || redraw.applied != wanted || oracle.applied != wanted ||
                        applied.effects <= prior.effects || oracle.effects <= redraw.effects
                    ) failures += "$name/$lane exact effect recipe did not run"
                    if (applied.mounts != prior.mounts + expectedRemount ||
                        applied.disposals != prior.disposals + expectedRemount ||
                        redraw.mounts != applied.mounts || redraw.disposals != applied.disposals ||
                        oracle.mounts != redraw.mounts + 1 || oracle.disposals != redraw.disposals + 1
                    ) failures += "$name/$lane node identity changed outside exact recipe/oracle key"

                    if (listOf(applied, redraw, oracle).any {
                            it.sourceMounts != prior.sourceMounts || it.sourceDisposals != prior.sourceDisposals ||
                                it.registration != prior.registration
                        }) failures += "$name/$lane source mount or physical registration changed"
                    val reference = compare(zero.frame, fresh.frame, lane.name, unit)
                    val distinct = regionDifference(from.frame, fresh.frame, lane.name, unit)
                    if (!reference.validZero || !reference.warped || distinct == 0) {
                        failures += "$name/$lane invalid or indistinguishable fresh oracle: $reference distinct=$distinct"
                    }
                    for ((label, sample) in listOf("first" to first, "independent-draw" to independent)) {
                        val actual = compare(zero.frame, sample.frame, lane.name, unit)
                        val fromFresh = regionDifference(sample.frame, fresh.frame, lane.name, unit)
                        println("HERO-RECIPE-KEYED $name $label $lane actual=$actual differentFromFresh=$fromFresh freshRecipeDifference=$distinct state=${sample.lanes.getValue(lane)}")
                        // Do not excuse the first bad output with a later good
                        // draw. Both actual modes are evaluated against the
                        // same-source fresh optical oracle, even on research red.
                        if (!actual.warped || fromFresh != 0) {
                            failures += "$name/$lane/$label did not retain and match the fresh optical source"
                        }
                    }
                }
                return fresh
            }

            val positive = verifyTransition(zero, Recipe(3f, 5f), 1, AndroidColor.GREEN)
            verifyTransition(positive, Recipe(3f, 8f), 2, AndroidColor.BLUE)
            println("HERO-RECIPE-KEYED final ${counters.describe()}")
            assertTrue(failures.isEmpty(), failures.joinToString("; "))
        } finally {
            all.forEach { it.frame.bitmap.recycle() }
        }
    }

    private fun regionDifference(first: Frame, second: Frame, tag: String, unit: Float): Int {
        val a = first.regions.getValue(tag)
        val b = second.regions.getValue(tag)
        check(a.width == b.width && a.height == b.height)
        var changed = 0
        for (y in unit.toInt() until a.height - unit.toInt()) {
            for (x in (4f * unit).toInt() until a.width - (4f * unit).toInt()) {
                if (first.bitmap.getPixel(a.left + x, a.top + y) != second.bitmap.getPixel(b.left + x, b.top + y)) changed++
            }
        }
        return changed
    }

    private fun captureRoot(prefix: String, label: String, counters: Counters): Frame {
        val root = compose.onNodeWithTag(ROOT)
        val bounds = root.fetchSemanticsNode().boundsInRoot
        val regions = Lane.entries.map { it.name }.associateWith { tag ->
            val child = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            Region((child.left - bounds.left).roundToInt(), (child.top - bounds.top).roundToInt(),
                child.width.roundToInt(), child.height.roundToInt())
        }
        val before = counters.describe()
        // Exactly ONE root/window screenshot for both measured lens regions.
        val bitmap = root.captureToImage().asAndroidBitmap()
        println("HERO-RECIPE-KEYED $prefix $label before=[$before] after=[${counters.describe()}] regions=$regions")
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
        File(dir, "home-hero-recipe-keyed-$frame.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private companion object {
        const val ROOT = "first-frame-root"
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
