package com.nuvio.app.features.player.seekpreview

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SeekPreviewOverlayTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun largeTextUsesACompactMarkerWhenAnHourTimestampWouldClip() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                MaterialTheme {
                    Box(Modifier.size(55.dp)) { ApproximateFrameTime(3_605_000L) }
                }
            }
        }
        compose.onNodeWithText("≈").assertIsDisplayed()
    }

    @Test
    fun unsupportedSourceStillShowsTheTargetAndDismissesOnRelease() {
        val active = mutableStateOf(true)
        val dispatcher = StandardTestDispatcher()
        val controller = SeekPreviewController(
            url = "unsupported://preview",
            headers = emptyMap(),
            mainDispatcher = dispatcher,
            decodeDispatcher = dispatcher,
        )
        try {
            compose.setContent {
                MaterialTheme {
                    Box(Modifier.size(300.dp, 180.dp), contentAlignment = Alignment.BottomCenter) {
                        SeekPreviewOverlay(controller, active.value, 3_605_000L, 7_200_000L, Modifier.size(300.dp, 24.dp))
                    }
                }
            }
            compose.runOnIdle {
                dispatcher.scheduler.runCurrent()
                assertTrue(controller.isUnavailable)
            }
            compose.onNodeWithText("1:00:05").assertIsDisplayed()
            compose.runOnIdle { active.value = false }
            compose.onNodeWithText("1:00:05").assertDoesNotExist()
        } finally {
            compose.runOnIdle { controller.dispose() }
        }
    }

    @Test
    fun narrowTrackKeepsTheWholeBubbleInBoundsAndDistinguishesDistantFrames() {
        lateinit var emit: (Long, ImageBitmap?, String?) -> Unit
        val controller = SeekPreviewController(
            url = "https://example.invalid/video",
            headers = emptyMap(),
            feedFactory = { _, _, onThumbnail ->
                emit = onThumbnail
                object : SeekPreviewFeed {
                    override fun want(positionMs: Long, showingMs: Long?) = Unit
                    override fun prepare() = Unit
                    override fun close() = Unit
                }
            },
            precisionFactory = { _, _ -> null },
        )
        val target = mutableLongStateOf(90_000L)
        try {
            compose.setContent {
                MaterialTheme {
                    Box(
                        Modifier.size(320.dp, 240.dp).background(Color(0xff152333)).testTag("fixture"),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Box(Modifier.size(112.dp, 24.dp).testTag("track")) {
                            Box(Modifier.size(112.dp, 3.dp).background(Color.White))
                            SeekPreviewOverlay(controller, true, target.longValue, 90_000L, Modifier.matchParentSize())
                        }
                    }
                }
            }
            compose.onNodeWithText("01:30").assertIsDisplayed()
            val frame = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888).apply {
                eraseColor(0xff29877d.toInt())
            }.asImageBitmap()
            compose.runOnIdle { emit(60_000L, frame, null) }
            val image = compose.onNodeWithTag("fixture").captureToImage().asAndroidBitmap()
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val output = File(project, "build/test-results/testAndroidHostTest/visual-evidence/seek-preview.png")
            output.parentFile!!.mkdirs()
            output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val track = compose.onNodeWithTag("track").fetchSemanticsNode().boundsInRoot
            val left = compose.onNodeWithTag("fixture").fetchSemanticsNode().boundsInRoot.left
            val edge = (track.right - left).toInt() + 2
            assertTrue((0 until image.height).all { y -> image.getPixel(edge, y) == image.getPixel(0, y) })
            compose.onNodeWithText("≈ 01:00").assertIsDisplayed()
            compose.onNodeWithText("01:30").assertIsDisplayed()
            compose.runOnIdle { emit(89_000L, frame, null) }
            compose.onNodeWithText("≈ 01:00").assertDoesNotExist()
            compose.runOnIdle { target.longValue = 0L }
            compose.onNodeWithText("00:00").assertIsDisplayed()
        } finally {
            compose.runOnIdle { controller.dispose() }
        }
    }
}
