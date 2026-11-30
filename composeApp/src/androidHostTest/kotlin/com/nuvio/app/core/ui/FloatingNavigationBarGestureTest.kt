package com.nuvio.app.core.ui

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.jelly.JellyMotion
import com.nuvio.app.core.ui.jelly.JellyTabTargets
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FloatingNavigationBarGestureTest {
    @get:Rule
    val compose = createComposeRule()

    private val direction = mutableStateOf(LayoutDirection.Ltr)
    private lateinit var motion: JellyMotion
    private val clicks = mutableListOf<Int>()
    private var profilePopupOpened = false
    private var voiceSearchRequested = false
    private val voiceSearchActive = mutableStateOf(false)

    @Test
    fun tapsKeepTheirDestinationBeforeSelectionRecomposes() {
        setContent()
        for (layoutDirection in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            reset(layoutDirection)
            for (index in listOf(2, 1, 3, 0)) {
                compose.onNodeWithContentDescription("Tab $index").performTouchInput { click() }
                assertSettlesAt(index)
            }
            compose.runOnIdle { assertEquals(listOf(2, 1, 3, 0), clicks) }
        }
    }

    @Test
    fun searchHoldStartsVoiceSearchWithoutSelectingSearchTab() {
        setContent()
        reset(LayoutDirection.Ltr)
        val searchTab = compose.onNodeWithContentDescription("Tab 1")
        var longPressTimeoutMillis = 0L
        searchTab.performTouchInput {
            longPressTimeoutMillis = viewConfiguration.longPressTimeoutMillis
            down(center)
        }
        // Touch events within one performTouchInput block are batched. Keep the finger down
        // while advancing Compose's virtual clock so the custom pointerInput timeout can fire.
        compose.mainClock.advanceTimeBy(longPressTimeoutMillis + 100L)
        compose.runOnIdle {
            assertTrue(voiceSearchRequested, "Voice Search must activate while Search is held")
        }
        searchTab.performTouchInput { up() }
        compose.runOnIdle {
            assertTrue(clicks.isEmpty(), "Releasing after Voice Search long-press must not select the Search tab")
            motion.advance(1.0 / 60)
            assertTrue(motion.frame.trackOffsetY < 0f, "Voice Search long-press must use the upward Jelly bounce")
        }
        assertSettlesAt(0)
        compose.runOnIdle {
            assertTrue(voiceSearchRequested)
            assertTrue(clicks.isEmpty())
        }
    }

    @Test
    fun realFloatingBarKeepsTabTargetsDistributedAcrossTheFullTrack() {
        val items = List(4) { index ->
            FloatingNavigationItem(
                label = "Layout tab $index",
                selected = index == 0,
                onClick = {},
            )
        }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                NuvioTheme {
                    Box(Modifier.size(320.dp, 96.dp)) {
                        FloatingNavigationBar(
                            items = items,
                            contentPadding = PaddingValues(0.dp),
                        )
                    }
                }
            }
        }

        val first = compose.onNodeWithContentDescription("Layout tab 0")
            .fetchSemanticsNode().boundsInRoot
        val last = compose.onNodeWithContentDescription("Layout tab 3")
            .fetchSemanticsNode().boundsInRoot

        assertTrue(first.width > 0f, "The first navigation target must have a measurable hit area")
        assertTrue(last.width > 0f, "The last navigation target must have a measurable hit area")
        assertTrue(
            last.right - first.left > 180f,
            "Navigation targets must span the full track, not collapse into the Crossfade content width",
        )
    }

    @Test
    fun leavingVoiceSearchRestoresTabTargetsAcrossTheFullTrack() {
        // The active waveform has an infinite frame animation; keep the test clock deterministic.
        compose.mainClock.autoAdvance = false
        val voiceSearchActive = mutableStateOf(true)
        val items = List(4) { index ->
            FloatingNavigationItem(
                label = "Restore tab $index",
                selected = index == 0,
                onClick = {},
            )
        }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                NuvioTheme {
                    Box(Modifier.size(320.dp, 96.dp)) {
                        FloatingNavigationBar(
                            items = items,
                            contentPadding = PaddingValues(0.dp),
                            voiceSearchActive = voiceSearchActive.value,
                        )
                    }
                }
            }
        }

        compose.mainClock.advanceTimeBy(240L)
        compose.onNodeWithContentDescription("Restore tab 0").assertDoesNotExist()

        compose.runOnIdle { voiceSearchActive.value = false }
        compose.mainClock.advanceTimeBy(240L)

        val first = compose.onNodeWithContentDescription("Restore tab 0")
            .fetchSemanticsNode().boundsInRoot
        val last = compose.onNodeWithContentDescription("Restore tab 3")
            .fetchSemanticsNode().boundsInRoot

        assertTrue(first.width > 0f)
        assertTrue(last.width > 0f)
        assertTrue(
            last.right - first.left > 180f,
            "Leaving Voice Search must restore tab targets across the full floating track",
        )
    }

    @Test
    fun voiceSearchWaveformUsesTheFullFloatingTrackWidth() {
        // The active waveform has an infinite frame animation; keep the test clock deterministic.
        compose.mainClock.autoAdvance = false
        val items = List(4) { index ->
            FloatingNavigationItem(
                label = "Voice layout tab $index",
                selected = index == 0,
                onClick = {},
            )
        }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                NuvioTheme {
                    Box(Modifier.size(320.dp, 96.dp)) {
                        FloatingNavigationBar(
                            items = items,
                            contentPadding = PaddingValues(0.dp),
                            voiceSearchActive = true,
                        )
                    }
                }
            }
        }

        val waveform = compose.onNodeWithContentDescription(
            "Voice search active. Say a movie or TV show title.",
        ).fetchSemanticsNode().boundsInRoot

        assertTrue(
            waveform.width > 200f,
            "Voice waveform must span the floating pill's inner width instead of remaining a 96dp indicator",
        )
    }

    @Test
    fun profileHoldReturnsToSelectedTabWithoutNavigating() {
        setContent()
        for (layoutDirection in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            reset(layoutDirection)
            compose.onNodeWithContentDescription("Tab 3").performTouchInput { longClick() }
            assertSettlesAt(0)
            compose.runOnIdle {
                assertTrue(profilePopupOpened)
                assertTrue(clicks.isEmpty())
            }
            compose.onNodeWithContentDescription("Tab 1").performTouchInput { click() }
            assertSettlesAt(1)
            compose.runOnIdle { assertEquals(listOf(1), clicks) }
        }
    }

    private fun setContent() {
        motion = JellyMotion(0, 4).apply { resize(320f, 64f, 4) }
        compose.setContent {
            val isRtl = direction.value == LayoutDirection.Rtl
            val items = List(4) { index ->
                FloatingNavigationItem(
                    label = "Tab $index",
                    selected = index == 0,
                    onClick = { clicks += index },
                    onLongClick = if (index == 1) {
                        {
                            voiceSearchRequested = true
                            voiceSearchActive.value = true
                        }
                    } else {
                        null
                    },
                    content = if (index == 3) {
                        { onClick, _ ->
                            Box(
                                Modifier.size(28.dp)
                                    .clickable(onClick = onClick)
                                    .pointerInput(Unit) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { profilePopupOpened = true },
                                            onDrag = { change, _ -> change.consume() },
                                        )
                                    },
                            )
                        }
                    } else null,
                )
            }
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides direction.value,
            ) {
                NuvioTheme {
                    Box(
                        Modifier.size(320.dp, 64.dp).pointerInput(isRtl) {
                            detectJellyTabGestures(motion, 1f, { items }, { isRtl }, { voiceSearchActive.value })
                        },
                    ) {
                        JellyTabTargets(items, 1f, motion, false, Modifier.matchParentSize())
                    }
                }
            }
        }
    }

    private fun reset(layoutDirection: LayoutDirection) {
        compose.runOnIdle {
            direction.value = layoutDirection
            clicks.clear()
            profilePopupOpened = false
            voiceSearchRequested = false
            voiceSearchActive.value = false
            motion.select(visualNavIndex(0, 4, layoutDirection == LayoutDirection.Rtl))
            repeat(240) { motion.advance(1.0 / 60) }
        }
    }

    private fun assertSettlesAt(index: Int) {
        compose.runOnIdle {
            repeat(240) { motion.advance(1.0 / 60) }
            assertEquals(
                visualNavIndex(index, 4, direction.value == LayoutDirection.Rtl).toFloat(),
                motion.frame.position,
                0.0001f,
            )
            assertFalse(motion.dragging)
            assertFalse(motion.running)
        }
    }
}
