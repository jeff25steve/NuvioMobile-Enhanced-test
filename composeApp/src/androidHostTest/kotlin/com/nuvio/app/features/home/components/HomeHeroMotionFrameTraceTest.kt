package com.nuvio.app.features.home.components

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.BackdropFocusCache
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.features.home.MetaPreview
import java.io.File
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Strict actual-render qualification of single-owner title handoff and
 * readable glyph identity through the existing pager's midpoint. The local
 * flat colors isolate the motion measurement; they are not visual art examples.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeHeroMotionFrameTraceTest {
    @get:Rule val compose = createComposeRule()
    private val files = mutableListOf<File>()
    private var opened: String? = null

    @After
    fun removeFixtureCopies() { files.forEach { it.delete() } }

    @Test
    fun preservesReadableSelectedTitleInkAndActionDuringSwipeAndReversal() {
        val firstUrl = localArt(0xFFB4142D.toInt())
        val secondUrl = localArt(0xFF144BB4.toInt())
        val items = listOf(
            MetaPreview(id = "motion-a", type = "movie", name = FIRST_TITLE, banner = firstUrl),
            MetaPreview(id = "motion-b", type = "movie", name = SECOND_TITLE, banner = secondUrl),
        )
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                // Disable only scheduled autoplay so a trace cannot run the
                // next unrelated transition while the title ink is captured.
                CompositionLocalProvider(LocalScreenActive provides false) {
                    Box(Modifier.width(390.dp)) {
                        HomeHeroSection(items = items, trailerPlaybackEnabled = false,
                            modifier = Modifier.testTag(HERO), onItemClick = { opened = it.id })
                    }
                }
            }
        }
        compose.onNodeWithText(FIRST_TITLE).assertIsDisplayed()
        // Focus is a consequence of the visible painter's successful decode/analysis.
        // Preloading the adjacent URL does not promise that its hidden painter has
        // already published a focus profile. Qualify each page while it is selected,
        // under the original single ten-second wall-readiness budget.
        val readinessDeadline = System.nanoTime() + 10_000_000_000L
        awaitSelectedArtwork("first", firstUrl, secondUrl, FIRST_RGB, readinessDeadline)
        compose.mainClock.advanceTimeBy(600L)
        compose.mainClock.autoAdvance = false
        val hero = compose.onNodeWithTag(HERO)
        val root = hero.fetchSemanticsNode().boundsInRoot
        val firstBounds = compose.onNodeWithText(FIRST_TITLE).fetchSemanticsNode().boundsInRoot
        val first = capture("first-settled")

        // Establish the other actual settled title/art baseline.
        hero.performTouchInput {
            down(Offset(width * 0.85f, height * 0.2f))
            moveTo(Offset(width * 0.20f, height * 0.2f))
            up()
        }
        compose.mainClock.advanceTimeBy(2_000L)
        compose.waitForIdle()
        compose.onNodeWithText(SECOND_TITLE).assertIsDisplayed()
        // The swipe is already settled and autoplay is disabled. Allow only this
        // baseline setup to idle through a late decode/focus frame, then pause
        // again before any measured gesture samples.
        try {
            awaitSelectedArtwork("second", secondUrl, firstUrl, SECOND_RGB, readinessDeadline)
        } catch (failure: Throwable) {
            first.recycle()
            throw failure
        }
        compose.onNodeWithText(SECOND_TITLE).assertIsDisplayed()
        val secondBounds = compose.onNodeWithText(SECOND_TITLE).fetchSemanticsNode().boundsInRoot
        val second = capture("second-settled")
        try {
            assertEquals(FIRST_RGB, upperRgb(first), "First actual settled artwork")
            assertEquals(SECOND_RGB, upperRgb(second), "Second actual settled artwork")
            // The local flat-color scene must stay unpainted across its clear
            // upper field, not just at one center pixel. A native press ripple
            // can spread across the previous swipe origin after center readiness.
            assertClearUpperField(first, FIRST_RGB, "first")
            assertClearUpperField(second, SECOND_RGB, "second")
            val region = Rect(
                left = minOf(firstBounds.left, secondBounds.left) - root.left - root.width * 0.10f,
                top = minOf(firstBounds.top, secondBounds.top) - root.top,
                right = maxOf(firstBounds.right, secondBounds.right) - root.left + root.width * 0.10f,
                bottom = maxOf(firstBounds.bottom, secondBounds.bottom) - root.top,
            )
            val firstInk = titleInk(first, region)
            val secondInk = titleInk(second, region)
            assertTrue(firstInk.readable > 0 && secondInk.readable > 0, "Both settled titles must have actual readable ink")
            val firstMask = titleMask(first, region)
            val secondMask = titleMask(second, region)
            // Maximum polynomial displacement is .01125W. Include two pixels
            // of subpixel/antialiasing tolerance, not a free arbitrary shift.
            val searchPx = ceil(root.width * 0.01125f).toInt() + 2
            val templateOverlap = bestDice(firstMask, secondMask, searchPx)
            assertTrue(templateOverlap < 0.5f,
                "Settled IIII/MMMM raster templates must be distinguishable: $templateOverlap")
            val minimumMatch = (1f + templateOverlap) / 2f
            val firstBlue = upperBlue(first)
            val secondBlue = upperBlue(second)
            assertTrue(secondBlue - firstBlue > 50, "Art mixture witness must distinguish the pages")

            // Reset to the first actual page and sample a single ongoing touch
            // rather than issuing independent swipes or animation timers.
            hero.performTouchInput {
                down(Offset(width * 0.20f, height * 0.2f))
                moveTo(Offset(width * 0.85f, height * 0.2f))
                up()
            }
            compose.mainClock.advanceTimeBy(2_000L)
            compose.waitForIdle()
            compose.onNodeWithText(FIRST_TITLE).assertIsDisplayed()
            hero.performTouchInput { down(Offset(width * 0.85f, height * 0.2f)) }
            try {
                val forwardMixtures = mutableListOf<Float>()
                for ((name, xFraction) in listOf(
                    "forward-32" to 0.53f,
                    "forward-40" to 0.45f,
                    "forward-45" to 0.40f,
                    "forward-50" to 0.35f,
                    "forward-55" to 0.30f,
                    "forward-60" to 0.25f,
                    "forward-68" to 0.17f,
                    "reverse-40" to 0.45f,
                )) {
                    hero.performTouchInput { moveTo(Offset(width * xFraction, height * 0.2f)) }
                    compose.mainClock.advanceTimeByFrame()
                    compose.waitForIdle()
                    val bitmap = capture(name)
                    try {
                        val observedBlueMixture = (upperBlue(bitmap) - firstBlue).toFloat() /
                            (secondBlue - firstBlue)
                        if (name.startsWith("forward")) forwardMixtures += observedBlueMixture
                        val actualInk = titleInk(bitmap, region)
                        val firstActive = compose.onAllNodes(hasText(FIRST_TITLE) and hasClickAction())
                            .fetchSemanticsNodes().isNotEmpty()
                        val secondActive = compose.onAllNodes(hasText(SECOND_TITLE) and hasClickAction())
                            .fetchSemanticsNodes().isNotEmpty()
                        assertTrue(firstActive != secondActive, "Only one title action may own this frame")
                        compose.runOnIdle { opened = null }
                        compose.onNode((hasText(FIRST_TITLE) or hasText(SECOND_TITLE)) and hasClickAction())
                            .performSemanticsAction(SemanticsActions.OnClick)
                        val expected = if (firstActive) "motion-a" else "motion-b"
                        compose.runOnIdle { assertEquals(expected, opened) }
                        val actualMask = titleMask(bitmap, region)
                        val selectedMask = if (firstActive) firstMask else secondMask
                        val otherMask = if (firstActive) secondMask else firstMask
                        val selectedInk = if (firstActive) firstInk else secondInk
                        val selectedMatch = bestDice(actualMask, selectedMask, searchPx)
                        val otherMatch = bestDice(actualMask, otherMask, searchPx)
                        println("HERO-MOTION-TRACE $name observedBlueMixture=$observedBlueMixture ink=$actualInk settledInk=$selectedInk action=$expected selectedMatch=$selectedMatch otherMatch=$otherMatch baselineOverlap=$templateOverlap")
                        // Actual high-contrast ink must match the one actionable
                        // title rather than merely showing some bright pixels.
                        // Small subpixel shifts can change edge coverage; reject
                        // blank/ghost titles while allowing ordinary rasterization.
                        assertTrue(actualInk.readable >= selectedInk.readable * 0.75f,
                            "$name selected title loses readable glyph ink: $actualInk vs $selectedInk")
                        assertTrue(selectedMatch >= minimumMatch && selectedMatch > otherMatch,
                            "$name visible glyph identity differs from owner: own=$selectedMatch competing=$otherMatch minimum=$minimumMatch")
                    } finally { bitmap.recycle() }
                }
                // Validate the diagnostic actually sampled both shoulders and
                // the visual mixture boundary. A nominal pointer distance by
                // itself would not prove the pager reached its midpoint.
                assertTrue(forwardMixtures.any { it in 0.30f..0.45f } &&
                    forwardMixtures.any { it in 0.45f..0.55f } &&
                    forwardMixtures.any { it in 0.55f..0.70f },
                    "Trace did not cover both shoulders and midpoint: $forwardMixtures")
            } finally {
                hero.performTouchInput { cancel() }
                compose.mainClock.advanceTimeBy(1_000L)
                compose.waitForIdle()
            }
            compose.onNodeWithText(FIRST_TITLE).assertIsDisplayed()
            // Removing the duplicate full-bleed artwork indication must not
            // remove its real touch navigation, or replace the title's action.
            compose.runOnIdle { opened = null }
            hero.performTouchInput { click(Offset(width * 0.5f, height * 0.2f)) }
            compose.waitForIdle()
            compose.runOnIdle { assertEquals("motion-a", opened) }
            compose.runOnIdle { opened = null }
            compose.onNode(hasText(FIRST_TITLE) and hasClickAction())
                .performSemanticsAction(SemanticsActions.OnClick)
            compose.runOnIdle { assertEquals("motion-a", opened) }
        } finally {
            first.recycle()
            second.recycle()
        }
    }

    private fun localArt(upper: Int): String {
        val width = 400
        val height = 600
        val pixels = IntArray(width * height) { index ->
            if (index / width < height * 0.58f) upper else 0xFF141319.toInt()
        }
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        return try {
            val file = File.createTempFile("hero-motion-", ".png", RuntimeEnvironment.getApplication().cacheDir)
            files += file
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            Uri.fromFile(file).toString()
        } finally { bitmap.recycle() }
    }

    private fun awaitSelectedArtwork(
        stage: String,
        selectedUrl: String,
        adjacentUrl: String,
        expectedRgb: Int,
        deadlineNanos: Long,
    ) {
        val wasAutoAdvance = compose.mainClock.autoAdvance
        compose.mainClock.autoAdvance = true
        try {
            val remainingMillis = (deadlineNanos - System.nanoTime()) / 1_000_000L
            check(remainingMillis > 0) { "Selected artwork setup exhausted the original readiness budget" }
            compose.waitUntil(remainingMillis) {
                val focused = compose.runOnIdle { BackdropFocusCache.get(selectedUrl) != null }
                if (!focused) false else {
                    val bitmap = compose.onNodeWithTag(HERO).captureToImage().asAndroidBitmap()
                    try { upperRgb(bitmap) == expectedRgb } finally { bitmap.recycle() }
                }
            }
            val adjacentFocus = compose.runOnIdle { BackdropFocusCache.get(adjacentUrl) != null }
            println("HERO-MOTION-READINESS stage=$stage selectedFocus=true adjacentFocus=$adjacentFocus renderedRgb=0x${expectedRgb.toString(16)}")
        } catch (failure: Throwable) {
            val selectedFocus = runCatching { compose.runOnIdle { BackdropFocusCache.get(selectedUrl) != null } }.getOrNull()
            val adjacentFocus = runCatching { compose.runOnIdle { BackdropFocusCache.get(adjacentUrl) != null } }.getOrNull()
            val diagnostic = runCatching {
                val bitmap = capture("readiness-failed-$stage")
                try { "0x${upperRgb(bitmap).toString(16)}" } finally { bitmap.recycle() }
            }.getOrElse { "capture failed: ${it.javaClass.simpleName}" }
            println("HERO-MOTION-READINESS stage=$stage selectedFocus=$selectedFocus adjacentFocus=$adjacentFocus renderedRgb=$diagnostic expectedRgb=0x${expectedRgb.toString(16)}")
            throw failure
        } finally {
            compose.mainClock.autoAdvance = wasAutoAdvance
        }
        compose.waitForIdle()
    }

    private fun assertClearUpperField(bitmap: Bitmap, expectedRgb: Int, stage: String) {
        // This is the flat-color fixture's clear scene, away from both the
        // status-bar scrim and the lower artwork/text fade.
        val left = bitmap.width * 10 / 100
        val right = bitmap.width * 90 / 100
        val top = bitmap.height * 12 / 100
        val bottom = bitmap.height * 28 / 100
        var mismatches = 0
        var firstMismatch = ""
        for (y in top until bottom) for (x in left until right) {
            val actual = bitmap.getPixel(x, y) and 0xFFFFFF
            if (actual != expectedRgb) {
                if (mismatches == 0) firstMismatch = "($x,$y)=0x${actual.toString(16)}"
                mismatches++
            }
        }
        assertEquals(0, mismatches,
            "$stage settled upper scene changed: $firstMismatch; ${(right - left) * (bottom - top)} sampled pixels")
    }

    private fun upperRgb(bitmap: Bitmap): Int =
        bitmap.getPixel(bitmap.width / 2, bitmap.height / 5) and 0xFFFFFF

    private fun upperBlue(bitmap: Bitmap): Int = upperRgb(bitmap) and 255

    private data class Ink(val visible: Int, val readable: Int)

    private fun luminance(pixel: Int): Double {
        fun channel(value: Int): Double {
            val encoded = value / 255.0
            return if (encoded <= 0.04045) encoded / 12.92 else
                ((encoded + 0.055) / 1.055).pow(2.4)
        }
        return channel(pixel ushr 16 and 255) * 0.2126 +
            channel(pixel ushr 8 and 255) * 0.7152 +
            channel(pixel and 255) * 0.0722
    }

    private data class TitleMask(val width: Int, val height: Int, val pixels: BooleanArray, val count: Int)

    private fun titleMask(bitmap: Bitmap, region: Rect): TitleMask {
        val left = floor(region.left).toInt().coerceIn(0, bitmap.width)
        val right = ceil(region.right).toInt().coerceIn(left, bitmap.width)
        val top = floor(region.top).toInt().coerceIn(0, bitmap.height)
        val bottom = ceil(region.bottom).toInt().coerceIn(top, bitmap.height)
        val width = right - left
        val height = bottom - top
        val pixels = BooleanArray(width * height)
        var count = 0
        for (y in top until bottom) {
            val background = luminance(bitmap.getPixel(0, y))
            for (x in left until right) {
                val foreground = luminance(bitmap.getPixel(x, y))
                if (foreground > background && (foreground + 0.05) / (background + 0.05) >= 4.5) {
                    pixels[(y - top) * width + x - left] = true
                    count++
                }
            }
        }
        return TitleMask(width, height, pixels, count)
    }

    private fun bestDice(a: TitleMask, b: TitleMask, searchPx: Int): Float {
        assertEquals(a.width, b.width)
        assertEquals(a.height, b.height)
        if (a.count == 0 || b.count == 0) return 0f
        var best = 0
        for (shift in -searchPx..searchPx) {
            var overlap = 0
            for (y in 0 until a.height) for (x in 0 until a.width) {
                val targetX = x + shift
                if (targetX in 0 until b.width &&
                    a.pixels[y * a.width + x] && b.pixels[y * b.width + targetX]) overlap++
            }
            best = maxOf(best, overlap)
        }
        return 2f * best / (a.count + b.count)
    }

    private fun titleInk(bitmap: Bitmap, region: Rect): Ink {
        var visible = 0
        var readable = 0
        val left = floor(region.left).toInt().coerceIn(0, bitmap.width)
        val right = ceil(region.right).toInt().coerceIn(left, bitmap.width)
        val top = floor(region.top).toInt().coerceIn(0, bitmap.height)
        val bottom = ceil(region.bottom).toInt().coerceIn(top, bitmap.height)
        for (y in top until bottom) {
            // Both local art fixtures have the same dark lower area. Read
            // this row's actual background outside the centered title.
            val background = luminance(bitmap.getPixel(0, y))
            for (x in left until right) {
                val foreground = luminance(bitmap.getPixel(x, y))
                if (foreground <= background) continue
                val ratio = (foreground + 0.05) / (background + 0.05)
                if (ratio >= 1.5) visible++
                if (ratio >= 4.5) readable++
            }
        }
        // Separate detectable ink from small-text contrast in diagnostics;
        // the trace separately requires this selected title's readable ink.
        return Ink(visible, readable)
    }

    private fun capture(name: String): Bitmap {
        val image = compose.onNodeWithTag(HERO).captureToImage().asAndroidBitmap()
        if (System.getenv("GITHUB_ACTIONS") == "true") {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            File(dir, "home-hero-motion-trace-$name.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
        return image
    }

    private companion object {
        const val HERO = "hero-motion-trace"
        const val FIRST_TITLE = "IIII"
        const val SECOND_TITLE = "MMMM"
        // Actual prior native baseline captures: exact flat upper scene pixels,
        // not an arbitrary brightness threshold.
        const val FIRST_RGB = 0xB4142D
        const val SECOND_RGB = 0x144BB4
    }
}
