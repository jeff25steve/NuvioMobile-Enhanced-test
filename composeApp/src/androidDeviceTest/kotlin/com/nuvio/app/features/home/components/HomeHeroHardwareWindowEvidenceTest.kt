package com.nuvio.app.features.home.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.Rect
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.app.core.ui.glass.LiquidGlassMaterial
import com.nuvio.app.core.ui.glass.LiquidGlassSettings
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassSurfacesSettings
import com.nuvio.app.core.ui.glass.LocalLiquidGlassPreviewSettings
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceOverrides
import com.nuvio.app.core.ui.glass.LocalLiquidGlassPreviewOverrides
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidRefractionSupported
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Only available inside the explicit opt-in self-instrumenting research APK. */
class HomeHeroHardwareFixtureActivity : ComponentActivity()

/**
 * Explicit opt-in Android hardware-window research. No Robolectric, no
 * Compose synthetic clock, no View.draw/captureToImage, no discarded warmup.
 * A marker written into the same first submitted frame binds the real
 * Window PixelCopy result to the draw that requested it.
 *
 * API35 AOSP emulator evidence is Android HWUI, not a physical S25 GPU.
 * registerFrameCommitCallback means submitted, not physically presented.
 */
@RunWith(AndroidJUnit4::class)
class HomeHeroHardwareWindowEvidenceTest {
    private data class Recipe(val generation: Int, val height: Float, val amount: Float,
                              val mount: Int = 0, val preview: Boolean = false) {
        fun overrides() = LiquidGlassSurfaceOverrides(
            enabled = true, material = LiquidGlassMaterial.CLEAR,
            cornerRadiusPercent = 50f, tintOpacity = 0.08f,
            refractionHeightDp = height, refractionAmountDp = amount,
            withVibrancy = false, withHighlight = false, withShadow = false,
        )
    }
    private data class Marker(val serial: Int, val color: Int)
    private data class ImageFrame(val image: Bitmap, val regions: Map<String, Rect>, val marker: Int, val draws: Int, val rootDrawAtCommit: Int, val rootDrawAtCopy: Int, val expectedRootDraw: Int, val sourceMounts: Int)
    private class Request(val recipe: Recipe) {
        val done = CountDownLatch(1)
        var frame: ImageFrame? = null
        var error: String? = null
        var abandoned = false // accessed on main only
        var observer: ViewTreeObserver? = null
        var callback: Runnable? = null
        var registeredBitmap: Bitmap? = null
        var firstMarker: Marker? = null
        var expectedRootDraw = 0
    }

    /** All mutable request/layout/draw state is confined to the actual UI thread. */
    private class WindowProbe(private val activity: ComponentActivity) {
        val regions = mutableMapOf<String, Rect>()
        private var pending: Request? = null
        private var drawSequence = 0
        private var rootDraws = 0
        fun onRootDraw() { rootDraws++ }
        private var recording: Request? = null
        private var composed: Recipe? = null
        private var sourceReady = false
        private var mountedSource: HeroIndicatorProceduralBackdrop? = null
        private var sourceMounts = 0
        fun sourceAttached(source: HeroIndicatorProceduralBackdrop) {
            check(mountedSource == null || mountedSource === source)
            mountedSource = source
            sourceMounts++
        }
        fun compositionApplied(recipe: Recipe, source: HeroIndicatorProceduralBackdrop, ready: Boolean) {
            check(mountedSource == null || mountedSource === source)
            composed = recipe
            sourceReady = ready
        }

        fun arm(request: Request) {
            check(pending == null && recording == null)
            pending = request
        }

        fun abandon(request: Request) {
            request.abandoned = true
            if (pending === request) pending = null
            if (recording === request) recording = null
            val observer = request.observer
            val callback = request.callback
            if (observer != null && observer.isAlive && callback != null && observer.unregisterFrameCommitCallback(callback)) {
                request.registeredBitmap?.recycle()
                request.registeredBitmap = null
            }
            request.frame?.image?.recycle()
            request.frame = null
        }

