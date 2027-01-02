package com.nuvio.app.features.player.seekpreview

import android.app.Application
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpace
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class SeekPreviewDeferredReleaseTest {
    @Test
    fun draggingBackPrefersThePrecedingSceneOverACloserFutureKeyframe() = runTest {
        withController { controller, source ->
            controller.request(60_000L, 120_000L)
            val previous = TestFrame()
            source.emit(60_000L, previous, null)
            controller.request(90_000L, 120_000L)
            source.emit(90_000L, TestFrame(), null)

            controller.request(89_000L, 120_000L)
            assertSame(previous, controller.frame?.bitmap)
            source.emit(90_000L, TestFrame(), null)
            assertSame(previous, controller.frame?.bitmap)
            val closer = TestFrame()
            source.emit(88_000L, closer, null)
            assertSame(closer, controller.frame?.bitmap)

            controller.request(0L, 120_000L)
            assertEquals(null, controller.frame)
        }
    }

    @Test
    fun lateFutureKeyframeCannotCancelRefinementAfterRewind() = runTest {
        withController { controller, source ->
            controller.request(90_000L, 120_000L)
            source.emit(60_000L, TestFrame(), null)
            controller.request(89_000L, 120_000L)
            source.emit(90_000L, TestFrame(), null)

            advanceTimeBy(160L)
            runCurrent()
            assertEquals(listOf(89_000L), source.positions)
            assertEquals(listOf(320), source.decodeWidths)
            assertSame(source.result, controller.frame?.bitmap)
        }
    }

    @Test
    fun forwardSmallStepRetainsAnAcceptedPrecisePictureButReversalRejectsIt() = runTest {
        withController { controller, source ->
            // Native precision accepts up to at least 50ms after the requested instant.
            source.resultPresentationOffsetUs = 50_000L
            controller.request(89_000L, 120_000L)
            source.emit(60_000L, TestFrame(), null)
            advanceTimeBy(160L)
            runCurrent()
            assertEquals(89_050L, controller.frame?.positionMs)
            assertSame(source.result, controller.frame?.bitmap)

            controller.request(89_020L, 120_000L)
            assertSame(source.result, controller.frame?.bitmap)
            val preceding = TestFrame()
            source.emit(88_980L, preceding, null)
            assertSame(source.result, controller.frame?.bitmap)

            controller.request(89_010L, 120_000L)
            assertSame(preceding, controller.frame?.bitmap)
            assertEquals(88_980L, controller.frame?.positionMs)
        }
    }

    @Test
    fun successfulReleasedDeferredPrecisionRearmsIdleReleaseExactlyOnce() = runTest {
        withController { controller, source ->
            controller.playbackBuffering = true
            controller.request(50_000L, 120_000L)
            source.emit(20_000L, TestFrame(), null)
            controller.endScrub()
            controller.playbackBuffering = false
            advanceTimeBy(749L)
            runCurrent()
            assertEquals(0, source.opens)
            advanceTimeBy(1L)
            runCurrent()
            assertEquals(listOf(50_000L), source.positions)
            assertIdleReleaseOnce(source)
        }
    }

    @Test
    fun blankReleasedDeferredPrecisionStillRearmsIdleReleaseWithoutReplacingNativeFrame() = runTest {
        withController { controller, source ->
            controller.playbackBuffering = true
            controller.request(50_000L, 120_000L)
            val native = TestFrame()
            source.emit(20_000L, native, null)
            source.result = TestFrame(color = 0xff000000.toInt())
            controller.endScrub()
            controller.playbackBuffering = false
            advanceTimeBy(750L)
            runCurrent()
            assertEquals(listOf(50_000L), source.positions)
            assertSame(native, controller.frame?.bitmap)
            assertIdleReleaseOnce(source)
        }
    }

    @Test
    fun activeScrubDoesNotReleaseUntilNormalEndScrub() = runTest {
        withController { controller, source ->
            controller.playbackBuffering = true
            controller.request(50_000L, 120_000L)
            source.emit(20_000L, TestFrame(), null)
            controller.playbackBuffering = false
            advanceTimeBy(910L)
            runCurrent()
            assertEquals(listOf(50_000L), source.positions)
            advanceTimeBy(30_000L)
            runCurrent()
            assertEquals(0, source.closes)
            controller.endScrub()
            assertIdleReleaseOnce(source)
        }
    }

    @Test
    fun freshUserScrubCanReplaceDeferredTargetBeforeSettleDeadline() = runTest {
        withController { controller, source ->
            controller.playbackBuffering = true
            controller.request(50_000L, 120_000L)
            source.emit(20_000L, TestFrame(), null)
            controller.endScrub()
            controller.playbackBuffering = false
            controller.request(70_000L, 120_000L)
            advanceTimeBy(160L)
            runCurrent()
            assertEquals(listOf(70_000L), source.positions)
            advanceTimeBy(750L)
            runCurrent()
            assertEquals(listOf(70_000L), source.positions)
        }
    }

    private fun TestScope.assertIdleReleaseOnce(source: FakeSources) {
        assertEquals(1, source.opens)
        assertEquals(0, source.closes)
        advanceTimeBy(29_999L)
        runCurrent()
        assertEquals(0, source.closes)
        advanceTimeBy(1L)
        runCurrent()
        assertEquals(1, source.closes)
        advanceTimeBy(30_000L)
        runCurrent()
        assertEquals(1, source.closes)
    }

    private fun TestScope.withController(block: TestScope.(SeekPreviewController, FakeSources) -> Unit) {
        val sources = FakeSources()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val controller = SeekPreviewController(
            url = "https://example.invalid/synthetic",
            headers = emptyMap(),
            mainDispatcher = dispatcher,
            decodeDispatcher = dispatcher,
            feedFactory = { _, _, onThumbnail -> sources.openFeed(onThumbnail) },
            precisionFactory = { _, _ -> sources.openPrecision() },
        )
        try {
            block(controller, sources)
        } finally {
            controller.dispose()
            runCurrent()
        }
    }

    private class FakeSources {
        lateinit var emit: (Long, ImageBitmap?, String?) -> Unit
        var result: ImageBitmap = TestFrame()
        var resultPresentationOffsetUs = 0L
        var opens = 0
        var closes = 0
        val positions = mutableListOf<Long>()
        val decodeWidths = mutableListOf<Int>()

        fun openFeed(onThumbnail: (Long, ImageBitmap?, String?) -> Unit): SeekPreviewFeed {
            emit = onThumbnail
            return object : SeekPreviewFeed {
                override fun want(positionMs: Long, showingMs: Long?) = Unit
                override fun prepare() = Unit
                override fun close() = Unit
            }
        }

        fun openPrecision(): SeekPreviewPrecisionSource {
            opens++
            return object : SeekPreviewPrecisionSource {
                override fun setScrubbingModeEnabled(enabled: Boolean) = Unit
                override fun cancel() = Unit
                override fun close() { closes++ }
                override fun frameAt(
                    positionMs: Long,
                    maxWidthPx: Int,
                    requestGeneration: Long,
                ): SeekPreviewPrecisionFrame {
                    positions += positionMs
                    decodeWidths += maxWidthPx
                    return SeekPreviewPrecisionFrame(positionMs * 1_000L + resultPresentationOffsetUs, result)
                }
            }
        }
    }

    /** Real pixel-content predicate over synthetic ARGB data, no native decoder or GPU. */
    private class TestFrame(private val color: Int = 0xff804080.toInt()) : ImageBitmap {
        override val width = 32
        override val height = 18
        override val colorSpace: ColorSpace = ColorSpaces.Srgb
        override val hasAlpha = true
        override val config = ImageBitmapConfig.Argb8888
        override fun prepareToDraw() = Unit

        override fun readPixels(
            buffer: IntArray,
            startX: Int,
            startY: Int,
            width: Int,
            height: Int,
            bufferOffset: Int,
            stride: Int,
        ) {
            repeat(height) { y ->
                repeat(width) { x -> buffer[bufferOffset + y * stride + x] = color }
            }
        }
    }
}
