package com.nuvio.app.features.home.components

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.RuntimeShader
import android.graphics.RenderEffect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.glass.LiquidGlassMaterial
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceOverrides
import com.nuvio.app.core.ui.glass.LocalLiquidGlassPreviewOverrides
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidRefractionSupported
import java.io.File
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Deterministic production-indicator frame samples over a real recorded Backdrop.
 * API 35 is intentional: SDK 26–34 Robolectric native Skia cannot compile
 * RuntimeShader child .eval() (upstream #9691). This is renderer evidence,
 * not a physical-device performance measurement.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeHeroGlassRendererEvidenceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "en-rUS-w390dp-h844dp-xxhdpi")
    fun realLensChangesRecordedPixelsAndFollowsTheSamePagerFrame() {
        // Fail closed on an unsupported runtime instead of accepting a solid fallback.
        assertTrue(isLiquidGlassAvailable() && isLiquidRefractionSupported())
        RuntimeShader("uniform shader content; half4 main(float2 p) { return content.eval(p); }")
        val page = mutableIntStateOf(1)
        val settled = mutableIntStateOf(1)
        val offset = mutableFloatStateOf(0f)
        val refraction = mutableFloatStateOf(0f)
        val refractionHeight = mutableFloatStateOf(3f)
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val backdrop = rememberLayerBackdrop()
                CompositionLocalProvider(
                    LocalLiquidGlassPreviewOverrides provides LiquidGlassSurfaceOverrides(
                        enabled = true, material = LiquidGlassMaterial.CLEAR,
                        cornerRadiusPercent = 50f, tintOpacity = 0.08f,
                        refractionHeightDp = refractionHeight.floatValue, refractionAmountDp = refraction.floatValue,
                        withVibrancy = false, withHighlight = false, withShadow = false,
                    )
                ) {
                    Box(
                        Modifier.width(320.dp).height(96.dp).testTag(FIXTURE),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(Modifier.matchParentSize().layerBackdrop(backdrop)) {
                            // The real 8dp pill's refraction is concentrated in its
                            // rounded shoulders. On an mdpi 3dp checker most interior
                            // samples land on the same tile even after subpixel shifts.
                            // Use registered asymmetric stripes on a realistic phone
                            // density so the default 3dp/5dp lens has an actual color
                            // boundary to displace, without amplifying the lens itself.
                            val center = size.height / 2f
                            drawRect(Color(0xFF0055E0))
                            fun stripe(topDp: Float, bottomDp: Float, color: Color) {
                                drawRect(
                                    color = color,
                                    topLeft = Offset(0f, center + topDp.dp.toPx()),
                                    size = Size(size.width, (bottomDp - topDp).dp.toPx()),
                                )
                            }
                            stripe(-3.65f, -3.2f, Color(0xFFEDF216))
                            stripe(-2.25f, -1.0f, Color(0xFFF4AE12))
                            stripe(0.35f, 1.15f, Color(0xFFEDF216))
                            stripe(2.1f, 3.05f, Color(0xFFF4AE12))
                        }
                        // Captured stripes are covered by a distinct color.
                        // A transparent/retired backdrop must never pass the
                        // optical comparison merely by revealing this occluder.
                        Canvas(Modifier.matchParentSize()) { drawRect(OpticalOccluder) }
                        AccessibleHeroPageIndicator(
                            itemCount = 4, selectedIndex = settled.intValue,
                            currentPage = { page.intValue }, currentOffset = { offset.floatValue },
                            contentLabel = "Featured items", positionLabel = "Page ${settled.intValue + 1} of 4",
                            previousLabel = "Previous", nextLabel = "Next",
                            onSelect = {}, backdrop = backdrop, previewGlass = true,
                            modifier = Modifier.testTag(INDICATOR),
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag(INDICATOR).assertIsDisplayed()

        val densityUnit = with(compose.density) { 1.dp.toPx() }
        assertTrue(densityUnit >= 2.5f, "actual realistic phone-density shoulder samples required")
        val withoutRefraction = captureIndicator()
        compose.runOnIdle { refraction.floatValue = 5f }
        val start = captureIndicator()
        // Also qualify the actual editor maxima, with a matching zero-amount
        // frame for that height. Neither max nor a motion frame can excuse
        // failure of the normal-size default refraction geometry.
        compose.runOnIdle {
            refractionHeight.floatValue = 4f
            refraction.floatValue = 0f
        }
        val maxHeightZero = captureIndicator()
        compose.runOnIdle { refraction.floatValue = 8f }
        val maxHeightAmount = captureIndicator()
        try {
            // Same source, geometry, material, shape, tint and settled frame.
            // Only refraction amount changed, so interior pixel differences are
            // evidence of actual optical rendering, not just another tint.
            // Persist both frames before asserting, including a failed run.
            saveEvidence("refraction-zero", withoutRefraction)
            saveEvidence("start", start)
            saveEvidence("refraction-max-height-zero", maxHeightZero)
            saveEvidence("refraction-max-height-amount", maxHeightAmount)
            val opticalDiff = changedLensInterior(withoutRefraction, start, 1, 0f)
            val maxDiff = changedLensInterior(maxHeightZero, maxHeightAmount, 1, 0f)
            println("HERO-OPTICS 4/0->4/8 refraction changed=${maxDiff.changed} / ${maxDiff.total}; max RGB delta=${maxDiff.maximum}; ${maxDiff.sampleBounds}; max at ${maxDiff.maximumAt}")
            println("HERO-OPTICS 0->5 refraction changed=${opticalDiff.changed} / ${opticalDiff.total}; max RGB delta=${opticalDiff.maximum}; ${opticalDiff.sampleBounds}; max at ${opticalDiff.maximumAt}")
            // A positive RenderEffect must keep actual source pixels,
            // not erase the layer and expose the occluder below it.
            for ((label, frame) in listOf(
                "default zero" to withoutRefraction,
                "default positive" to start,
                "max zero" to maxHeightZero,
                "max positive" to maxHeightAmount,
            )) {
                assertOpticalSourceRetained(frame, page = 1, offset = 0f, label = label)
            }
            val minimumChanged = (densityUnit * densityUnit).toInt().coerceAtLeast(1)
            assertTrue(opticalDiff.changed >= minimumChanged,
                "enabling the actual default refraction geometry must visibly change recorded lens pixels: $opticalDiff")
            assertTrue(maxDiff.changed >= minimumChanged,
                "the actual bounded editor maximum must visibly change recorded lens pixels: $maxDiff")
            compose.runOnIdle {
                refractionHeight.floatValue = 3f
                refraction.floatValue = 5f
                offset.floatValue = 0.5f
            }
            val middle = captureIndicator()
            try {
                saveEvidence("middle", middle)
                assertOpticalSourceRetained(middle, page = 1, offset = 0.5f, label = "middle")
                assertTrue(changedLensInterior(start, middle, 1, 0.5f).changed > 0,
                    "the same fractional pager frame must move real lens pixels")
                compose.runOnIdle {
                    page.intValue = 2
                    offset.floatValue = 0f
                    settled.intValue = 2
                }
                val end = captureIndicator()
                try {
                    saveEvidence("end", end)
                    assertOpticalSourceRetained(end, page = 2, offset = 0f, label = "end")
                    assertTrue(changedLensInterior(middle, end, 2, 0f).changed > 0,
                        "the settled target lens must differ from the fractional frame")
                } finally { end.recycle() }
            } finally { middle.recycle() }
        } finally {
            withoutRefraction.recycle()
            start.recycle()
            maxHeightZero.recycle()
            maxHeightAmount.recycle()
        }
    }

    @Test
    fun darkAndLightBackdropKeepNeutralDotsAndSelectedLensLegible() {
        assertTrue(isLiquidGlassAvailable() && isLiquidRefractionSupported())
        val dark = mutableStateOf(true)
        val enabled = mutableStateOf(true)
        compose.setContent {
            MaterialTheme(colorScheme = if (dark.value) darkColorScheme() else lightColorScheme()) {
                val backdrop = rememberLayerBackdrop()
                CompositionLocalProvider(
                    LocalLiquidGlassPreviewOverrides provides LiquidGlassSurfaceOverrides(
                        enabled = enabled.value, material = LiquidGlassMaterial.LIQUID,
                    ),
                ) {
                    Box(Modifier.width(320.dp).height(96.dp).testTag(FIXTURE), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.matchParentSize().layerBackdrop(backdrop)) {
                            val tile = 3.dp.toPx()
                            val colors = if (dark.value) listOf(Color(0xFF101018), Color(0xFF242430))
                                else listOf(Color(0xFFDDE0E5), Color(0xFFF5F7FA))
                            for (y in 0 until (size.height / tile).toInt() + 1) {
                                for (x in 0 until (size.width / tile).toInt() + 1) {
                                    drawRect(colors[(x + y) % 2], Offset(x * tile, y * tile), Size(tile, tile))
                                }
                            }
                        }
                        AccessibleHeroPageIndicator(
                            itemCount = 4, selectedIndex = 1, currentPage = { 1 }, currentOffset = { 0f },
                            contentLabel = "Featured items", positionLabel = "Page 2 of 4",
                            previousLabel = "Previous", nextLabel = "Next", onSelect = {},
                            backdrop = backdrop, previewGlass = true, modifier = Modifier.testTag(INDICATOR),
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag(INDICATOR).assertIsDisplayed()
        for (isDark in listOf(true, false)) for (glassEnabled in listOf(true, false)) {
            compose.runOnIdle {
                dark.value = isDark
                enabled.value = glassEnabled
            }
            val bitmap = captureIndicator()
            try {
                val unit = with(compose.density) { 1.dp.toPx() }
                val lens = checkNotNull(heroIndicatorLensGeometry(4, 1, 0f, bitmap.width.toFloat(), unit, false))
                val neutralXs = mutableListOf<Float>()
                forEachHeroIndicatorDot(4, 1, 0f, bitmap.width.toFloat(), unit, false) { index, left, right, _ ->
                    if (index != 1) neutralXs.add((left + right) / 2f)
                }
                check(neutralXs.size == 3)
                val neutralX = neutralXs.first()
                val centerY = bitmap.height / 2f
                val selectedX = (lens.left + lens.right) / 2f
                val selectedLuma = averageLuma(bitmap, selectedX, centerY, unit * 0.6f)
                val neutralLuma = averageLuma(bitmap, neutralX, centerY, unit * 0.6f)
                val backgroundLuma = averageLuma(bitmap, neutralX, centerY + 6f * unit, unit * 0.6f)
                val rimLuma = averageLuma(bitmap, selectedX, centerY - 3.4f * unit, unit * 0.35f)
                val polarity = if (isDark) 1f else -1f
                val theme = if (isDark) "dark" else "light"
                val material = if (glassEnabled) "optics" else "solid"
                saveEvidence("$theme-$material", bitmap)
                println("HERO-OPTICS $theme/$material luma selected=$selectedLuma neutral=$neutralLuma source=$backgroundLuma rim=$rimLuma")
                // The checker has deliberately small within-theme variation;
                // we require visual ordering, not exact GPU colors or a WCAG claim.
                assertTrue((neutralLuma - backgroundLuma) * polarity > 4f, "neutral dot must remain visible")
                assertTrue((selectedLuma - neutralLuma) * polarity > 2f, "selected lens must stand above neutral dot")
                assertTrue((rimLuma - backgroundLuma) * polarity > 2f, "selected top rim must remain visible")
                // Actual nontext contrast of every inactive core against the
                // same checker source phase, not arbitrary neighboring art.
                // This is a fixed synthetic theme test, not a real-media WCAG claim.
                val py = centerY.toInt()
                val sourceY = (centerY + 6f * unit).toInt()
                val sx = selectedX.toInt()
                val selectedPixel = bitmap.getPixel(sx, py)
                val selectedSource = bitmap.getPixel(sx, sourceY)
                val selectedContrast = nonTextContrastRatio(selectedPixel, selectedSource)
                val neutralContrast = neutralXs.map { x ->
                    val px = x.toInt()
                    nonTextContrastRatio(bitmap.getPixel(px, py), bitmap.getPixel(px, sourceY))
                }
                println("HERO-OPTICS $theme/$material paired core contrast selected=$selectedContrast neutral=$neutralContrast")
                assertTrue(selectedContrast >= 3.0, "selected core must have 3:1 contrast on this synthetic source")
                assertTrue(neutralContrast.all { it >= 3.0 }, "every neutral core must have 3:1 contrast on this synthetic source")
                // Compare selected and neutral cores only when the samples
                // have the identical background tile. The two checker shades
                // otherwise bias optical ordering by source color.
                val sameSourceNeutralXs = neutralXs.filter { x ->
                    bitmap.getPixel(x.toInt(), sourceY) == selectedSource
                }
                assertTrue(sameSourceNeutralXs.isNotEmpty(), "synthetic checker must contain a source-matched neutral")
                for (x in sameSourceNeutralXs) {
                    val selectedCore = averageLuma(bitmap, selectedX, centerY, 0f)
                    val neutralCore = averageLuma(bitmap, x, centerY, 0f)
                    println("HERO-OPTICS $theme/$material source-matched selected=$selectedCore neutral=$neutralCore at x=$x")
                    assertTrue((selectedCore - neutralCore) * polarity > 2f,
                        "selected core must still be visually stronger than source-matched neutral")
                }
                // The selected lens's physical width must match the one
                // pager geometry, not an accidentally nested layout. Test
                // the flat interior excluding rounded ends and the thin rim.
                val left = (lens.left + 4f * unit).toInt().coerceIn(0, bitmap.width - 1)
                val right = (lens.right - 4f * unit).toInt().coerceIn(left + 1, bitmap.width)
                val visible = (left until right).count { px ->
                    val fill = averageLuma(bitmap, px.toFloat(), centerY, 0f)
                    val source = averageLuma(bitmap, px.toFloat(), centerY + 6f * unit, 0f)
                    (fill - source) * polarity > 4f
                }
                println("HERO-OPTICS $theme/$material selected interior width support=$visible / ${right - left}")
                assertTrue(visible >= (right - left) * 0.8f,
                    "selected $theme/$material lens must occupy its intended width; $visible / ${right - left}")
            } finally { bitmap.recycle() }
        }
    }

    private fun nonTextContrastRatio(first: Int, second: Int): Double {
        fun luminance(pixel: Int): Double {
            fun linear(channel: Int): Double {
                val value = channel / 255.0
                return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
            }
            return 0.2126 * linear(AndroidColor.red(pixel)) +
                0.7152 * linear(AndroidColor.green(pixel)) +
                0.0722 * linear(AndroidColor.blue(pixel))
        }
        val a = luminance(first)
        val b = luminance(second)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    private fun averageLuma(bitmap: Bitmap, x: Float, y: Float, radius: Float): Float {
        val left = (x - radius).toInt().coerceIn(0, bitmap.width - 1)
        val right = (x + radius).toInt().coerceIn(left, bitmap.width - 1)
        val top = (y - radius).toInt().coerceIn(0, bitmap.height - 1)
        val bottom = (y + radius).toInt().coerceIn(top, bitmap.height - 1)
        var sum = 0f
        var count = 0
        for (py in top..bottom) for (px in left..right) {
            val p = bitmap.getPixel(px, py)
            sum += 0.2126f * AndroidColor.red(p) + 0.7152f * AndroidColor.green(p) + 0.0722f * AndroidColor.blue(p)
            count++
        }
        return sum / count
    }

    @Test
    fun capturedAndroidRenderEffectActuallyEvaluatesItsChildShader() {
        // Independent same-pipeline positive control: a known opaque source
        // changes its RGB polarity through a real Android RenderEffect.
        // RuntimeShader compilation alone cannot prove PixelCopy renders it.
        val enabled = mutableStateOf(false)
        compose.setContent {
            val effect = remember {
                val shader = RuntimeShader(
                    "uniform shader content; half4 main(float2 p) { half4 c = content.eval(p); return half4(1.0 - c.rgb, c.a); }"
                )
                RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
            }
            Canvas(Modifier.width(80.dp).height(48.dp).graphicsLayer {
                renderEffect = if (enabled.value) effect else null
            }.testTag(CONTROL)) {
                drawRect(Color(0xFFDC1414))
                drawRect(Color(0xFF1460DC), topLeft = Offset(size.width / 2f, 0f),
                    size = Size(size.width / 2f, size.height))
            }
        }
        compose.onNodeWithTag(CONTROL).assertIsDisplayed()
        val before = compose.onNodeWithTag(CONTROL).captureToImage().asAndroidBitmap()
        compose.runOnIdle { enabled.value = true }
        val after = compose.onNodeWithTag(CONTROL).captureToImage().asAndroidBitmap()
        try {
            saveEvidence("control-before", before)
            saveEvidence("control-after", after)
            val p = before.getPixel(before.width / 4, before.height / 2)
            val q = after.getPixel(after.width / 4, after.height / 2)
            println("HERO-OPTICS Android RenderEffect positive control: before=$p after=$q")
            assertTrue(AndroidColor.red(p) > AndroidColor.green(p) + 60,
                "positive control must begin with the known red source")
            assertTrue(AndroidColor.green(q) > AndroidColor.red(q) + 60,
                "host screenshot must actually evaluate the child RenderEffect")
        } finally {
            before.recycle()
            after.recycle()
        }
    }

    @Test
    fun capturedAndroidRenderEffectActuallyRemapsChildCoordinatesUsingScalarUniform() {
        // The RGB-inversion control does not prove that native capture honors
        // child.eval(p + displacement), nor the scalar setter Kyant uses.
        // Independent, registered, opaque source; shift across a known edge.
        val mode = mutableIntStateOf(0)
        compose.setContent {
            val effects = remember {
                val uniformShader = RuntimeShader(
                    "uniform shader content; uniform float shift; half4 main(float2 p) { return content.eval(p + float2(0, shift)); }"
                )
                uniformShader.setFloatUniform("shift", 2f)
                val literalShader = RuntimeShader(
                    "uniform shader content; half4 main(float2 p) { return content.eval(p + float2(0, 2)); }"
                )
                listOf(
                    RenderEffect.createRuntimeShaderEffect(uniformShader, "content").asComposeRenderEffect(),
                    RenderEffect.createRuntimeShaderEffect(literalShader, "content").asComposeRenderEffect(),
                )
            }
            Canvas(Modifier.width(80.dp).height(48.dp).graphicsLayer {
                renderEffect = when (mode.intValue) {
                    1 -> effects[0]
                    2 -> effects[1]
                    else -> null
                }
            }.testTag(CONTROL)) {
                drawRect(Color(0xFFDC1414))
                drawRect(Color(0xFF1460DC), topLeft = Offset(0f, size.height / 2f),
                    size = Size(size.width, size.height / 2f))
            }
        }
        compose.onNodeWithTag(CONTROL).assertIsDisplayed()
        val before = compose.onNodeWithTag(CONTROL).captureToImage().asAndroidBitmap()
        compose.runOnIdle { mode.intValue = 1 }
        val uniform = compose.onNodeWithTag(CONTROL).captureToImage().asAndroidBitmap()
        compose.runOnIdle { mode.intValue = 2 }
        val literal = compose.onNodeWithTag(CONTROL).captureToImage().asAndroidBitmap()
        try {
            saveEvidence("coordinate-control-before", before)
            saveEvidence("coordinate-control-uniform", uniform)
            saveEvidence("coordinate-control-literal", literal)
            val x = before.width / 2
            val y = before.height / 2 - 1
            val p = before.getPixel(x, y)
            val u = uniform.getPixel(x, y)
            val l = literal.getPixel(x, y)
            println("HERO-OPTICS Android coordinate displacement control: bitmap=${before.width}x${before.height} p=($x,$y) before=$p uniform=$u literal=$l")
            assertTrue(AndroidColor.red(p) > AndroidColor.blue(p) + 60,
                "coordinate control must begin on the known red side")
            assertTrue(AndroidColor.blue(l) > AndroidColor.red(l) + 60,
                "host capture must honor child.eval displacing actual source coordinates")
            assertTrue(AndroidColor.blue(u) > AndroidColor.red(u) + 60,
                "host capture must honor a scalar-uniform-driven shader displacement")
        } finally {
            before.recycle()
            uniform.recycle()
            literal.recycle()
        }
    }

    private fun captureIndicator(): Bitmap =
        compose.onNodeWithTag(INDICATOR).captureToImage().asAndroidBitmap()

    private fun assertOpticalSourceRetained(bitmap: Bitmap, page: Int, offset: Float, label: String) {
        val unit = with(compose.density) { 1.dp.toPx() }
        val geometry = checkNotNull(heroIndicatorLensGeometry(4, page, offset, bitmap.width.toFloat(), unit, false))
        val centerX = ((geometry.left + geometry.right) / 2f).toInt()
        val centerY = bitmap.height / 2
        val center = bitmap.getPixel(centerX, centerY)
        val left = (geometry.left + 4f * unit).toInt().coerceIn(0, bitmap.width)
        val right = (geometry.right - 4f * unit).toInt().coerceIn(left, bitmap.width)
        val top = centerY - (3f * unit).toInt()
        val bottom = centerY + (3f * unit).toInt()
        var occluded = 0
        var total = 0
        for (y in top until bottom) for (x in left until right) {
            val p = bitmap.getPixel(x, y)
            // Known blue/yellow/orange source stripes contain no magenta
            // core. Their blends retain either blue dominance or green.
            if (AndroidColor.red(p) > 150 && AndroidColor.blue(p) > 150 && AndroidColor.green(p) < 90) occluded++
            total++
        }
        println("HERO-OPTICS $label source retention center=($centerX,$centerY):$center occluder-like=$occluded/$total")
        assertTrue(AndroidColor.blue(center) > AndroidColor.red(center) + 60,
            "$label must retain the actual blue source, not a transparent or static fallback")
        assertTrue(total > 0 && occluded == 0,
            "$label must retain actual stripe source throughout its flat interior, not expose the occluder")
    }

    private data class PixelDifference(
        val changed: Int,
        val total: Int,
        val maximum: Int,
        val sampleBounds: String,
        val maximumAt: String,
    )

    private fun changedLensInterior(before: Bitmap, after: Bitmap, page: Int, offset: Float): PixelDifference {
        assertTrue(before.width == after.width && before.height == after.height)
        val unit = with(compose.density) { 1.dp.toPx() }
        val geometry = checkNotNull(heroIndicatorLensGeometry(4, page, offset, after.width.toFloat(), unit, false))
        val rimInset = unit
        val left = (geometry.left + rimInset).toInt().coerceIn(0, after.width)
        val right = (geometry.right - rimInset).toInt().coerceIn(left, after.width)
        val top = (after.height / 2f - 3f * unit).toInt().coerceIn(0, after.height)
        val bottom = (after.height / 2f + 3f * unit).toInt().coerceIn(top, after.height)
        var changed = 0
        var maxDelta = 0
        var maxAt = "none"
        var total = 0
        for (y in top until bottom) for (x in left until right) {
            val a = before.getPixel(x, y)
            val b = after.getPixel(x, y)
            val delta = abs(AndroidColor.red(a) - AndroidColor.red(b)) +
                abs(AndroidColor.green(a) - AndroidColor.green(b)) +
                abs(AndroidColor.blue(a) - AndroidColor.blue(b))
            if (delta > 24) changed++
            if (delta > maxDelta) {
                maxDelta = delta
                maxAt = "($x,$y): $a->$b"
            }
            total++
        }
        return PixelDifference(changed, total, maxDelta,
            "bitmap=${after.width}x${after.height}, density=$unit, x=$left..<$right, y=$top..<$bottom", maxAt)
    }

    private fun saveEvidence(frame: String, bitmap: Bitmap) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "home-hero-real-glass-$frame.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private companion object {
        val OpticalOccluder = Color(0xFFE000C0)
        const val FIXTURE = "real-glass-fixture"
        const val INDICATOR = "real-glass-indicator"
        const val CONTROL = "real-render-effect-control"
    }
}