        fun markerColor(recipe: Recipe, ready: Boolean): Int {
            val serial = ++drawSequence
            check(serial < 256)
            val color = AndroidColor.rgb(37 + recipe.generation, serial, if (ready) 199 else 200)
            val request = recording
            if (request != null && request.recipe == recipe && ready && request.firstMarker == null) {
                // Capture the FIRST actual recording for the armed pre-draw,
                // never relabel a subsequent draw as the first at commit time.
                request.firstMarker = Marker(serial, color)
            }
            return color
        }

        fun registerForPreDraw(view: View) {
            val request = pending ?: return
            if (request.recipe != composed || !sourceReady ||
                listOf(ROOT, MARKER, HERO).any { regions[it]?.isEmpty != false }) return
            pending = null
            check(recording == null)
            recording = request
            request.expectedRootDraw = rootDraws + 1
            check(view.isAttachedToWindow && view.isHardwareAccelerated)
            val source = Rect(checkNotNull(regions[ROOT]))
            val snapshot = regions.mapValues { (_, value) -> Rect(value) }
            val bitmap = Bitmap.createBitmap(source.width(), source.height(), Bitmap.Config.ARGB_8888)
            val handler = Handler(Looper.getMainLooper())
            // API35 ViewRootImpl captures ViewTreeObserver callbacks before
            // draw(); register in pre-draw, not inside the Canvas itself.
            val observer = view.viewTreeObserver
            request.observer = observer
            request.registeredBitmap = bitmap
            val callback = Runnable {
                request.callback = null
                request.registeredBitmap = null
                if (recording === request) recording = null
                if (request.abandoned) {
                    bitmap.recycle()
                    return@Runnable
                }
                val marker = request.firstMarker
                val commitRootDraw = rootDraws
                if (marker == null) {
                    bitmap.recycle()
                    request.error = "Frame commit did not record expected ready recipe: expected=${request.recipe}"
                    request.done.countDown()
                    return@Runnable
                }
                try {
                    PixelCopy.request(activity.window, source, bitmap, { result ->
                        if (request.abandoned) {
                            bitmap.recycle()
                        } else {
                            if (result == PixelCopy.SUCCESS) {
                                request.frame = ImageFrame(bitmap, snapshot, marker.color, marker.serial, commitRootDraw, rootDraws, request.expectedRootDraw, sourceMounts)
                            } else {
                                bitmap.recycle()
                                request.error = "PixelCopy result=$result"
                            }
                            request.done.countDown()
                        }
                    }, handler)
                } catch (failure: IllegalArgumentException) {
                    bitmap.recycle()
                    request.error = "PixelCopy rejected actual window: ${failure.message}"
                    request.done.countDown()
                }
            }
            request.callback = callback
            observer.registerFrameCommitCallback(callback)
        }
    }

