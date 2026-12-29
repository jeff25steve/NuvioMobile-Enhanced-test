package com.nuvio.app.features.home.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.Rect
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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.lens
import com.nuvio.app.core.ui.glass.LiquidGlassMaterial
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
    private data class Recipe(val generation: Int, val height: Float, val amount: Float, val mount: Int = 0)
    private data class Applied(val heightPx: Float, val amountPx: Float, val hasEffect: Boolean)
    private data class Marker(val serial: Int, val color: Int)
    private data class ImageFrame(val image: Bitmap, val regions: Map<String, Rect>, val marker: Int, val draws: Int, val rootDrawAtCommit: Int, val rootDrawAtCopy: Int, val expectedRootDraw: Int, val rawApplied: Applied?)
    private class Request(val recipe: Recipe) {
        val done = CountDownLatch(1)
        var frame: ImageFrame? = null
        var error: String? = null
        var abandoned = false // accessed on main only
        var observer: ViewTreeObserver? = null
        var callback: Runnable? = null
        var registeredBitmap: Bitmap? = null
        var firstMarker: Marker? = null
        var applied: Applied? = null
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
        private var rawApplied: Applied? = null

        fun recordRawApplied(recipe: Recipe, value: Applied) {
            rawApplied = value
            val request = recording ?: return
            if (request.recipe == recipe && request.applied == null) request.applied = value
        }

        fun compositionApplied(recipe: Recipe, ready: Boolean) {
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
            if (request.recipe != composed || !sourceReady) return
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
                val applied = request.applied ?: rawApplied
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
                                request.frame = ImageFrame(bitmap, snapshot, marker.color, marker.serial, commitRootDraw, rootDraws, request.expectedRootDraw, applied)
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
    fun firstSubmittedHardwareFramesRetainAndRefractBothSources() {
        assertTrue(Build.VERSION.SDK_INT == 35 && isLiquidGlassAvailable() && isLiquidRefractionSupported())
        val initial = Recipe(0, 3f, 0f)
        val current = mutableStateOf(initial)
        lateinit var probe: WindowProbe
        lateinit var output: File
        var unit = 0f
        val frames = mutableListOf<ImageFrame>()
        val evidenceErrors = mutableListOf<String>()
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            fun capture(recipe: Recipe, label: String, first: Boolean = false): ImageFrame {
                val request = Request(recipe)
                scenario.onActivity { activity ->
                    if (first) {
                        unit = activity.resources.displayMetrics.density
                        check(unit >= 2.5f)
                        val outputDir = checkNotNull(InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")) {
                            "Instrumented test must supply the AGP additionalTestOutputDir for raw evidence"
                        }
                        output = File(outputDir, "hero-window-evidence")
                        check(output.mkdirs() || output.isDirectory)
                        probe = WindowProbe(activity)
                    }
                    probe.arm(request)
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
                                key(frame.mount) {
                                val backdrop = rememberHeroIndicatorProceduralBackdrop { dimensions -> witness(dimensions) }
                                val ready = backdrop.isReady
                                SideEffect { probe.compositionApplied(frame, ready) }
                                Column(Modifier.width(320.dp).onGloballyPositioned {
                                    probe.regions[ROOT] = it.boundsInWindow().toIntRect()
                                }) {
                                    Canvas(Modifier.width(320.dp).height(8.dp).onGloballyPositioned {
                                        probe.regions[MARKER] = it.boundsInWindow().toIntRect()
                                    }) {
                                        val marker = probe.markerColor(frame, ready)
                                        drawRect(Color(marker))
                                    }
                                        val raw = rememberCanvasBackdrop { witness(size) }
                                        Box(Modifier.width(320.dp).height(32.dp), contentAlignment = Alignment.Center) {
                                            Canvas(Modifier.matchParentSize()) { drawRect(Occluder) }
                                            Box(Modifier.width(32.dp).height(8.dp).onGloballyPositioned {
                                                probe.regions[RAW] = it.boundsInWindow().toIntRect()
                                            }.drawPlainBackdrop(backdrop = raw, shape = { CircleShape }, effects = {
                                                val height = frame.height.dp.toPx()
                                                val amount = frame.amount.dp.toPx()
                                                if (amount > 0 && size.isSpecified) lens(height, amount)
                                                if (size.isSpecified) probe.recordRawApplied(frame, Applied(height, amount, renderEffect != null))
                                            }))
                                        }
                                        CompositionLocalProvider(
                                            LocalLiquidGlassPreviewOverrides provides LiquidGlassSurfaceOverrides(
                                                enabled = true, material = LiquidGlassMaterial.CLEAR,
                                                cornerRadiusPercent = 50f, tintOpacity = 0.08f,
                                                refractionHeightDp = frame.height, refractionAmountDp = frame.amount,
                                                withVibrancy = false, withHighlight = false, withShadow = false,
                                            )
                                        ) {
                                            Box(Modifier.width(320.dp).height(96.dp), contentAlignment = Alignment.Center) {
                                                Box(Modifier.matchParentSize().heroIndicatorProceduralSource(backdrop))
                                                Canvas(Modifier.matchParentSize()) { drawRect(Occluder) }
                                                AccessibleHeroPageIndicator(
                                                    itemCount = 4, selectedIndex = 1, currentPage = { 1 }, currentOffset = { 0f },
                                                    contentLabel = "Featured items", positionLabel = "Page 2 of 4",
                                                    previousLabel = "Previous", nextLabel = "Next",
                                                    onSelect = {}, backdrop = backdrop, previewGlass = true,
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
                println("HERO-WINDOW $label recipe=$recipe draw=${result.draws} rootDraw expected=${result.expectedRootDraw} commit=${result.rootDrawAtCommit} copy=${result.rootDrawAtCopy} actualRaw=${result.rawApplied} markerExpected=${result.marker} markerActual=$observed")
                // A later/replayed screenshot cannot masquerade as the
                // original content-recorded frame selected by this callback.
                if (rgbDelta(observed, result.marker) > 3) {
                    evidenceErrors += "Actual PixelCopy did not preserve the exact first draw marker for $label"
                }
                if (result.rootDrawAtCommit != result.expectedRootDraw || result.rootDrawAtCopy != result.expectedRootDraw) {
                    evidenceErrors += "$label a later/absent actual root draw makes first-frame identity inconclusive"
                }
                val expected = Applied(recipe.height * unit, recipe.amount * unit, recipe.amount > 0)
                if (result.rawApplied != expected) {
                    evidenceErrors += "$label actual direct recipe=${result.rawApplied} expected=$expected"
                }
                return result
            }
            try {
                val zero = capture(initial, "zero", first = true)
                val positive = capture(Recipe(1, 3f, 5f), "first-positive")
                val next = capture(Recipe(2, 3f, 5f), "next-real-frame")
                val maxZero = capture(Recipe(3, 4f, 0f), "max-zero")
                val max = capture(Recipe(4, 4f, 8f), "max-positive")
                val reconfigured = capture(Recipe(5, 3f, 5f), "positive-to-positive")
                val mounted = capture(Recipe(6, 3f, 5f, mount = 1), "initial-positive-new-mount")
                assertTrue(evidenceErrors.isEmpty(), evidenceErrors.joinToString("; "))
                for ((label, pair) in listOf(
                    "first" to (zero to positive), "next" to (zero to next),
                    "max" to (maxZero to max), "reconfigured" to (zero to reconfigured),
                    "mount" to (zero to mounted),
                )) for (tag in listOf(RAW, HERO)) {
                    checkOptics(pair.first, pair.second, tag, unit, label)
                }
            } finally {
                frames.forEach { it.image.recycle() }
            }
        }
    }

    private fun checkOptics(before: ImageFrame, after: ImageFrame, tag: String, unit: Float, label: String) {
        fun region(frame: ImageFrame): Rect {
            val root = frame.regions.getValue(ROOT)
            return Rect(frame.regions.getValue(tag)).apply { offset(-root.left, -root.top) }
        }
        val a = region(before)
        val b = region(after)
        check(a.width() == b.width() && a.height() == b.height())
        val span = if (tag == HERO) {
            val geometry = checkNotNull(heroIndicatorLensGeometry(4, 1, 0f, b.width().toFloat(), unit, false))
            geometry.left to geometry.right
        } else 0f to b.width().toFloat()
        val left = (span.first + 4f * unit).toInt()
        val right = (span.second - 4f * unit).toInt()
        val centerX = if (tag == RAW) ((left + right) / 2f - 3f * unit).toInt() else (left + right) / 2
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
        println("HERO-WINDOW $label $tag zeroRetained=${retained(before,a)} positiveRetained=${retained(after,b)} changed=$changed max=$maximum")
        assertTrue(retained(before, a) && retained(after, b),
            "$label $tag exposed the occluder or failed actual source retention")
        assertTrue(changed >= (unit * unit).toInt(), "$label $tag did not genuinely refract actual source")
    }

    private companion object {
        const val ROOT = "root"
        const val MARKER = "marker"
        const val RAW = "direct-kyant"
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
