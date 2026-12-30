package com.nuvio.app.features.home.components

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.RuntimeShader
import android.graphics.RenderEffect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalView
import android.view.ViewTreeObserver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import com.kyant.backdrop.drawPlainBackdrop
import com.nuvio.app.core.ui.glass.LiquidGlassMaterial
import com.nuvio.app.core.ui.glass.LiquidGlassSettings
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LocalLiquidGlassPreviewSettings
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceOverrides
import com.nuvio.app.core.ui.glass.LocalLiquidGlassPreviewOverrides
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.liquidGlassSurfaceRecipe
import com.nuvio.app.core.ui.glass.isLiquidRefractionSupported
import java.io.File
import org.junit.Rule
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runners.model.Statement
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowView
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt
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
    private val compose = createComposeRule()
    private val realRootMode = TestRule { base, description ->
        object : Statement() {
            override fun evaluate() {
                if (description.methodName?.startsWith("realLensChangesProceduralPixelsAndFollowsTheSamePagerFrame") != true &&
                    description.methodName?.startsWith("productionTonalSourceDefaultRecipeDiagnostic") != true) {
                    base.evaluate()
                    return
                }
                // Test the actual runtime settings, but never leak mutations
                // into any other host test. The inner Compose rule disposes
                // the Activity before restoring the process-local state.
                val previousMaster = LiquidGlassSettings.enabled
                val previousSurfaces = LiquidGlassSettings.surfaceOverrides
                ShadowView.setUseRealViewAnimations(true)
                ShadowView.setUseRealDrawTraversals(true)
                try {
                    base.evaluate()
                } finally {
                    LiquidGlassSettings.surfaceOverrides = previousSurfaces
                    LiquidGlassSettings.enabled = previousMaster
                    ShadowView.setUseRealDrawTraversals(false)
                    ShadowView.setUseRealViewAnimations(false)
                }
            }
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(realRootMode).around(compose)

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
        val previewMode = mutableStateOf(false)
        val material = mutableStateOf(LiquidGlassMaterial.CLEAR)
        val blur = mutableFloatStateOf(0f)
        fun currentOverrides() = LiquidGlassSurfaceOverrides(
            enabled = true, material = material.value,
            cornerRadiusPercent = 50f, tintOpacity = 0.08f,
            blurRadiusDp = blur.floatValue,
            refractionHeightDp = refractionHeight.floatValue,
            refractionAmountDp = refraction.floatValue,
            withVibrancy = false, withHighlight = false, withShadow = false,
        )
        fun applyRuntimeRecipe() {
            // Preview mutates only its local recipe, never the saved state.
            if (previewMode.value) return
            LiquidGlassSettings.surfaceOverrides = LiquidGlassSettings.surfaceOverrides.withSurface(
                LiquidGlassSurface.HOME_HERO_INDICATOR, currentOverrides(),
            )
        }
        compose.runOnUiThread {
            LiquidGlassSettings.enabled = true
            applyRuntimeRecipe()
        }
        val layoutDirection = mutableStateOf(LayoutDirection.Ltr)
        val marker = mutableIntStateOf(0)
        val oracleEpoch = mutableIntStateOf(0)
        val drawn = AtomicInteger()
        val sourceMounts = AtomicInteger()
        var initialSource: HeroIndicatorProceduralBackdrop? = null
        lateinit var actualBackdrop: HeroIndicatorProceduralBackdrop
        compose.setContent {
            val view = LocalView.current
            DisposableEffect(view) {
                val listener = ViewTreeObserver.OnDrawListener { drawn.incrementAndGet() }
                view.viewTreeObserver.addOnDrawListener(listener)
                onDispose {
                    if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnDrawListener(listener)
                }
            }
            MaterialTheme(colorScheme = darkColorScheme()) {
                val backdrop = rememberHeroIndicatorProceduralBackdrop { sourceSize -> opticalWitness(sourceSize) }
                actualBackdrop = backdrop
                DisposableEffect(backdrop) {
                    sourceMounts.incrementAndGet()
                    onDispose {}
                }
                // A non-null inherited preview local would silently select the
                // editor path even with previewGlass=false. Only the explicit
                // bounded preview phase below may supply a local recipe.
                check(LocalLiquidGlassPreviewOverrides.current == null &&
                    LocalLiquidGlassPreviewSettings.current == null)
                CompositionLocalProvider(
                    LocalLayoutDirection provides layoutDirection.value,
                    LocalLiquidGlassPreviewOverrides provides if (previewMode.value) currentOverrides() else null,
                ) {
                    Box(
                        Modifier.width(320.dp).height(96.dp).testTag(FIXTURE).drawWithContent {
                            drawContent()
                            val markerColor = when (marker.intValue) {
                                0 -> Color.Red
                                1 -> Color.Green
                                else -> Color.Blue
                            }
                            drawRect(markerColor, size = Size(6f, 6f))
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.matchParentSize().heroIndicatorProceduralSource(backdrop))
                        // Cover the visible source with a distinct color. The lens
                        // must draw the real procedural child, not reveal the
                        // background or pass from tinting an empty surface.
                        Canvas(Modifier.matchParentSize()) { drawRect(OpticalOccluder) }
                        // Fresh oracle only; ordinary product captures never change this key.
                        key(oracleEpoch.intValue) {
                            AccessibleHeroPageIndicator(
                                itemCount = 4, selectedIndex = settled.intValue,
                                currentPage = { page.intValue }, currentOffset = { offset.floatValue },
                                contentLabel = "Featured items", positionLabel = "Page ${settled.intValue + 1} of 4",
                                previousLabel = "Previous", nextLabel = "Next",
                                onSelect = {}, backdrop = backdrop, previewGlass = previewMode.value,
                                modifier = Modifier.testTag(INDICATOR),
                            )
                        }
                    }
                }
            }
        }
        compose.onNodeWithTag(INDICATOR).assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(actualBackdrop.isReady, "actual measured procedural source must be attached")
            initialSource = actualBackdrop
        }
        ShadowLooper.idleMainLooper()

        val densityUnit = with(compose.density) { 1.dp.toPx() }
        assertTrue(densityUnit >= 2.5f, "actual realistic phone-density shoulder samples required")
        val frames = mutableListOf<Bitmap>()
        fun ordinaryFrame() {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            ShadowLooper.idleMainLooper()
        }
        fun captureFrame(name: String): Bitmap {
            val root = compose.onNodeWithTag(FIXTURE)
            val rootBounds = root.fetchSemanticsNode().boundsInRoot
            val indicator = compose.onNodeWithTag(INDICATOR).fetchSemanticsNode().boundsInRoot
            val before = drawn.get()
            // One root sample, never an additional child capture or a replay.
            val rootBitmap = root.captureToImage().asAndroidBitmap()
            frames += rootBitmap
            saveEvidence("$name-root", rootBitmap)
            val bitmap = Bitmap.createBitmap(rootBitmap,
                (indicator.left - rootBounds.left).roundToInt(),
                (indicator.top - rootBounds.top).roundToInt(),
                indicator.width.roundToInt(), indicator.height.roundToInt())
            frames += bitmap
            saveEvidence(name, bitmap)
            println("HERO-OPTICS $name rootDraw=$before->${drawn.get()} sourceMounts=${sourceMounts.get()}")
            assertTrue(actualBackdrop === initialSource && sourceMounts.get() == 1,
                "same measured source must remain mounted throughout actual/fresh comparisons")
            return bitmap
        }
        fun changedFrame(name: String, change: () -> Unit): Bitmap {
            var before = 0
            compose.runOnIdle {
                before = drawn.get()
                change()
                applyRuntimeRecipe()
            }
            ordinaryFrame()
            val afterOrdinaryDraw = drawn.get()
            val captured = captureFrame(name)
            // Preserve the actual stale frame too if traversal failed. A
            // capture-triggered replay cannot satisfy the pre-capture count.
            assertTrue(afterOrdinaryDraw > before, "$name requires an independent real root traversal after the mutation")
            return captured
        }
        fun independentFrame(name: String, nextMarker: Int): Bitmap {
            return changedFrame(name) { marker.intValue = nextMarker }.also {
                val expected = if (nextMarker == 1) AndroidColor.GREEN else AndroidColor.BLUE
                val root = frames[frames.lastIndex - 1]
                assertTrue(root.getPixel(2, 2) == expected, "$name requires actual new visible draw marker")
            }
        }
        fun freshFrame(name: String): Bitmap =
            changedFrame(name) { oracleEpoch.intValue++ }
        try {
            val withoutRefraction = captureFrame("refraction-zero")
            val start = changedFrame("start") { refraction.floatValue = 5f }
            val startIndependent = independentFrame("start-independent", 1)
            val startFresh = freshFrame("start-fresh")

            // Keep the same positive optical recipe while following actual
            // pager motion; no remount, effect toggle, or extra clock.
            val movingMiddle = changedFrame("positive-moving-middle") { offset.floatValue = 0.5f }
            val movingEnd = changedFrame("positive-moving-end") {
                page.intValue = 2
                offset.floatValue = 0f
                settled.intValue = 2
            }
            val movingReturn = changedFrame("positive-moving-return") {
                page.intValue = 1
                settled.intValue = 1
            }

            // Positive-to-positive change must work on its first sampled
            // root without an effect-presence remount or discarded capture.
            val maxHeightAmount = changedFrame("refraction-max-height-amount") {
                refractionHeight.floatValue = 4f
                refraction.floatValue = 8f
            }
            val maxIndependent = independentFrame("max-independent", 2)
            val maxFresh = freshFrame("max-fresh")
            // Turning the effect off on the same product node must restore
            // the registered source, including after an existing shader.
            val maxHeightZero = changedFrame("refraction-max-height-zero") { refraction.floatValue = 0f }
            val maxZeroIndependent = independentFrame("max-zero-independent", 1)
            val maxZeroFresh = freshFrame("max-zero-fresh")
            val maxReenabled = changedFrame("max-reenabled") { refraction.floatValue = 8f }
            val reenabledIndependent = independentFrame("max-reenabled-independent", 2)

            // At each pager position compare exactly the same geometry/source,
            // tint and shape with only the refraction amount altered.
            val middleZero = changedFrame("middle-refraction-zero") {
                refractionHeight.floatValue = 3f
                refraction.floatValue = 0f
                offset.floatValue = 0.5f
            }
            val middle = changedFrame("middle") { refraction.floatValue = 5f }
            val endZero = changedFrame("end-refraction-zero") {
                page.intValue = 2
                offset.floatValue = 0f
                settled.intValue = 2
                refraction.floatValue = 0f
            }
            val end = changedFrame("end") { refraction.floatValue = 5f }

            // The same attached procedural source remains in physical source
            // coordinates while the actual pager layout mirrors in RTL.
            val rtlPageOneZero = changedFrame("rtl-page1-refraction-zero") {
                layoutDirection.value = LayoutDirection.Rtl
                page.intValue = 1
                settled.intValue = 1
                offset.floatValue = 0f
                refraction.floatValue = 0f
            }
            val rtlPageTwoZero = changedFrame("rtl-page2-refraction-zero") {
                page.intValue = 2
                settled.intValue = 2
            }
            val rtlPageTwoPositive = changedFrame("rtl-page2-positive") { refraction.floatValue = 5f }

            // A second real null-to-effect topology uses LIQUID without
            // refraction or vibrancy. The same source stripes must visibly
            // blur, then return to the exact original zero-effect pixels.
            val blurZero = changedFrame("runtime-blur-zero") {
                layoutDirection.value = LayoutDirection.Ltr
                page.intValue = 1
                settled.intValue = 1
                refraction.floatValue = 0f
                material.value = LiquidGlassMaterial.LIQUID
            }
            val blurPositive = changedFrame("runtime-blur-positive") { blur.floatValue = 2f }
            val blurFresh = freshFrame("runtime-blur-fresh")
            val blurRestored = changedFrame("runtime-blur-restored-zero") { blur.floatValue = 0f }
            // A bounded second path proves the editor still renders this
            // actual lens with the app master disabled, using the same source
            // and local recipe. No second full pager/recipe trace.
            val savedRuntimeOverrides = LiquidGlassSettings.surfaceOverrides
            val previewZero = changedFrame("preview-master-off-zero") {
                previewMode.value = true
                material.value = LiquidGlassMaterial.CLEAR
                LiquidGlassSettings.enabled = false
                layoutDirection.value = LayoutDirection.Ltr
                page.intValue = 1
                settled.intValue = 1
                refraction.floatValue = 0f
            }
            val previewPositive = changedFrame("preview-master-off-positive") { refraction.floatValue = 5f }
            val previewFresh = freshFrame("preview-master-off-fresh")
            assertOpticalSourceRetained(blurZero, 1, 0f, "runtime blur zero")
            assertOpticalSourceRetained(blurPositive, 1, 0f, "runtime blur positive", requireBlueCenter = false)
            assertOpticalSourceRetained(blurFresh, 1, 0f, "runtime blur fresh", requireBlueCenter = false)
            assertOpticalSourceRetained(blurRestored, 1, 0f, "runtime blur restored")
            val blurChange = changedLensInterior(blurZero, blurPositive, 1, 0f)
            assertTrue(blurChange.changed >= (densityUnit * densityUnit).toInt(),
                "actual blur must change registered source stripe pixels: $blurChange")
            assertTrue(changedLensInterior(blurPositive, blurFresh, 1, 0f).maximum == 0,
                "first positive blur must match the fresh same-source optical interior")
            assertTrue(changedLensInterior(blurZero, blurRestored, 1, 0f).maximum == 0,
                "disabling blur must restore the exact zero-effect source interior")

            assertTrue(!LiquidGlassSettings.enabled &&
                LiquidGlassSettings.surfaceOverrides == savedRuntimeOverrides,
                "Studio-local edits must not enable or modify persisted runtime glass settings")
            assertOpticalSourceRetained(previewZero, 1, 0f, "preview master-off zero")
            assertOpticalSourceRetained(previewPositive, 1, 0f, "preview master-off positive")
            assertOpticalSourceRetained(previewFresh, 1, 0f, "preview master-off fresh")
            val previewWarp = changedLensInterior(previewZero, previewPositive, 1, 0f)
            assertTrue(previewWarp.changed >= (densityUnit * densityUnit).toInt(),
                "editor preview must genuinely refract the registered source despite master off: $previewWarp")
            val previewEquality = changedLensInterior(previewPositive, previewFresh, 1, 0f)
            assertTrue(previewEquality.maximum == 0,
                "first positive editor preview must match fresh same-source optical interior: $previewEquality")

            // These are actual product-lens pixels, not recipe telemetry or
            // repeated screenshot recovery. Fresh oracle changes only the
            // test's enclosing indicator key; the source stays mounted.
            for ((label, actual, fresh) in listOf(
                Triple("default first", start, startFresh),
                Triple("positive movement returns", movingReturn, startFresh),
                Triple("default independent draw", startIndependent, startFresh),
                Triple("max first", maxHeightAmount, maxFresh),
                Triple("max independent draw", maxIndependent, maxFresh),
                Triple("positive to zero", maxHeightZero, maxZeroFresh),
                Triple("positive to zero independent draw", maxZeroIndependent, maxZeroFresh),
                Triple("restored zero vs original zero", maxHeightZero, withoutRefraction),
                Triple("zero to positive reenable", maxReenabled, maxFresh),
                Triple("zero to positive independent draw", reenabledIndependent, maxFresh),
            )) {
                assertOpticalSourceRetained(actual, 1, 0f, label)
                assertOpticalSourceRetained(fresh, 1, 0f, "$label fresh")
                val equality = changedLensInterior(actual, fresh, 1, 0f)
                println("HERO-OPTICS $label exact fresh ROI $equality")
                assertTrue(equality.maximum == 0, "$label must match the fresh same-source optical interior: $equality")
            }
            for ((label, pair, position) in listOf(
                Triple("moving middle", movingMiddle to middle, 1 to 0.5f),
                Triple("moving settled", movingEnd to end, 2 to 0f),
            )) {
                val (actual, recreated) = pair
                val (p, fraction) = position
                assertOpticalSourceRetained(actual, p, fraction, label)
                val difference = changedLensInterior(actual, recreated, p, fraction)
                println("HERO-OPTICS $label continuous positive vs same-position recreated ROI $difference")
                assertTrue(difference.maximum == 0,
                    "$label must retain the exact registered source while the positive lens moves: $difference")
            }
            val positiveChange = changedLensInterior(start, maxHeightAmount, 1, 0f)
            assertTrue(positiveChange.changed >= (densityUnit * densityUnit).toInt(),
                "positive recipe update must change actual sampled pixels: $positiveChange")
            assertOpticalSourceRetained(rtlPageTwoPositive, 2, 0f, "RTL page2 positive", isRtl = true)
            val rtlWarp = changedLensInterior(rtlPageTwoZero, rtlPageTwoPositive, 2, 0f, isRtl = true)
            assertTrue(rtlWarp.changed >= (densityUnit * densityUnit).toInt(),
                "RTL positive refraction must displace actual source: $rtlWarp")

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

    @Test
    @Config(qualifiers = "en-rUS-w390dp-h844dp-xxhdpi")
    fun productionTonalSourceDefaultRecipeDiagnostic() {
        // Complement the strong displacement witness with the actual hero painter,
        // eight-page geometry and inherited Liquid recipe. This is diagnostic:
        // establish native signal/noise before choosing a visual improvement.
        assertTrue(isLiquidGlassAvailable() && isLiquidRefractionSupported())
        RuntimeShader("uniform shader content; half4 main(float2 p) { return content.eval(p); }")
        val surface = LiquidGlassSurface.HOME_HERO_INDICATOR
        assertTrue(surface.defaultMaterial == LiquidGlassMaterial.LIQUID)
        println("HERO-TONAL default recipe=${liquidGlassSurfaceRecipe(surface)}")
        val dark = mutableStateOf(true)
        val base = mutableStateOf(Color(0xFF0D0D0D))
        val flatSourceControl = mutableStateOf(false)
        val visible = mutableStateOf(true)
        val page = mutableIntStateOf(2)
        val marker = mutableIntStateOf(0)
        val drawn = AtomicInteger()
        val sourceMounts = AtomicInteger()
        lateinit var actualBackdrop: HeroIndicatorProceduralBackdrop
        fun applyRecipe(positive: Boolean) {
            // Inherit exactly the production recipe. Zero changes only the
            // refraction amount (and its existing resolved effect topology).
            LiquidGlassSettings.surfaceOverrides = LiquidGlassSettings.surfaceOverrides.withSurface(
                surface, LiquidGlassSurfaceOverrides(enabled = true, refractionAmountDp = if (positive) null else 0f),
            )
        }
        compose.runOnUiThread {
            LiquidGlassSettings.enabled = true
            applyRecipe(true)
        }
        val colors = listOf(Color.Red, Color.Green, Color.Blue)
        val markerPixels = listOf(AndroidColor.RED, AndroidColor.GREEN, AndroidColor.BLUE)
        compose.setContent {
            val view = LocalView.current
            DisposableEffect(view) {
                val listener = ViewTreeObserver.OnDrawListener { drawn.incrementAndGet() }
                view.viewTreeObserver.addOnDrawListener(listener)
                onDispose {
                    if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnDrawListener(listener)
                }
            }
            // Representative near-black/warm/light washes, not a physical
            // device theme or a particular piece of film artwork.
            MaterialTheme(colorScheme = if (dark.value) darkColorScheme(
                background = Color(0xFF0D0D0D), onBackground = Color(0xFFF5F5F5),
            ) else lightColorScheme(
                background = Color(0xFFF5F7FA), onBackground = Color(0xFF171717),
            )) {
                val onBackground = MaterialTheme.colorScheme.onBackground
                val backdrop = rememberHeroIndicatorTonalBackdrop(
                    baseColor = { base.value },
                    // Matched flat-control only: same actual painter, source
                    // geometry, base and renderer tint; remove tonal contrast.
                    onBackground = if (flatSourceControl.value) base.value else onBackground,
                )
                actualBackdrop = backdrop
                DisposableEffect(backdrop) {
                    sourceMounts.incrementAndGet()
                    onDispose {}
                }
                check(LocalLiquidGlassPreviewOverrides.current == null &&
                    LocalLiquidGlassPreviewSettings.current == null)
                Box(
                    Modifier.width((heroIndicatorSpan(8) + 32f).dp).height(48.dp)
                        .background(base.value).testTag(TONAL_FIXTURE).drawWithContent {
                            drawContent()
                            drawRect(colors[marker.intValue], size = Size(6f, 6f))
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.matchParentSize().heroIndicatorProceduralSource(backdrop))
                    if (visible.value) {
                        AccessibleHeroPageIndicator(
                            itemCount = 8, selectedIndex = page.intValue,
                            currentPage = { page.intValue }, currentOffset = { 0f },
                            contentLabel = "Featured items", positionLabel = "Page ${page.intValue + 1} of 8",
                            previousLabel = "Previous", nextLabel = "Next",
                            onSelect = {}, backdrop = backdrop, modifier = Modifier.testTag(INDICATOR),
                            neutralBackground = { base.value },
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag(INDICATOR).assertIsDisplayed()
        val initialSource = compose.runOnIdle {
            assertTrue(actualBackdrop.isReady)
            actualBackdrop
        }
        val unit = with(compose.density) { 1.dp.toPx() }
        assertTrue(unit >= 2.5f)
        fun captureTonal(name: String, show: Boolean, positive: Boolean): Bitmap {
            var before = 0
            compose.runOnIdle {
                before = drawn.get()
                visible.value = show
                marker.intValue = (marker.intValue + 1) % colors.size
                applyRecipe(positive)
            }
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            ShadowLooper.idleMainLooper()
            assertTrue(drawn.get() > before, "$name requires an independent root traversal")
            val bitmap = compose.onNodeWithTag(TONAL_FIXTURE).captureToImage().asAndroidBitmap()
            try {
                assertTrue(bitmap.getPixel(2, 2) == markerPixels[marker.intValue], "$name stale draw marker")
                compose.runOnIdle {
                    assertTrue(actualBackdrop === initialSource && actualBackdrop.isReady && sourceMounts.get() == 1,
                        "$name must retain the actual measured tonal source")
                }
                return bitmap
            } catch (failure: Throwable) {
                bitmap.recycle()
                throw failure
            }
        }
        fun rgbDelta(a: Int, b: Int) = intArrayOf(
            AndroidColor.red(a) - AndroidColor.red(b), AndroidColor.green(a) - AndroidColor.green(b),
            AndroidColor.blue(a) - AndroidColor.blue(b),
        )
        fun summarize(values: IntArray): String {
            var sum = 0L
            var max = 0
            var count = 0
            for (value in values) {
                val magnitude = abs(value)
                sum += magnitude
                max = maxOf(max, magnitude)
                if (magnitude > 0) count++
            }
            return "meanAbs=${sum.toDouble() / values.size} maxAbs=$max changedChannels=$count/${values.size}"
        }
        fun observe(name: String, isDark: Boolean, wash: Color, selected: Int, flat: Boolean = false): IntArray {
            compose.runOnIdle {
                dark.value = isDark
                base.value = wash
                page.intValue = selected
                flatSourceControl.value = flat
            }
            val frames = mutableListOf<Bitmap>()
            fun sample(label: String, show: Boolean, positive: Boolean): Bitmap =
                captureTonal("$name-$label", show, positive).also { frames += it }
            try {
                val source = sample("visible-source", false, false)
                val zero = sample("zero", true, false)
                val default = sample("default", true, true)
                val repeatDefault = sample("default-repeat", true, true)
                val repeatZero = sample("zero-repeat", true, false)
                assertTrue(frames.all { it.width == source.width && it.height == source.height })
                val root = compose.onNodeWithTag(TONAL_FIXTURE).fetchSemanticsNode().boundsInRoot
                val box = compose.onNodeWithTag(INDICATOR).fetchSemanticsNode().boundsInRoot
                assertTrue(box.height.roundToInt() == (48f * unit).roundToInt())
                val geometry = checkNotNull(heroIndicatorLensGeometry(8, selected, 0f, box.width, unit, false))
                val x0 = box.left - root.left
                val cy = (box.top - root.top + box.height / 2f)
                val sx = (x0 + (geometry.left + geometry.right) / 2f).toInt()
                val sy = cy.toInt()
                val left = (x0 + geometry.left + unit).toInt().coerceIn(0, source.width)
                val right = (x0 + geometry.right - unit).toInt().coerceIn(left, source.width)
                val top = (cy - 3f * unit).toInt().coerceIn(0, source.height)
                val bottom = (cy + 3f * unit).toInt().coerceIn(top, source.height)
                assertTrue(left < right && top < bottom)
                fun interior(a: Bitmap, b: Bitmap): IntArray =
                    IntArray((right - left) * (bottom - top) * 3).also { values ->
                        var index = 0
                        for (y in top until bottom) for (x in left until right)
                            for (channel in rgbDelta(a.getPixel(x, y), b.getPixel(x, y))) values[index++] = channel
                    }
                var outsideChannels = 0
                var outsideSum = 0L
                var outsideMax = 0
                for (y in 0 until source.height) for (x in 0 until source.width) {
                    if (x < 6 && y < 6) continue // independent root marker
                    if (x >= x0 + geometry.left - unit && x < x0 + geometry.right + unit &&
                        y >= cy - 5f * unit && y < cy + 5f * unit) continue
                    val a = default.getPixel(x, y)
                    val b = zero.getPixel(x, y)
                    val red = abs(AndroidColor.red(a) - AndroidColor.red(b))
                    val green = abs(AndroidColor.green(a) - AndroidColor.green(b))
                    val blue = abs(AndroidColor.blue(a) - AndroidColor.blue(b))
                    outsideMax = maxOf(outsideMax, red, green, blue)
                    outsideSum += red + green + blue
                    outsideChannels += 3
                }
                val neutralXs = mutableListOf<Int>()
                forEachHeroIndicatorDot(8, selected, 0f, box.width, unit, false) { index, l, r, _ ->
                    if (index != selected) neutralXs += (x0 + (l + r) / 2f).toInt()
                }
                assertTrue(neutralXs.size == 7)
                // Same registered physical source positions, not y+6dp:
                // a concentrated tonal field may have a different color there.
                val neutralContrast = neutralXs.map { x ->
                    nonTextContrastRatio(default.getPixel(x, sy), source.getPixel(x, sy))
                }
                val selectedContrast = nonTextContrastRatio(default.getPixel(sx, sy), source.getPixel(sx, sy))
                // Verify actual opaque neutral cores, not anti-aliased edges, at
                // the same registered source pixels for either optical amount.
                val neutralCoreContrasts = listOf(default, zero).flatMap { frame ->
                    neutralXs.map { x ->
                        (-1..1).minOf { dy -> (-1..1).minOf { dx ->
                            nonTextContrastRatio(frame.getPixel(x + dx, sy + dy), source.getPixel(x + dx, sy + dy))
                        } }
                    }
                }
                println("HERO-TONAL $name neutralCoreMin=${neutralCoreContrasts.min()} neutralCoreContrasts=$neutralCoreContrasts")
                val sourceSamples = listOf(-3f, 0f, 3f).map { y ->
                    val pixel = source.getPixel(sx, (cy + y * unit).toInt())
                    listOf(AndroidColor.red(pixel), AndroidColor.green(pixel), AndroidColor.blue(pixel))
                }
                val signal = interior(default, zero)
                println("HERO-TONAL $name page=$selected sourceSamples=$sourceSamples selectedContrast=$selectedContrast neutralContrast=$neutralContrast")
                println("HERO-TONAL $name default-vs-zero ${summarize(signal)} default-repeat ${summarize(interior(repeatDefault, default))} zero-repeat ${summarize(interior(repeatZero, zero))} outsideMean=${outsideSum.toDouble() / outsideChannels} outsideMax=$outsideMax")
                saveEvidence("production-tonal-$name-zero", zero)
                saveEvidence("production-tonal-$name-default", default)
                assertTrue(neutralCoreContrasts.all { it >= 3.0 },
                    "$name every inactive core must meet 3:1 against its actual tonal source: $neutralCoreContrasts")
                assertTrue(selectedContrast > neutralContrast.max(),
                    "$name selected lens must remain stronger than all inactive marks: $selectedContrast vs $neutralContrast")
                return signal
            } finally { frames.forEach(Bitmap::recycle) }
        }
        val night = observe("night-third", true, Color(0xFF0D0D0D), 2)
        val flat = observe("night-flat-control", true, Color(0xFF0D0D0D), 2, flat = true)
        assertTrue(night.size == flat.size)
        // The default lens also has depth/film. A source-dependent delta
        // removes the matched flat-control contribution; it is not itself
        // proof of a first-submitted-frame displacement on physical devices.
        println("HERO-TONAL matched source-dependent delta ${summarize(IntArray(night.size) { night[it] - flat[it] })}")
        observe("night-first", true, Color(0xFF0D0D0D), 0)
        observe("night-last", true, Color(0xFF0D0D0D), 7)
        observe("warm-third", true, Color(0xFF51462D), 2)
        observe("light-third", false, Color(0xFFF5F7FA), 2)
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

    private fun assertOpticalSourceRetained(bitmap: Bitmap, page: Int, offset: Float, label: String, isRtl: Boolean = false, requireBlueCenter: Boolean = true) {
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
        if (requireBlueCenter) {
            assertTrue(AndroidColor.blue(center) > AndroidColor.red(center) + 60,
                "$label must retain the actual blue source, not a transparent or static fallback")
        } else {
            // Blur may blend the central blue with its adjacent yellow and
            // orange stripes. Require chromatic source in the sampled interior
            // (not a white/gray film), alongside zero occluder exposure.
            var colored = 0
            for (y in top until bottom) for (x in left until right) {
                val p = bitmap.getPixel(x, y)
                val r = AndroidColor.red(p)
                val g = AndroidColor.green(p)
                val b = AndroidColor.blue(p)
                if (maxOf(r, g, b) - minOf(r, g, b) > 40) colored++
            }
            assertTrue(colored >= (unit * unit).toInt(),
                "$label must retain chromatic source through blur, not a uniform neutral fallback")
        }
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

    private fun changedLensInterior(before: Bitmap, after: Bitmap, page: Int, offset: Float, isRtl: Boolean = false): PixelDifference {
        assertTrue(before.width == after.width && before.height == after.height)
        val unit = with(compose.density) { 1.dp.toPx() }
        val geometry = checkNotNull(heroIndicatorLensGeometry(4, page, offset, after.width.toFloat(), unit, isRtl))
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