    @Test
    fun firstSubmittedHardwareFramesRetainAndRefractActualHero() {
        assertTrue(Build.VERSION.SDK_INT == 35 && isLiquidGlassAvailable() && isLiquidRefractionSupported())
        val initial = Recipe(0, 3f, 0f)
        val current = mutableStateOf(initial)
        lateinit var probe: WindowProbe
        lateinit var output: File
        var unit = 0f
        val frames = mutableListOf<ImageFrame>()
        val evidenceErrors = mutableListOf<String>()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        check(instrumentation.targetContext.packageName == RESEARCH_PACKAGE &&
            instrumentation.context.packageName == RESEARCH_PACKAGE)
        val info = instrumentation.targetContext.applicationInfo
        check((info.flags and ApplicationInfo.FLAG_TEST_ONLY) != 0 &&
            (info.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0)
        check(instrumentation.targetContext.checkSelfPermission("android.permission.INTERNET") ==
            PackageManager.PERMISSION_DENIED)
        var priorMaster = false
        lateinit var priorSurfaces: LiquidGlassSurfacesSettings
        lateinit var beforePreview: LiquidGlassSurfacesSettings
        instrumentation.runOnMainSync {
            priorMaster = LiquidGlassSettings.enabled
            priorSurfaces = LiquidGlassSettings.surfaceOverrides
        }
        try {
            ActivityScenario.launch(HomeHeroHardwareFixtureActivity::class.java).use { scenario ->
                fun capture(recipe: Recipe, label: String, first: Boolean = false): ImageFrame {
                val request = Request(recipe)
                scenario.onActivity { activity ->
                    if (first) {
                        unit = activity.resources.displayMetrics.density
                        check(unit >= 2.5f)
                        // Exact private path only. No caller-provided filesystem path,
                        // shared storage, network or production user data.
                        output = File(activity.filesDir, "hero-window-evidence")
                        check(!output.exists() && output.mkdir())
                        probe = WindowProbe(activity)
                    }
                    probe.arm(request)
                    if (recipe.preview && !current.value.preview) {
                        beforePreview = LiquidGlassSettings.surfaceOverrides
                    }
                    LiquidGlassSettings.enabled = !recipe.preview
                    if (!recipe.preview) {
                        LiquidGlassSettings.surfaceOverrides = LiquidGlassSettings.surfaceOverrides.withSurface(
                            LiquidGlassSurface.HOME_HERO_INDICATOR, recipe.overrides(),
                        )
                    }
                    if (first) {
                        activity.setContent {
                            val frame = current.value
                            val view = LocalView.current
                            DisposableEffect(view) {
                                val listener = ViewTreeObserver.OnPreDrawListener {
                                    probe.registerForPreDraw(view)
                                    true
                                }
                                val drawListener = ViewTreeObserver.OnDrawListener { probe.onRootDraw() }
                                view.viewTreeObserver.addOnPreDrawListener(listener)
                                view.viewTreeObserver.addOnDrawListener(drawListener)
                                onDispose {
                                    if (view.viewTreeObserver.isAlive) {
                                        view.viewTreeObserver.removeOnPreDrawListener(listener)
                                        view.viewTreeObserver.removeOnDrawListener(drawListener)
                                    }
                                }
                            }
                            MaterialTheme(colorScheme = darkColorScheme()) {
                                val backdrop = rememberHeroIndicatorProceduralBackdrop { dimensions -> witness(dimensions) }
                                val ready = backdrop.isReady
                                DisposableEffect(backdrop) {
                                    probe.sourceAttached(backdrop)
                                    onDispose {}
                                }
                                SideEffect { probe.compositionApplied(frame, backdrop, ready) }
                                check(LocalLiquidGlassPreviewOverrides.current == null &&
                                    LocalLiquidGlassPreviewSettings.current == null)
                                Column(Modifier.width(320.dp).onGloballyPositioned {
                                    probe.regions[ROOT] = it.boundsInWindow().toIntRect()
                                }) {
                                    Canvas(Modifier.width(320.dp).height(8.dp).onGloballyPositioned {
                                        probe.regions[MARKER] = it.boundsInWindow().toIntRect()
                                    }) {
                                        val marker = probe.markerColor(frame, ready)
                                        drawRect(Color(marker))
                                    }
                                    CompositionLocalProvider(
                                        LocalLiquidGlassPreviewOverrides provides if (frame.preview) frame.overrides() else null,
                                    ) {
                                        Box(Modifier.width(320.dp).height(96.dp), contentAlignment = Alignment.Center) {
                                            Box(Modifier.matchParentSize().heroIndicatorProceduralSource(backdrop))
                                            Canvas(Modifier.matchParentSize()) { drawRect(Occluder) }
                                            // Test fresh oracle only: source, measured marker, and all
                                            // normal topology/recipe changes remain outside this key.
                                            key(frame.mount) {
                                                AccessibleHeroPageIndicator(
                                                    itemCount = 4, selectedIndex = 1, currentPage = { 1 }, currentOffset = { 0f },
                                                    contentLabel = "Featured items", positionLabel = "Page 2 of 4",
                                                    previousLabel = "Previous", nextLabel = "Next",
                                                    onSelect = {}, backdrop = backdrop, previewGlass = frame.preview,
                                                    modifier = Modifier.onGloballyPositioned {
                                                        probe.regions[HERO] = it.boundsInWindow().toIntRect()
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        current.value = recipe
                    }
                }
                if (!request.done.await(10, TimeUnit.SECONDS)) {
                    scenario.onActivity { probe.abandon(request) }
                    error("Timed out waiting for actual submitted Window PixelCopy: $label")
                }
                check(request.error == null) { request.error.orEmpty() }
                val result = checkNotNull(request.frame)
                frames += result
                File(output, "$label.png").outputStream().use {
                    check(result.image.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
                val root = result.regions.getValue(ROOT)
                val marker = result.regions.getValue(MARKER)
                val observed = result.image.getPixel(marker.centerX() - root.left, marker.centerY() - root.top)
                val trace = "HERO-WINDOW $label recipe=$recipe draw=${result.draws} rootDraw expected=${result.expectedRootDraw} commit=${result.rootDrawAtCommit} copy=${result.rootDrawAtCopy} sourceMounts=${result.sourceMounts} markerExpected=${result.marker} markerActual=$observed"
                println(trace)
                File(output, "trace.txt").appendText(trace + "\n")
                // A later/replayed screenshot cannot masquerade as the
                // original content-recorded frame selected by this callback.
                if (rgbDelta(observed, result.marker) > 3) {
                    evidenceErrors += "Actual PixelCopy did not preserve the exact first draw marker for $label"
                }
                if (result.rootDrawAtCommit != result.expectedRootDraw || result.rootDrawAtCopy != result.expectedRootDraw) {
                    evidenceErrors += "$label a later/absent actual root draw makes first-frame identity inconclusive"
                }
                if (result.sourceMounts != 1) {
                    evidenceErrors += "$label did not retain the same registered production source"
                }
                return result
            }
            try {
                val zero = capture(initial, "zero", first = true)
                val positive = capture(Recipe(1, 3f, 5f), "first-positive")
                val next = capture(Recipe(2, 3f, 5f), "next-real-frame")
                val fresh = capture(Recipe(3, 3f, 5f, mount = 1), "fresh-positive")
                val max = capture(Recipe(4, 4f, 8f, mount = 1), "positive-to-positive")
                val maxFresh = capture(Recipe(5, 4f, 8f, mount = 2), "fresh-max")
                val off = capture(Recipe(6, 4f, 0f, mount = 2), "zero-restored")
                val reenabled = capture(Recipe(7, 4f, 8f, mount = 2), "positive-reenabled")
                val previewZero = capture(Recipe(8, 3f, 0f, mount = 2, preview = true), "preview-master-off-zero")
                val previewPositive = capture(Recipe(9, 3f, 5f, mount = 2, preview = true), "preview-master-off-positive")
                val previewFresh = capture(Recipe(10, 3f, 5f, mount = 3, preview = true), "preview-master-off-fresh")
                scenario.onActivity {
                    assertTrue(!LiquidGlassSettings.enabled &&
                        LiquidGlassSettings.surfaceOverrides == beforePreview)
                }
                assertTrue(evidenceErrors.isEmpty(), evidenceErrors.joinToString("; "))
                for ((label, pair) in listOf(
                    "first" to (zero to positive), "next" to (zero to next),
                    "max" to (off to max), "reenabled" to (off to reenabled),
                    "master-off preview" to (previewZero to previewPositive),
                )) checkOptics(pair.first, pair.second, unit, label)
                for ((label, pair) in listOf(
                    "first" to (positive to fresh), "next" to (next to fresh),
                    "max" to (max to maxFresh), "reenabled" to (reenabled to maxFresh),
                    "zero restored" to (off to zero),
                    "master-off preview" to (previewPositive to previewFresh),
                )) assertTrue(equalOpticalInterior(pair.first, pair.second, unit),
                    "$label differs from actual fresh same-source optical interior")
                assertTrue(opticalInteriorDifference(positive, max, unit, threshold = 24) >= (unit * unit).toInt(),
                    "positive-to-positive recipe update must visibly change the actual optical interior")
            } finally {
                frames.forEach { it.image.recycle() }
            }
            }
        } finally {
            instrumentation.runOnMainSync {
                LiquidGlassSettings.surfaceOverrides = priorSurfaces
                LiquidGlassSettings.enabled = priorMaster
            }
        }
    }

    private fun indicatorRegion(frame: ImageFrame): Rect {
        val root = frame.regions.getValue(ROOT)
        return Rect(frame.regions.getValue(HERO)).apply { offset(-root.left, -root.top) }
    }

    private fun equalOpticalInterior(a: ImageFrame, b: ImageFrame, unit: Float): Boolean =
        opticalInteriorDifference(a, b, unit, threshold = 0) == 0

    private fun opticalInteriorDifference(a: ImageFrame, b: ImageFrame, unit: Float, threshold: Int): Int {
        val ar = indicatorRegion(a)
        val br = indicatorRegion(b)
        check(ar.width() == br.width() && ar.height() == br.height())
        val geometry = checkNotNull(heroIndicatorLensGeometry(4, 1, 0f, ar.width().toFloat(), unit, false))
        val left = (geometry.left + unit).toInt()
        val right = (geometry.right - unit).toInt()
        val top = ar.height() / 2 - (3f * unit).toInt()
        val bottom = ar.height() / 2 + (3f * unit).toInt()
        var changed = 0
        for (y in top until bottom) for (x in left until right) {
            if (rgbDelta(a.image.getPixel(ar.left + x, ar.top + y),
                    b.image.getPixel(br.left + x, br.top + y)) > threshold) changed++
        }
        return changed
    }

    private fun checkOptics(before: ImageFrame, after: ImageFrame, unit: Float, label: String) {
        val a = indicatorRegion(before)
        val b = indicatorRegion(after)
        check(a.width() == b.width() && a.height() == b.height())
        val geometry = checkNotNull(heroIndicatorLensGeometry(4, 1, 0f, b.width().toFloat(), unit, false))
        val span = geometry.left to geometry.right
        val left = (span.first + 4f * unit).toInt()
        val right = (span.second - 4f * unit).toInt()
        val centerX = (left + right) / 2
        val centerY = b.height() / 2
        val top = centerY - (3f * unit).toInt()
        val bottom = centerY + (3f * unit).toInt()
        fun sample(frame: ImageFrame, rect: Rect, x: Int, y: Int) = frame.image.getPixel(rect.left + x, rect.top + y)
        fun retained(frame: ImageFrame, rect: Rect): Boolean {
            val center = sample(frame, rect, centerX, centerY)
            if (AndroidColor.blue(center) <= AndroidColor.red(center) + 60) return false
            for (y in top until bottom) for (x in left until right) {
                val color = sample(frame, rect, x, y)
                if (AndroidColor.red(color) > 150 && AndroidColor.blue(color) > 150 && AndroidColor.green(color) < 90) return false
            }
            return true
        }
        var changed = 0
        var maximum = 0
        for (y in top until bottom) for (x in left until right) {
            val difference = rgbDelta(sample(before, a, x, y), sample(after, b, x, y))
            if (difference > 24) changed++
            maximum = maxOf(maximum, difference)
        }
        println("HERO-WINDOW $label zeroRetained=${retained(before,a)} positiveRetained=${retained(after,b)} changed=$changed max=$maximum")
        assertTrue(retained(before, a) && retained(after, b),
            "$label exposed the occluder or failed actual source retention")
        assertTrue(changed >= (unit * unit).toInt(), "$label did not genuinely refract actual source")
    }

    private companion object {
        const val ROOT = "root"
        const val MARKER = "marker"
        const val RESEARCH_PACKAGE = "com.nuvio.herooptics.research"
        const val HERO = "production-hero"
        val Occluder = Color(0xFFE000C0)

        fun androidx.compose.ui.geometry.Rect.toIntRect() =
            Rect(left.roundToInt(), top.roundToInt(), right.roundToInt(), bottom.roundToInt())

        fun rgbDelta(a: Int, b: Int) =
            abs(AndroidColor.red(a) - AndroidColor.red(b)) +
                abs(AndroidColor.green(a) - AndroidColor.green(b)) +
                abs(AndroidColor.blue(a) - AndroidColor.blue(b))

        fun DrawScope.witness(sourceSize: Size) {
            val center = sourceSize.height / 2f
            val split = sourceSize.width / 2f
            drawRect(Color(0xFF0055E0), size = sourceSize)
            drawRect(Color(0xFF009CA8), topLeft = Offset(split, 0f), size = Size(sourceSize.width - split, sourceSize.height))
            fun stripe(top: Float, bottom: Float, color: Color) {
                drawRect(color, topLeft = Offset(0f, center + top.dp.toPx()),
                    size = Size(sourceSize.width, (bottom - top).dp.toPx()))
            }
            stripe(-3.65f, -3.2f, Color(0xFFEDF216))
            stripe(-2.25f, -1.0f, Color(0xFFF4AE12))
            stripe(0.35f, 1.15f, Color(0xFFEDF216))
            stripe(2.1f, 3.05f, Color(0xFFF4AE12))
        }
    }
}
