package com.nuvio.app.features.home.components

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.BackdropFocusCache
import com.nuvio.app.core.ui.systemReduceMotionEnabled
import com.nuvio.app.features.home.MetaPreview
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Actual mixed-art witness for an animation-scale change during scheduled autoplay. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeHeroReduceMotionAutoplayInterruptionTest {
    private val scale = mutableFloatStateOf(0f)
    private val durationScale = object : MotionDurationScale {
        override val scaleFactor: Float get() = scale.floatValue
    }

    @get:Rule val compose = createComposeRule(effectContext = durationScale)
    private val files = mutableListOf<File>()

    @After
    fun removeFixtureCopies() { files.forEach { it.delete() } }

    @Test
    fun enteringReducedMotionDuringAutoplayLeavesOneSettledArtworkAndTitle() {
        assertFalse(systemReduceMotionEnabled)
        val firstUrl = localArt(0xFFB4142D.toInt())
        val secondUrl = localArt(0xFF144BB4.toInt())
        val items = listOf(
            MetaPreview(id = "motion-a", type = "movie", name = FIRST_TITLE, banner = firstUrl),
            MetaPreview(id = "motion-b", type = "movie", name = SECOND_TITLE, banner = secondUrl),
        )
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Box(Modifier.width(390.dp)) {
                    HomeHeroSection(items = items, trailerPlaybackEnabled = false,
                        modifier = Modifier.testTag(HERO))
                }
            }
        }
        compose.onNodeWithText(FIRST_TITLE).assertIsDisplayed()
        compose.waitUntil(10_000L) {
            compose.runOnIdle {
                BackdropFocusCache.get(firstUrl) != null && BackdropFocusCache.get(secondUrl) != null
            }
        }
        compose.mainClock.advanceTimeBy(600L)
        compose.mainClock.autoAdvance = false
        waitForPausedDraw()
        assertEquals("1 of 2", selectedState())
        val hero = compose.onNodeWithTag(HERO)
        val firstBlue = upperBlue("first-settled")

        // Establish both actually settled art references with reduced motion
        // using the production manual swipe path.
        hero.performTouchInput {
            down(Offset(width * 0.85f, height * 0.2f))
            moveTo(Offset(width * 0.20f, height * 0.2f))
            up()
        }
        compose.mainClock.advanceTimeBy(500L)
        waitForPausedDraw()
        assertEquals("2 of 2", selectedState())
        compose.onNodeWithText(SECOND_TITLE).assertIsDisplayed()
        val secondBlue = upperBlue("second-settled")
        assertTrue(secondBlue - firstBlue > 50, "Art mixture witness must distinguish the pages")
        hero.performTouchInput {
            down(Offset(width * 0.20f, height * 0.2f))
            moveTo(Offset(width * 0.85f, height * 0.2f))
            up()
        }
        compose.mainClock.advanceTimeBy(500L)
        waitForPausedDraw()
        assertEquals("1 of 2", selectedState())
        compose.onNodeWithText(FIRST_TITLE).assertIsDisplayed()
        assertTrue(abs(upperBlue("first-return-settled") - firstBlue) <= 4,
            "Manual return must settle the first artwork before starting autoplay")

        // Re-enable in place; no synthetic touch, direct page request or
        // separate animator is involved in the scheduled transition.
        compose.runOnIdle { scale.floatValue = 1f }
        compose.mainClock.advanceTimeByFrame()
        waitForPausedDraw()
        assertEquals("1 of 2", selectedState())
        val enabledAt = compose.mainClock.currentTime
        compose.mainClock.advanceTimeBy(7_500L)
        waitForPausedDraw()
        var witness: Float? = null
        var minBlue = Int.MAX_VALUE
        var maxBlue = Int.MIN_VALUE
        // Same 1,920 ms observation budget, now inspect every drawn frame
        // with automatic clock advancement still disabled.
        repeat(120) {
            if (witness != null) return@repeat
            compose.mainClock.advanceTimeBy(16L)
            waitForPausedDraw()
            val sample = upperBlue()
            minBlue = minOf(minBlue, sample)
            maxBlue = maxOf(maxBlue, sample)
            val mixture = (sample - firstBlue).toFloat() / (secondBlue - firstBlue)
            val elapsed = compose.mainClock.currentTime - enabledAt
            println("HERO-REDUCED-AUTOPLAY sample elapsedMs=$elapsed selected=${selectedState()} blue=$sample mixture=$mixture")
            if (mixture in 0.25f..0.75f) witness = mixture
        }
        if (witness == null) {
            upperBlue("missing-mixed-frame")
            println("HERO-REDUCED-AUTOPLAY no mixed frame: first=$firstBlue second=$secondBlue min=$minBlue max=$maxBlue elapsedMs=${compose.mainClock.currentTime - enabledAt}")
        }
        assertTrue(witness != null, "Autoplay did not actually enter a mixed artwork frame")
        val before = upperBlue("before-scale-zero")
        val beforeMixture = (before - firstBlue).toFloat() / (secondBlue - firstBlue)
        assertTrue(beforeMixture in 0.25f..0.75f, "Held frame must be genuinely fractional")

        compose.runOnIdle { scale.floatValue = 0f }
        compose.mainClock.advanceTimeByFrame()
        waitForPausedDraw()
        compose.mainClock.advanceTimeBy(800L)
        waitForPausedDraw()
        val after = upperBlue("after-scale-zero")
        val state = selectedState()
        val expectedBlue: Int
        when (state) {
            "1 of 2" -> {
                expectedBlue = firstBlue
                compose.onNodeWithText(FIRST_TITLE).assertIsDisplayed()
            }
            "2 of 2" -> {
                expectedBlue = secondBlue
                compose.onNodeWithText(SECOND_TITLE).assertIsDisplayed()
            }
            else -> error("Unexpected pagination state: $state")
        }
        println("HERO-REDUCED-AUTOPLAY before=$beforeMixture first=$firstBlue second=$secondBlue after=$after expected=$expectedBlue selected=$state")
        // A stopped pager must not leave the selected dot/title sitting on
        // a persistent partial blend. Either actual endpoint is legitimate.
        assertTrue(abs(after - expectedBlue) <= 4,
            "Settled selected artwork differs from actual endpoint: $after vs $expectedBlue")
        compose.mainClock.advanceTimeBy(10_000L)
        waitForPausedDraw()
        assertEquals(state, selectedState())
        assertTrue(abs(upperBlue("after-disabled-dwell") - expectedBlue) <= 4,
            "Autoplay must stay disabled after a live scale change")
    }

    private fun waitForPausedDraw() {
        val frameTime = compose.mainClock.currentTime
        compose.waitForIdle()
        assertEquals(frameTime, compose.mainClock.currentTime, "Awaiting Android draw advanced the paused clock")
    }

    private fun selectedState(): String {
        val frameTime = compose.mainClock.currentTime
        val state = compose.onNodeWithContentDescription("Featured titles")
            .fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        if (!compose.mainClock.autoAdvance) {
            assertEquals(frameTime, compose.mainClock.currentTime, "Reading semantics advanced the paused clock")
        }
        return state
    }

    private fun localArt(upper: Int): String {
        val width = 400
        val height = 600
        val pixels = IntArray(width * height) { index ->
            if (index / width < height * 0.58f) upper else 0xFF141319.toInt()
        }
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        return try {
            val file = File.createTempFile("hero-reduced-autoplay-", ".png", RuntimeEnvironment.getApplication().cacheDir)
            files += file
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            Uri.fromFile(file).toString()
        } finally { bitmap.recycle() }
    }

    private fun upperBlue(evidenceName: String? = null): Int {
        val frameTime = compose.mainClock.currentTime
        val bitmap = compose.onNodeWithTag(HERO).captureToImage().asAndroidBitmap()
        return try {
            if (!compose.mainClock.autoAdvance) {
                assertEquals(frameTime, compose.mainClock.currentTime, "Capturing artwork advanced the paused clock")
            }
            if (evidenceName != null && System.getenv("GITHUB_ACTIONS") == "true") {
                val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
                val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
                check(dir.mkdirs() || dir.isDirectory)
                File(dir, "home-hero-reduced-autoplay-$evidenceName.png").outputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }
            bitmap.getPixel(bitmap.width / 2, bitmap.height / 5) and 255
        } finally { bitmap.recycle() }
    }

    private companion object {
        const val HERO = "hero-reduced-autoplay"
        const val FIRST_TITLE = "IIII"
        const val SECOND_TITLE = "MMMM"
    }
}
