package com.nuvio.app.features.home.components

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.RuntimeShader
import android.graphics.RenderEffect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import com.kyant.backdrop.drawPlainBackdrop
import com.nuvio.app.core.ui.glass.LiquidGlassMaterial
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceOverrides
import com.nuvio.app.core.ui.glass.LocalLiquidGlassPreviewOverrides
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
 * Deterministic production-indicator frame samples over the actual coordinate-aware procedural Backdrop.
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
    fun realLensChangesProceduralPixelsAndFollowsTheSamePagerFrame() {
        // Fail closed on an unsupported runtime instead of accepting a solid fallback.
        assertTrue(isLiquidGlassAvailable() && isLiquidRefractionSupported())
        RuntimeShader("uniform shader content; half4 main(float2 p) { return content.eval(p); }")
        val page = mutableIntStateOf(1)
        val settled = mutableIntStateOf(1)
        val offset = mutableFloatStateOf(0f)
        val refraction = mutableFloatStateOf(0f)
        val refractionHeight = mutableFloatStateOf(3f)
        val layoutDirection = mutableStateOf(LayoutDirection.Ltr)
        lateinit var actualBackdrop: HeroIndicatorProceduralBackdrop
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val backdrop = rememberHeroIndicatorProceduralBackdrop { sourceSize -> opticalWitness(sourceSize) }
                actualBackdrop = backdrop
                CompositionLocalProvider(
                    LocalLayoutDirection provides layoutDirection.value,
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
                        Box(Modifier.matchParentSize().heroIndicatorProceduralSource(backdrop))
                        // Cover the visible source with a distinct color. The lens
                        // must draw the real procedural child, not reveal the
                        // background or pass from tinting an empty surface.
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
        compose.runOnIdle { assertTrue(actualBackdrop.isReady, "actual measured procedural source must be attached") }

        val densityUnit = with(compose.density) { 1.dp.toPx() }
        assertTrue(densityUnit >= 2.5f, "actual realistic phone-density shoulder samples required")
        val frames = mutableListOf<Bitmap>()
        fun captureFrame(name: String): Bitmap = captureIndicator().also { bitmap ->
            frames += bitmap
            // Preserve all actual frames even if a later source/displacement
            // assertion fails. Never let a fallback masquerade as refraction.
            saveEvidence(name, bitmap)
        }
        try {
            val withoutRefraction = captureFrame("refraction-zero")
            compose.runOnIdle { refraction.floatValue = 5f }
            val start = captureFrame("start")
            compose.runOnIdle {
                refractionHeight.floatValue = 4f
                refraction.floatValue = 0f
            }
            val maxHeightZero = captureFrame("refraction-max-height-zero")
            compose.runOnIdle { refraction.floatValue = 8f }
            val maxHeightAmount = captureFrame("refraction-max-height-amount")

            // At each pager position compare exactly the same geometry/source,
            // tint and shape with only the refraction amount altered.
            compose.runOnIdle {
                refractionHeight.floatValue = 3f
                refraction.floatValue = 0f
                offset.floatValue = 0.5f
            }
            val middleZero = captureFrame("middle-refraction-zero")
            compose.runOnIdle { refraction.floatValue = 5f }
            val middle = captureFrame("middle")
            compose.runOnIdle {
                page.intValue = 2
                offset.floatValue = 0f
                settled.intValue = 2
                refraction.floatValue = 0f
            }
            val endZero = captureFrame("end-refraction-zero")
            compose.runOnIdle { refraction.floatValue = 5f }
            val end = captureFrame("end")

            // The same attached procedural source remains in physical source
            // coordinates while the actual pager layout mirrors in RTL.
            compose.runOnIdle {
                layoutDirection.value = LayoutDirection.Rtl
                page.intValue = 1
                settled.intValue = 1
                offset.floatValue = 0f
                refraction.floatValue = 0f
            }
            val rtlPageOneZero = captureFrame("rtl-page1-refraction-zero")
            compose.runOnIdle {
                page.intValue = 2
                settled.intValue = 2
            }
            val rtlPageTwoZero = captureFrame("rtl-page2-refraction-zero")

            for ((label, pair, position) in listOf(
                Triple("default", withoutRefraction to start, 1 to 0f),
                Triple("max", maxHeightZero to maxHeightAmount, 1 to 0f),
                Triple("middle", middleZero to middle, 1 to 0.5f),
                Triple("end", endZero to end, 2 to 0f),
            )) {
                val (before, after) = pair
                val (framePage, frameOffset) = position
                // Positive RenderEffect must keep actual source pixels,
                // not erase the layer and expose the occluder beneath it.
                assertOpticalSourceRetained(before, framePage, frameOffset, "$label zero")
                assertOpticalSourceRetained(after, framePage, frameOffset, "$label positive")
                val difference = changedLensInterior(before, after, framePage, frameOffset)
                println("HERO-OPTICS $label refraction changed=${difference.changed} / ${difference.total}; max RGB delta=${difference.maximum}; ${difference.sampleBounds}; max at ${difference.maximumAt}")
                val minimumChanged = (densityUnit * densityUnit).toInt().coerceAtLeast(1)
                assertTrue(difference.changed >= minimumChanged,
                    "enabling actual $label refraction geometry must visibly change procedural pixels: $difference")
            }
            // The source is not local to the moving lens. Its left and right
            // base colors are asymmetric in global source-local coordinates.
            // At zero refraction, page 1 and page 2 sample opposite sides of
            // the measured source center; a restart of the canvas at each
            // child or a stale source position would produce the same color.
            val leftSourceCenter = opticalCenterPixel(withoutRefraction, 1, 0f)
            val rightSourceCenter = opticalCenterPixel(endZero, 2, 0f)
            val greenShift = AndroidColor.green(rightSourceCenter) - AndroidColor.green(leftSourceCenter)
            println("HERO-OPTICS same measured source across pager: leftCenter=$leftSourceCenter rightCenter=$rightSourceCenter greenShift=$greenShift")
            assertTrue(greenShift >= 40, "settled lens must sample different registered source x positions (green shift=$greenShift)")
            assertOpticalSourceRetained(rtlPageOneZero, 1, 0f, "RTL page1 zero", isRtl = true)
            assertOpticalSourceRetained(rtlPageTwoZero, 2, 0f, "RTL page2 zero", isRtl = true)
            val rtlFirstCenter = opticalCenterPixel(rtlPageOneZero, 1, 0f, isRtl = true)
            val rtlSecondCenter = opticalCenterPixel(rtlPageTwoZero, 2, 0f, isRtl = true)
            val rtlGreenShift = AndroidColor.green(rtlSecondCenter) - AndroidColor.green(rtlFirstCenter)
            println("HERO-OPTICS mirrored measured source across RTL pager: first=$rtlFirstCenter second=$rtlSecondCenter greenShift=$rtlGreenShift")
            assertTrue(rtlGreenShift <= -40, "RTL must sample the registered physical source positions in reverse (green shift=$rtlGreenShift)")
            assertTrue(changedLensInterior(start, middle, 1, 0.5f).changed > 0,
                "the same fractional pager frame must move real lens pixels")
            assertTrue(changedLensInterior(middle, end, 2, 0f).changed > 0,
                "the settled target lens must differ from the fractional frame")
        } finally {
            frames.forEach(Bitmap::recycle)
        }
    }

    /** Source-local x/y registration; sampled drawScope.size is not source size. */
    private fun DrawScope.opticalWitness(sourceSize: Size) {
        val center = sourceSize.height / 2f
        val split = sourceSize.width / 2f
        // Both base colors are blue-dominant, but their different green
        // channels witness actual physical movement across source x.
        drawRect(Color(0xFF0055E0), size = sourceSize)
        drawRect(Color(0xFF009CA8), topLeft = Offset(split, 0f),
            size = Size(sourceSize.width - split, sourceSize.height))
        // Preserve the registered asymmetric y stripes from the existing
        // high-density fixture. The real 8dp pill's rounded shoulders have
        // actual color boundaries to displace, without amplifying its lens.
        fun stripe(topDp: Float, bottomDp: Float, color: Color) {
            drawRect(color, topLeft = Offset(0f, center + topDp.dp.toPx()),
                size = Size(sourceSize.width, (bottomDp - topDp).dp.toPx()))
        }
        stripe(-3.65f, -3.2f, Color(0xFFEDF216))
        stripe(-2.25f, -1.0f, Color(0xFFF4AE12))
        stripe(0.35f, 1.15f, Color(0xFFEDF216))
        stripe(2.1f, 3.05f, Color(0xFFF4AE12))
    }

    private fun opticalCenterPixel(bitmap: Bitmap, page: Int, offset: Float, isRtl: Boolean = false): Int {
        val unit = with(compose.density) { 1.dp.toPx() }
        val geometry = checkNotNull(heroIndicatorLensGeometry(4, page, offset, bitmap.width.toFloat(), unit, isRtl))
        return bitmap.getPixel(((geometry.left + geometry.right) / 2f).toInt(), bitmap.height / 2)
    }

    @Test
    fun darkAndLightBackdropKeepNeutralDotsAndSelectedLensLegible() {
        assertTrue(isLiquidGlassAvailable() && isLiquidRefractionSupported())
        val dark = mutableStateOf(true)
        val enabled = mutableStateOf(true)
        lateinit var actualBackdrop: HeroIndicatorProceduralBackdrop
        compose.setContent {
            MaterialTheme(colorScheme = if (dark.value) darkColorScheme() else lightColorScheme()) {
                val backdrop = rememberHeroIndicatorProceduralBackdrop { sourceSize ->
                    val tile = 3.dp.toPx()
                    val colors = if (dark.value) listOf(Color(0xFF101018), Color(0xFF242430))
                        else listOf(Color(0xFFDDE0E5), Color(0xFFF5F7FA))
                    for (y in 0 until (sourceSize.height / tile).toInt() + 1) {
                        for (x in 0 until (sourceSize.width / tile).toInt() + 1) {
                            drawRect(colors[(x + y) % 2], Offset(x * tile, y * tile), Size(tile, tile))
                        }
                    }
                }
                actualBackdrop = backdrop
                CompositionLocalProvider(
                    LocalLiquidGlassPreviewOverrides provides LiquidGlassSurfaceOverrides(
                        enabled = enabled.value, material = LiquidGlassMaterial.LIQUID,
                    ),
                ) {
                    Box(Modifier.width(320.dp).height(96.dp).testTag(FIXTURE), contentAlignment = Alignment.Center) {
                        Box(Modifier.matchParentSize().heroIndicatorProceduralSource(backdrop))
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
        compose.runOnIdle { assertTrue(actualBackdrop.isReady, "actual measured procedural source must be attached") }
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

    @Test
    fun actualTonalStripAtZeroEffectMatchesVisibleSourceAndTracksBaseChanges() {
        // This is the real mild production tonal painter, not the stronger
        // witness pattern used to qualify optical displacement. A zero-effect
        // lens must sample the same visible pixels at the actual measured
        // position, and must follow a dynamic background color change.
        val base = mutableStateOf(Color(0xFF18252E))
        val cover = mutableStateOf(false)
        lateinit var actualBackdrop: HeroIndicatorProceduralBackdrop
        compose.setContent {
            val backdrop = rememberHeroIndicatorTonalBackdrop(
                baseColor = { base.value }, onBackground = Color(0xFFF5F7F8),
            )
            actualBackdrop = backdrop
            Box(Modifier.width((heroIndicatorSpan(4) + 32f).dp).height(48.dp)
                .testTag(TONAL_FIXTURE), contentAlignment = Alignment.Center) {
                Box(Modifier.matchParentSize().heroIndicatorProceduralSource(backdrop))
                if (cover.value) {
                    Canvas(Modifier.matchParentSize()) { drawRect(OpticalOccluder) }
                }
                Box(
                    Modifier.width(32.dp).height(8.dp).testTag(TONAL_LENS)
                        .then(if (cover.value) Modifier.drawPlainBackdrop(
                            backdrop = backdrop, shape = { CircleShape }, effects = {},
                        ) else Modifier),
                )
            }
        }
        compose.onNodeWithTag(TONAL_FIXTURE).assertIsDisplayed()
        compose.runOnIdle { assertTrue(actualBackdrop.isReady) }
        val frames = mutableListOf<Bitmap>()
        fun captureTonal(name: String): Bitmap =
            compose.onNodeWithTag(TONAL_FIXTURE).captureToImage().asAndroidBitmap().also {
                frames += it
                saveEvidence(name, it)
            }
        try {
            var previousCenter: Int? = null
            for ((label, color) in listOf(
                "first" to Color(0xFF18252E),
                "changed" to Color(0xFF51462D),
            )) {
                val visible: Bitmap
                val sampled: Bitmap
                if (previousCenter == null) {
                    compose.runOnIdle {
                        base.value = color
                        cover.value = false
                    }
                    visible = captureTonal("tonal-$label-visible")
                    compose.runOnIdle { cover.value = true }
                    sampled = captureTonal("tonal-$label-zero-sampled")
                } else {
                    // Change the real dynamic base while the same lens is mounted.
                    // Capture before removing it to compare with the new visible source.
                    compose.runOnIdle { base.value = color }
                    sampled = captureTonal("tonal-$label-zero-sampled")
                    compose.runOnIdle { cover.value = false }
                    visible = captureTonal("tonal-$label-visible")
                }
                val unit = with(compose.density) { 1.dp.toPx() }
                val bounds = compose.onNodeWithTag(TONAL_LENS).fetchSemanticsNode().boundsInRoot
                val parent = compose.onNodeWithTag(TONAL_FIXTURE).fetchSemanticsNode().boundsInRoot
                val left = (bounds.left - parent.left + 4f * unit).toInt().coerceIn(0, sampled.width)
                val right = (bounds.right - parent.left - 4f * unit).toInt().coerceIn(left, sampled.width)
                val top = (bounds.top - parent.top + 2f * unit).toInt().coerceIn(0, sampled.height)
                val bottom = (bounds.bottom - parent.top - 2f * unit).toInt().coerceIn(top, sampled.height)
                var matching = 0
                var total = 0
                for (y in top until bottom) for (x in left until right) {
                    val a = visible.getPixel(x, y)
                    val b = sampled.getPixel(x, y)
                    val delta = abs(AndroidColor.red(a) - AndroidColor.red(b)) +
                        abs(AndroidColor.green(a) - AndroidColor.green(b)) +
                        abs(AndroidColor.blue(a) - AndroidColor.blue(b))
                    if (delta <= 6) matching++
                    total++
                }
                val cx = (left + right) / 2
                val cy = (top + bottom) / 2
                val center = sampled.getPixel(cx, cy)
                println("HERO-OPTICS real tonal source $label matching=$matching/$total, center=$center")
                assertTrue(total > 0 && matching >= total * 0.9f,
                    "zero-effect actual tonal source must match visible pixels, not the occluder")
                previousCenter?.let { old ->
                    assertTrue(abs(AndroidColor.red(old) - AndroidColor.red(center)) > 20,
                        "the actual sampled tonal source must follow dynamic base color changes")
                }
                previousCenter = center
            }
        } finally { frames.forEach(Bitmap::recycle) }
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

    private fun assertOpticalSourceRetained(bitmap: Bitmap, page: Int, offset: Float, label: String, isRtl: Boolean = false) {
        val unit = with(compose.density) { 1.dp.toPx() }
        val geometry = checkNotNull(heroIndicatorLensGeometry(4, page, offset, bitmap.width.toFloat(), unit, isRtl))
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
        const val TONAL_FIXTURE = "real-tonal-source-fixture"
        const val TONAL_LENS = "real-tonal-source-lens"
    }
}
