package com.nuvio.app.features.downloads

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.width
import androidx.compose.material3.MaterialTheme
import com.nuvio.app.core.ui.NuvioTheme
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h740dp-port")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SelectedStorageBarHostTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun fullVolumeHasNoInventedFreeSegmentAndRecordedLocationsRemainIndependent() {
        var cardBackground = 0
        compose.setContent {
            NuvioTheme(darkTheme = true) {
                val density = LocalDensity.current
                val background = MaterialTheme.colorScheme.surfaceContainer.toArgb()
                SideEffect { cardBackground = background }
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    SelectedStorageBarContent(selectedStoragePresentation(5_000L, DeviceStorageStats(1_000L, 0L)))
                }
            }
        }
        compose.onNodeWithTag("selected-storage-free").assertDoesNotExist()
        val bar = compose.onNodeWithTag("selected-storage-bar").assertIsDisplayed()
        val used = compose.onNodeWithTag("selected-storage-used").assertIsDisplayed()
        assertEquals(bar.getUnclippedBoundsInRoot().width, used.getUnclippedBoundsInRoot().width)
        assertReadableText("Selected storage", cardBackground)
        assertReadableText("Used or unavailable", cardBackground)
        assertReadableText("Available", cardBackground)
        assertReadableText("Recorded downloads (all locations)", cardBackground)
        capture("full-dark-phone200")
    }

    @Test
    fun selectedLocationChangeHidesOldStatsAndInactiveScreenDoesNotPoll() {
        val first = DownloadStorageLocationRequest("local-volume-a")
        val second = DownloadStorageLocationRequest("local-volume-b")
        val request = mutableStateOf<DownloadStorageLocationRequest?>(first)
        val active = mutableStateOf(true)
        val firstResult = CompletableDeferred<DeviceStorageStats>()
        val secondResult = CompletableDeferred<DeviceStorageStats>()
        val calls = AtomicInteger()
        var cardBackground = 0
        compose.setContent {
            NuvioTheme(darkTheme = false) {
                val density = LocalDensity.current
                val background = MaterialTheme.colorScheme.surfaceContainer.toArgb()
                SideEffect { cardBackground = background }
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    val stats = rememberSelectedStorageStats(
                        request.value, active.value, { request.value === it },
                    ) { location ->
                        calls.incrementAndGet()
                        when (location) {
                            first.locationUri -> firstResult.await()
                            second.locationUri -> secondResult.await()
                            else -> error("Unadmitted location")
                        }
                    }
                    SelectedStorageBarContent(selectedStoragePresentation(5_000L, stats))
                }
            }
        }
        compose.waitUntil(5_000) { calls.get() > 0 }
        compose.onNodeWithTag("selected-storage-bar").assertDoesNotExist()
        compose.runOnIdle { firstResult.complete(DeviceStorageStats(1_000L, 0L)) }
        compose.onNodeWithTag("selected-storage-used").assertIsDisplayed()
        compose.onNodeWithTag("selected-storage-free").assertDoesNotExist()

        compose.runOnIdle { request.value = second }
        compose.onNodeWithTag("selected-storage-bar").assertDoesNotExist()
        assertReadableText("Recorded downloads (all locations)", cardBackground)
        capture("unknown-light-phone200")
        compose.runOnIdle { secondResult.complete(DeviceStorageStats(8_000L, 2_000L)) }
        val bar = compose.onNodeWithTag("selected-storage-bar").assertIsDisplayed().getUnclippedBoundsInRoot()
        val used = compose.onNodeWithTag("selected-storage-used").assertIsDisplayed().getUnclippedBoundsInRoot()
        val free = compose.onNodeWithTag("selected-storage-free").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(abs(used.width.value - bar.width.value * 0.75f) <= 1f)
        assertTrue(abs(free.width.value - bar.width.value * 0.25f) <= 1f)
        assertReadableText("Used or unavailable", cardBackground)
        assertReadableText("Available", cardBackground)
        assertReadableText("Recorded downloads (all locations)", cardBackground)
        capture("partial-light-phone200")

        compose.runOnIdle { active.value = false }
        compose.onNodeWithTag("selected-storage-bar").assertDoesNotExist()
        val before = calls.get()
        compose.mainClock.advanceTimeBy(20_000L)
        compose.waitForIdle()
        assertEquals(before, calls.get(), "An inactive retained screen must not sample storage")
    }

    private fun assertReadableText(label: String, expectedBackground: Int) {
        val node = compose.onNodeWithText(label, substring = true, useUnmergedTree = true).assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse(layouts.single().hasVisualOverflow, "$label clips at large text")
        val image = node.captureToImage().asAndroidBitmap()
        try {
            val pixels = IntArray(image.width * image.height)
            image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
            val background = relativeLuminance(expectedBackground)
            val readableInk = pixels.count { pixel ->
                if (Color.alpha(pixel) != 255 || pixel == expectedBackground) false
                else {
                    val luminance = relativeLuminance(pixel)
                    (maxOf(luminance, background) + 0.05) /
                        (minOf(luminance, background) + 0.05) >= 4.5
                }
            }
            assertTrue(pixels.count { it == expectedBackground } >= maxOf(8, pixels.size / 100))
            assertTrue(readableInk >= maxOf(8, pixels.size / 100), "$label has insufficient actual readable ink")
        } finally { image.recycle() }
    }

    private fun relativeLuminance(pixel: Int): Double {
        fun linear(channel: Int): Double {
            val component = channel / 255.0
            return if (component <= 0.04045) component / 12.92 else
                ((component + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear(Color.red(pixel)) + 0.7152 * linear(Color.green(pixel)) +
            0.0722 * linear(Color.blue(pixel))
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val image = compose.onNodeWithTag("selected-storage-card").captureToImage().asAndroidBitmap()
        try {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            File(dir, "selected-storage-$name.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { image.recycle() }
    }
}
