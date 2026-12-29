package com.nuvio.app.features.home.components

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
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
 * Isolation for actual failed hero optical qualification. These direct pinned
 * Kyant and manual graphics-layer controls diagnose which render boundary
 * breaks. A pass here does not replace the real hero's strict optical test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeHeroGlassLayerIsolationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun directKyantSourcesAndNestedGraphicsLayerRenderTheirActualChildPixels() {
        assertTrue(isLiquidGlassAvailable() && isLiquidRefractionSupported())
        val amount = mutableFloatStateOf(0f)
        // Bounded synthetic diagnostics only: not Compose state, no production instrumentation.
        val measured = Array(2) { linkedSetOf<ScopeSample>() }
        compose.setContent {
            Column {
                val procedural = rememberHeroIndicatorProceduralBackdrop { sourceSize -> witnessStripes(sourceSize) }
                val canvasBackdrop = rememberCanvasBackdrop { witnessStripes() }
                val manualLayer = rememberGraphicsLayer()
                val vectorLayer = rememberGraphicsLayer()
                val manualShift = remember {
                    val shader = RuntimeShader(
                        "uniform shader content; uniform float shift; half4 main(float2 p) { return content.eval(p + float2(0, shift)); }"
                    )
                    shader.setFloatUniform("shift", 6f)
                    AndroidRenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
                }
                val vectorShift = remember {
                    // Same numeric overloads used by pinned Kyant lens: scalar,
                    // two-component setter and float-array setter. All six
                    // '1' inputs plus zero scalar are needed to cross the
                    // registered boundary from the specific witness pixel.
                    val shader = RuntimeShader(
                        "uniform shader content; uniform float2 size; uniform float4 cornerRadii; uniform float depth; half4 main(float2 p) { float shift = size.x + size.y + cornerRadii.x + cornerRadii.y + cornerRadii.z + cornerRadii.w + depth; return content.eval(p + float2(0, shift)); }"
                    )
                    shader.setFloatUniform("size", 1f, 1f)
                    shader.setFloatUniform("cornerRadii", floatArrayOf(1f, 1f, 1f, 1f))
                    shader.setFloatUniform("depth", 0f)
                    AndroidRenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
                }
                // The hero now draws its local source analytically, without
                // a second recorded GraphicsLayer. Actual prior custom and
                // upstream recorded-source disappearance was diagnostic
                // evidence, not successful optical distortion.
                for (index in 0..1) {
                    val source: Backdrop = if (index == 0) procedural else canvasBackdrop
                    Box(Modifier.width(320.dp).height(32.dp), contentAlignment = Alignment.Center) {
                        // A contrasting occluder makes a successful zero-amount
                        // sample prove the recorded backdrop, not the underlying
                        // original source showing through a transparent surface.
                        if (index == 0) {
                            Box(Modifier.matchParentSize().heroIndicatorProceduralSource(procedural))
                        }
                        Canvas(Modifier.matchParentSize()) { drawRect(Occluder) }
                        Box(
                            Modifier.width(32.dp).height(8.dp).testTag(tags[index])
                                .drawPlainBackdrop(
                                    backdrop = source,
                                    shape = { CircleShape },
                                    effects = {
                                        val h = 3.dp.toPx()
                                        val a = amount.floatValue.dp.toPx()
                                        if (size.isSpecified) {
                                            val cornerShape = shape as? CornerBasedShape
                                            val radius = cornerShape?.topStart?.toPx(size, this)
                                            // Deliberately use the pinned library directly;
                                            // no Nuvio material/film/parameter clamp here.
                                            if (a > 0) lens(refractionHeight = h, refractionAmount = a)
                                            val sample = ScopeSample(size.width, size.height, density, radius, h, a,
                                                renderEffect != null)
                                            if (measured[index].size < 16) measured[index].add(sample)
                                        }
                                    },
                                ),
                        )
                    }
                }
                // Independent direct recorded GraphicsLayer uses the same
                // capture, nested clipped Offscreen layer and raw shader
                // coordinates, rather than modifier-level RenderEffect only.
                for (index in 2..3) {
                    val actualLayer = if (index == 2) manualLayer else vectorLayer
                    val effect = if (index == 2) manualShift else vectorShift
                    Box(Modifier.width(320.dp).height(32.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.matchParentSize()) { drawRect(Occluder) }
                        Canvas(Modifier.width(32.dp).height(8.dp)
                            .graphicsLayer {
                                clip = true
                                shape = CircleShape
                                compositingStrategy = CompositingStrategy.Offscreen
                            }.testTag(tags[index])) {
                            actualLayer.record {
                                drawRect(Color(0xFFDC1414))
                                drawRect(Color(0xFF1460DC), topLeft = Offset(0f, size.height / 2f),
                                    size = Size(size.width, size.height / 2f))
                            }
                            actualLayer.renderEffect = if (amount.floatValue > 0f) effect else null
                            drawLayer(actualLayer)
                        }
                    }
                }
            }
        }
        val unit = with(compose.density) { 1.dp.toPx() }
        assertTrue(unit >= 2.5f)
        tags.forEach { compose.onNodeWithTag(it).assertIsDisplayed() }
        val before = tags.map { compose.onNodeWithTag(it).captureToImage().asAndroidBitmap() }
        compose.runOnIdle { amount.floatValue = 5f }
        val after = tags.map { compose.onNodeWithTag(it).captureToImage().asAndroidBitmap() }
        try {
            val violations = mutableListOf<String>()
            for (index in tags.indices) {
                val tag = tags[index]
                val a = before[index]
                val b = after[index]
                saveEvidence("$tag-before", a)
                saveEvidence("$tag-after", b)
                val difference = compareInterior(a, b, unit)
                val x = a.width / 2
                val y = if (index >= 2) a.height / 2 - 6 else a.height / 2
                val sourcePixel = a.getPixel(x, y)
                val effectPixel = b.getPixel(x, y)
                println("HERO-LAYER-ISOLATION $tag size=${a.width}x${a.height} density=$unit source=($x,$y):$sourcePixel -> $effectPixel $difference")
                if (index < 2) {
                    val scopeEvidence = compose.runOnIdle { measured[index].toList() }
                    println("HERO-LAYER-ISOLATION $tag actual scope=$scopeEvidence")
                    for (expectedAmount in listOf(0f, 5f)) {
                        if (scopeEvidence.none { it.matches(unit, expectedAmount) }) {
                            violations += "$tag did not measure actual expected 32x8dp radius4 H3 A$expectedAmount; $scopeEvidence"
                        }
                    }
                    val expectedBlue = AndroidColor.rgb(0, 85, 224)
                    if (rgbDelta(sourcePixel, expectedBlue) > 30)
                        violations += "$tag did not reveal the known recorded blue source behind the occluder"
                    if (rgbDelta(effectPixel, expectedBlue) > 30)
                        violations += "$tag positive shader did not retain the actual central blue source"
                    // The strongest false positive would expose the underlying
                    // magenta occluder wherever the shader loses its source.
                    // Exclude the rounded ends and thin rim, and reject it.
                    val occluder = AndroidColor.rgb(224, 0, 192)
                    var exposed = 0
                    for (py in unit.toInt() until b.height - unit.toInt()) {
                        for (px in (4f * unit).toInt() until b.width - (4f * unit).toInt()) {
                            if (rgbDelta(b.getPixel(px, py), occluder) < 30) exposed++
                        }
                    }
                    println("HERO-LAYER-ISOLATION $tag positive occluder-like interior pixels=$exposed")
                    if (exposed > 0) violations += "$tag lost actual sampled source under the effect"
                } else {
                    if (AndroidColor.red(sourcePixel) <= AndroidColor.blue(sourcePixel) + 60)
                        violations += "$tag zero did not show known red source"
                    if (AndroidColor.blue(effectPixel) <= AndroidColor.red(effectPixel) + 60)
                        violations += "$tag uniform displacement did not cross known source boundary"
                }
                if (difference.first < (unit * unit).toInt())
                    violations += "$tag no meaningful >24 RGB interior displacement: $difference"
            }
            // All sources, controls and PNGs are recorded independently before
            // any result can fail the test and suppress the remaining evidence.
            assertTrue(violations.isEmpty(), violations.joinToString("; "))
        } finally {
            before.forEach(Bitmap::recycle)
            after.forEach(Bitmap::recycle)
        }
    }

    private data class ScopeSample(
        val width: Float,
        val height: Float,
        val density: Float,
        val radius: Float?,
        val refractionHeight: Float,
        val refractionAmount: Float,
        val hasRenderEffect: Boolean,
    ) {
        fun matches(unit: Float, expectedAmountDp: Float): Boolean =
            abs(width - 32f * unit) < 0.1f &&
                abs(height - 8f * unit) < 0.1f &&
                abs(density - unit) < 0.1f &&
                radius != null && abs(radius - 4f * unit) < 0.1f &&
                abs(refractionHeight - 3f * unit) < 0.1f &&
                abs(refractionAmount - expectedAmountDp * unit) < 0.1f &&
                hasRenderEffect == (expectedAmountDp > 0f)
    }

    private fun DrawScope.witnessStripes(sourceSize: Size = size) {
        val center = sourceSize.height / 2f
        drawRect(Color(0xFF0055E0), size = sourceSize)
        fun stripe(topDp: Float, bottomDp: Float, color: Color) {
            drawRect(color, topLeft = Offset(0f, center + topDp.dp.toPx()),
                size = Size(sourceSize.width, (bottomDp - topDp).dp.toPx()))
        }
        stripe(-3.65f, -3.2f, Color(0xFFEDF216))
        stripe(-2.25f, -1.0f, Color(0xFFF4AE12))
        stripe(0.35f, 1.15f, Color(0xFFEDF216))
        stripe(2.1f, 3.05f, Color(0xFFF4AE12))
    }

    private fun compareInterior(a: Bitmap, b: Bitmap, unit: Float): Triple<Int, Int, Int> {
        assertTrue(a.width == b.width && a.height == b.height)
        var changed = 0
        var total = 0
        var maximum = 0
        for (y in unit.toInt() until b.height - unit.toInt()) {
            for (x in (4f * unit).toInt() until b.width - (4f * unit).toInt()) {
                val delta = rgbDelta(a.getPixel(x, y), b.getPixel(x, y))
                maximum = maxOf(maximum, delta)
                if (delta > 24) changed++
                total++
            }
        }
        return Triple(changed, total, maximum)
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
        File(dir, "home-hero-layer-isolation-$frame.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private companion object {
        val tags = listOf("hero-procedural", "kyant-canvas", "manual-layer", "manual-vector-array-layer")
        val Occluder = Color(0xFFE000C0)
    }
}
