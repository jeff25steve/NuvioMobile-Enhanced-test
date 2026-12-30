package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The real existing information modal remains scrollable at large text in a short player window. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w640dp-h320dp-land")
class PlaybackBufferReserveModalTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun actualModalShowsReportedAndAdjustedReserveAtLargeTextAndRetainsScroll() {
        showInfo(
            mediaJson = mutableStateOf(EXO_INFO),
            reserve = mutableStateOf<PlaybackBufferReserve?>(PlaybackBufferReserve(25_500L, 12_750L, 2f)),
        )
        readable(compose.onNodeWithText("Reported buffered ahead", useUnmergedTree = true))
        readable(compose.onNodeWithText("25.5 s", useUnmergedTree = true))
        readable(compose.onNodeWithText("(estimated)", substring = true, useUnmergedTree = true))
        readable(compose.onNodeWithText("12.7 s", useUnmergedTree = true))
        // The existing later diagnostics are still reachable in the same short modal.
        readable(compose.onNodeWithText("Dropped Video Frames (Session)", useUnmergedTree = true))
    }

    @Test
    fun normalPlaybackOnlyShowsReportedReserveAndNoAdjustedEstimate() {
        showInfo(
            mediaJson = mutableStateOf(EXO_INFO),
            reserve = mutableStateOf<PlaybackBufferReserve?>(PlaybackBufferReserve(8_200L)),
        )
        readable(compose.onNodeWithText("Reported buffered ahead", useUnmergedTree = true))
        readable(compose.onNodeWithText("8.2 s", useUnmergedTree = true))
        compose.onNodeWithText("(estimated)", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun unavailableReserveDoesNotCreateRowsAndEmptySourceRetainsExistingEmptyState() {
        val mediaJson = mutableStateOf(EXO_INFO)
        val reserve = mutableStateOf<PlaybackBufferReserve?>(null)
        showInfo(mediaJson, reserve)
        readable(compose.onNodeWithText("Engine", useUnmergedTree = true))
        compose.onNodeWithText("Reported buffered ahead", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("(estimated)", substring = true, useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { mediaJson.value = "{}" }
        compose.onNodeWithText("No playback information available yet.", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Reported buffered ahead", useUnmergedTree = true).assertDoesNotExist()
    }

    private fun showInfo(
        mediaJson: androidx.compose.runtime.MutableState<String>,
        reserve: androidx.compose.runtime.MutableState<PlaybackBufferReserve?>,
    ) {
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    Box(Modifier.fillMaxSize()) {
                        PlaybackInfoModal(
                            visible = true,
                            mediaInfoJson = mediaJson.value,
                            onDismiss = {},
                            bufferReserve = reserve.value,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun readable(node: SemanticsNodeInteraction) {
        node.performScrollTo().assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.isNotEmpty(), "Expected an actual laid-out text node")
        assertTrue(layouts.none { it.hasVisualOverflow }, "Playback information text clipped at 200%")
    }

    private companion object {
        const val EXO_INFO =
            """{"engine":"ExoPlayer","videoCodec":"AVC","videoWidth":1920,"videoHeight":1080,"fps":24,"outputFrameDrops":3}"""
    }
}
