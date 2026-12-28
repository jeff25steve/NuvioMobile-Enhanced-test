package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.IntSize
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
class PlayerSurfaceSwipeCancellationTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun cancelledSwipeClearsPreviewWithoutSeekingThenNextReleaseWorks() {
        val fixture = showSurface()
        beginHorizontalSwipe()
        compose.runOnIdle { assertTrue(fixture.previews.isNotEmpty()) }
        compose.onNodeWithTag("surface").performTouchInput { cancel() }
        compose.runOnIdle {
            assertEquals(emptyList(), fixture.commits)
            assertEquals(1, fixture.clears)
        }

        beginHorizontalSwipe()
        compose.onNodeWithTag("surface").performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(listOf(fixture.previews.last()), fixture.commits)
            assertEquals(2, fixture.clears)
        }
    }

    @Test
    fun secondFingerCancelsPendingHorizontalSeek() {
        val fixture = showSurface()
        beginHorizontalSwipe()
        compose.onNodeWithTag("surface").performTouchInput {
            down(1, center)
            up(0)
            up(1)
        }
        compose.runOnIdle {
            assertEquals(emptyList(), fixture.commits)
            assertEquals(1, fixture.clears)
        }
    }

    @Test
    fun controlsLockDuringSwipeCancelsPendingSeek() {
        val fixture = showSurface()
        beginHorizontalSwipe()
        compose.runOnIdle { fixture.locked.value = true }
        compose.onNodeWithTag("surface").performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(emptyList(), fixture.commits)
            assertEquals(1, fixture.clears)
        }
    }

    @Test
    fun pointerOwnerRestartClearsPreviewWithoutSeeking() {
        val fixture = showSurface()
        beginHorizontalSwipe()
        compose.runOnIdle {
            assertTrue(fixture.previews.isNotEmpty())
            fixture.enabled.value = false
        }
        compose.waitForIdle()
        compose.onNodeWithTag("surface").performTouchInput { cancel() }
        compose.runOnIdle {
            assertEquals(emptyList(), fixture.commits)
            assertEquals(1, fixture.clears)
        }
    }

    private fun beginHorizontalSwipe() {
        compose.onNodeWithTag("surface").performTouchInput {
            down(center)
            moveTo(center + Offset(width * 0.25f, 0f))
        }
    }

    private fun showSurface(): Fixture = Fixture().also { fixture ->
        compose.setContent {
            Box(
                Modifier.size(300.dp, 200.dp).testTag("surface")
                    .playerSurfaceDragGestures(
                        gestureController = null,
                        playerController = null,
                        layoutSize = IntSize(300, 200),
                        playbackGesturesEnabled = fixture.enabled.value,
                        sideGestureSystemEdgeExclusionPx = 0f,
                        playerControlsLockedState = fixture.locked,
                        touchGesturesEnabledState = remember { mutableStateOf(true) },
                        swipeToSeekEnabledState = remember { mutableStateOf(true) },
                        isHoldToSpeedGestureActiveState = remember { mutableStateOf(false) },
                        currentPositionMsState = remember { mutableStateOf(100_000L) },
                        currentDurationMsState = remember { mutableStateOf(600_000L) },
                        deactivateHoldToSpeedState = remember { mutableStateOf<() -> Unit>({}) },
                        showHorizontalSeekPreviewState = remember {
                            mutableStateOf<(Long, Long) -> Unit>({ position, _ -> fixture.previews += position })
                        },
                        showBrightnessFeedbackState = remember { mutableStateOf<(Float) -> Unit>({}) },
                        showVolumeFeedbackState = remember { mutableStateOf<(PlayerAudioLevel) -> Unit>({}) },
                        clearLiveGestureFeedbackState = remember { mutableStateOf<() -> Unit>({ fixture.clears++ }) },
                        revealLockedOverlayState = remember { mutableStateOf<() -> Unit>({}) },
                        commitHorizontalSeekState = remember { mutableStateOf<(Long) -> Unit>({ fixture.commits += it }) },
                    ),
            )
        }
    }

    private class Fixture {
        val enabled = mutableStateOf(true)
        val locked = mutableStateOf(false)
        val previews = mutableListOf<Long>()
        val commits = mutableListOf<Long>()
        var clears = 0
    }
}
