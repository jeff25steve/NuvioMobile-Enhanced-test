package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h844dp")
class PlayerTimelineTapTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun dedupeUsesCurrentPositionAfterSameDurationRecomposition() {
        val displayed = mutableStateOf(50_000L)
        val seeks = mutableListOf<Long>()
        compose.setContent {
            val position = displayed.value
            Box(Modifier.size(200.dp, 48.dp).testTag("timeline")
                .tapToSeekOnTimeline(100_000L, { position }, { seeks += it }))
        }
        val timeline = compose.onNodeWithTag("timeline")
        timeline.performTouchInput { click(center) }
        compose.runOnIdle {
            assertEquals(emptyList(), seeks)
            displayed.value = 80_000L
        }
        compose.waitForIdle()
        timeline.performTouchInput { click(center) }
        compose.runOnIdle { assertEquals(listOf(50_000L), seeks) }
    }

    @Test
    fun dedupeAvoidsSecondSeekWhenPlaybackHasReachedTappedPosition() {
        val displayed = mutableStateOf(0L)
        val seeks = mutableListOf<Long>()
        compose.setContent {
            val position = displayed.value
            Box(Modifier.size(200.dp, 48.dp).testTag("timeline")
                .tapToSeekOnTimeline(100_000L, { position }, { seeks += it }))
        }
        val timeline = compose.onNodeWithTag("timeline")
        timeline.performTouchInput { click(center) }
        compose.runOnIdle {
            assertEquals(listOf(50_000L), seeks)
            displayed.value = 50_000L
        }
        compose.waitForIdle()
        timeline.performTouchInput { click(center) }
        compose.runOnIdle { assertEquals(listOf(50_000L), seeks) }
    }

    @Test
    fun cancelledTapDoesNotSeekAndNextTapWorks() {
        val seeks = mutableListOf<Long>()
        compose.setContent {
            Box(Modifier.size(200.dp, 48.dp).testTag("timeline")
                .tapToSeekOnTimeline(100_000L, { 0L }, { seeks += it }))
        }
        val timeline = compose.onNodeWithTag("timeline")
        timeline.performTouchInput { down(center) }
        timeline.performTouchInput { cancel() }
        compose.runOnIdle { assertEquals(emptyList(), seeks) }
        timeline.performTouchInput { click(center) }
        compose.runOnIdle { assertEquals(listOf(50_000L), seeks) }
    }

    @Test
    fun synchronousChildMainPassDeliverySuppressesParentFallbackBeforeRecomposition() {
        val seeks = mutableListOf<Long>()
        compose.setContent {
            val delivery = remember { TimelineSliderSeekDelivery() }
            Box(Modifier.size(200.dp, 48.dp).testTag("timeline")
                .tapToSeekOnTimeline(100_000L, { 0L }, { seeks += it }, delivery)) {
                Box(Modifier.fillMaxSize().pointerInput(delivery) {
                    detectTapGestures {
                        delivery.record()
                        seeks += 50_000L
                    }
                })
            }
        }
        compose.onNodeWithTag("timeline").performTouchInput { click(center) }
        compose.runOnIdle { assertEquals(listOf(50_000L), seeks) }
    }

    @Test
    fun realSeekBarTapCommitsOnceBeforePlaybackFrameRecomposes() {
        val finished = mutableListOf<Long>()
        compose.setContent {
            MaterialTheme {
                PlayerSeekBar(
                    durationMs = 100_000L,
                    displayedPositionMs = 0L,
                    metrics = PlayerLayoutMetrics.fromWidth(390.dp),
                    onScrubChange = {},
                    onScrubFinished = { finished += it },
                    modifier = Modifier.width(300.dp).testTag("real-seekbar"),
                    showTimeRow = false,
                )
            }
        }
        compose.onNodeWithTag("real-seekbar").performTouchInput { click(center) }
        compose.runOnIdle {
            assertEquals(1, finished.size)
            assertTrue(finished.single() in 45_000L..55_000L, "seek target: $finished")
        }
    }

    @Test
    fun callbackChangesDuringHeldTapWithoutRestartingGesture() {
        val owner = mutableStateOf("old")
        val seeks = mutableListOf<Pair<String, Long>>()
        compose.setContent {
            val currentOwner = owner.value
            Box(Modifier.size(200.dp, 48.dp).testTag("timeline")
                .tapToSeekOnTimeline(100_000L, { 0L }, { seeks += currentOwner to it }))
        }
        val timeline = compose.onNodeWithTag("timeline")
        timeline.performTouchInput { down(center) }
        compose.runOnIdle { owner.value = "new" }
        compose.waitForIdle()
        timeline.performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf("new" to 50_000L), seeks) }
    }
}
