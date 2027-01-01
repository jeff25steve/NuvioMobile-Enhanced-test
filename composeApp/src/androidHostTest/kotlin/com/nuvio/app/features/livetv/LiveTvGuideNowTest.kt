package com.nuvio.app.features.livetv

import android.app.Application
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.nuvio.app.core.ui.NuvioTheme
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h640dp-port")
class LiveTvGuideNowTest {
    @get:Rule val compose = createComposeRule()

    private val minute = 60_000L
    private val start = 1_767_137_400_000L
    private val window = mutableStateOf(start)
    private val now = mutableStateOf(start + 45 * minute)
    private val hasChannels = mutableStateOf(true)
    private val isGuide = mutableStateOf(true)
    private val screenActive = mutableStateOf(true)
    private val displayScale = mutableStateOf(1f)
    private val fontScale = mutableStateOf(2f)
    private lateinit var scroll: ScrollState
    private lateinit var browse: (Int) -> Unit
    private lateinit var currentReturnToNow: () -> Unit
    private var actualNowButtonCalls = 0
    private lateinit var beginUserScroll: (CompletableDeferred<Unit>, CompletableDeferred<Float>, CompletableDeferred<Float>) -> Unit
    private var pixelsPerMinute = 0f
    private var density = 0f

    private fun fixture(restoration: StateRestorationTester? = null) {
        val content: @androidx.compose.runtime.Composable () -> Unit = {
            NuvioTheme {
                val currentDensity = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(currentDensity.density * displayScale.value, fontScale = fontScale.value)) {
                    density = LocalDensity.current.density
                    pixelsPerMinute = with(LocalDensity.current) { LiveTvGuideDpPerMinute.toPx() }
                    scroll = rememberScrollState()
                    val scope = rememberCoroutineScope()
                    browse = { offset -> scope.launch { scroll.scrollTo(offset) }; Unit }
                    beginUserScroll = { ready, movement, consumed ->
                        scope.launch {
                            scroll.scroll(MutatePriority.UserInput) {
                                ready.complete(Unit)
                                consumed.complete(scrollBy(movement.await()))
                            }
                        }
                    }
                    val returnToNow = rememberLiveTvGuideReturnToNow(
                        scroll, isGuide.value, hasChannels.value, screenActive.value,
                        window.value, now.value, pixelsPerMinute,
                    )
                    SideEffect { currentReturnToNow = returnToNow }
                    Box(Modifier.fillMaxWidth()) {
                        if (isGuide.value && hasChannels.value) {
                            LiveTvGuideTimeRuler(scroll, window.value, now.value, screenActive.value) {
                                actualNowButtonCalls++
                                returnToNow()
                            }
                        }
                    }
                }
            }
        }
        if (restoration != null) restoration.setContent(content) else compose.setContent(content)
    }

    private fun expectMinutes(minutes: Int) {
        // Effect-driven window/Now changes need the same real Compose/Android
        // idle synchronization as density transitions before asserting pixels.
        compose.waitForIdle()
        val expected = (minutes * pixelsPerMinute).roundToInt()
        try {
            compose.waitUntil(5_000) { scroll.value == expected }
            compose.runOnIdle { assertEquals(expected, scroll.value) }
        } catch (failure: Throwable) {
            println("Guide expected=$expected actual=${scroll.value} max=${scroll.maxValue} " +
                "viewport=${scroll.viewportSize} scale=$pixelsPerMinute active=${screenActive.value} " +
                "guide=${isGuide.value} populated=${hasChannels.value} inScroll=${scroll.isScrollInProgress} " +
                "window=${window.value} now=${now.value} actualNowButtonCalls=$actualNowButtonCalls")
            throw failure
        }
    }

    private fun browseMinutes(minutes: Int) {
        compose.runOnIdle { browse((minutes * pixelsPerMinute).roundToInt()) }
        expectMinutes(minutes)
    }

    @Test
    fun phoneLargeTextNowReturnsAndSavedStateRetainsFutureBrowseAcrossWindowRollover() {
        val restoration = StateRestorationTester(compose)
        fixture(restoration)
        expectMinutes(30)
        compose.onNodeWithTag("live_tv_guide_now").assertDoesNotExist()
        browseMinutes(180)
        compose.onNodeWithTag("live_tv_guide_now").assertIsDisplayed()
        compose.onNodeWithContentDescription("Now", useUnmergedTree = true).assertIsDisplayed()
        val bounds = compose.onNodeWithTag("live_tv_guide_now").fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.height >= 48 * density - 1f)
        restoration.emulateSavedInstanceStateRestore()
        expectMinutes(180)
        compose.runOnIdle {
            window.value = start + 30 * minute
            now.value = window.value + 30 * minute
        }
        expectMinutes(150)
        compose.onNodeWithTag("live_tv_guide_now").performClick()
        expectMinutes(15)
        compose.onNodeWithTag("live_tv_guide_now").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-rUS-w900dp-h580dp-land")
    fun tabletDensityShrinkPreservesPremeasureBrowseOffsetDespiteOldPixelClamp() {
        fixture()
        expectMinutes(30)
        browseMinutes(240)
        val oldOffset = scroll.value
        compose.runOnIdle { displayScale.value = 0.5f }
        compose.waitForIdle()
        expectMinutes(240)
        compose.runOnIdle {
            assertTrue(oldOffset > scroll.maxValue, "fixture must exercise previous pixel clamp")
        }
        compose.onNodeWithTag("live_tv_guide_now").performClick()
        expectMinutes(30)
        compose.onNodeWithTag("live_tv_guide_now").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-rUS-w900dp-h580dp-land")
    fun tabletDensityTransitionPreservesConsumedMovementOfActiveUserPriorityScroll() {
        fixture()
        expectMinutes(30)
        browseMinutes(240)
        val oldOffset = scroll.value
        val ready = CompletableDeferred<Unit>()
        val movement = CompletableDeferred<Float>()
        val consumed = CompletableDeferred<Float>()
        compose.runOnIdle { beginUserScroll(ready, movement, consumed) }
        compose.waitUntil(5_000) { ready.isCompleted && scroll.isScrollInProgress }
        compose.runOnIdle { displayScale.value = 0.5f }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(oldOffset > scroll.maxValue) }
        val requested = -20f * pixelsPerMinute
        compose.runOnIdle { movement.complete(requested) }
        compose.waitUntil(5_000) { consumed.isCompleted }
        val moved = runBlocking { consumed.await() }
        assertTrue(kotlin.math.abs(moved - requested) <= 1f, "fixture must consume the new-geometry movement")
        val expected = (240 * pixelsPerMinute).roundToInt() + moved.roundToInt()
        compose.waitUntil(5_000) { !scroll.isScrollInProgress && scroll.value == expected }
        compose.runOnIdle { assertEquals(expected, scroll.value) }
        compose.onNodeWithTag("live_tv_guide_now").performClick()
        expectMinutes(30)
    }

    @Test
    @Config(qualifiers = "en-rUS-w900dp-h580dp-land")
    fun tabletTwoHiddenDensityChangesRetainFirstPremeasureOffset() {
        fixture()
        expectMinutes(30)
        browseMinutes(240)
        val oldOffset = scroll.value
        compose.runOnIdle {
            screenActive.value = false
            displayScale.value = 0.4f
        }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(oldOffset > scroll.maxValue) }
        compose.onNodeWithTag("live_tv_guide_now").assertDoesNotExist()
        compose.runOnIdle { displayScale.value = 0.6f }
        compose.waitForIdle()
        compose.runOnIdle { screenActive.value = true }
        compose.waitForIdle()
        expectMinutes(240)
        compose.onNodeWithTag("live_tv_guide_now").assertIsDisplayed()
    }

    @Test
    fun queuedNowCannotCrossHiddenOrEmptyGuideLifetime() {
        fixture()
        expectMinutes(30)
        browseMinutes(180)
        compose.onNodeWithTag("live_tv_guide_now").assertIsDisplayed()
        // Retain the actual app callback, not a detached Compose ClickableNode
        // which reads a CompositionLocal for click sound before dispatching it.
        val stale = compose.runOnIdle { currentReturnToNow }
        compose.runOnIdle {
            stale()
            screenActive.value = false
        }
        compose.onNodeWithTag("live_tv_guide_now").assertDoesNotExist()
        compose.runOnIdle { screenActive.value = true }
        compose.waitForIdle()
        expectMinutes(180)
        compose.runOnIdle { stale() }
        compose.waitForIdle()
        expectMinutes(180)
        compose.onNodeWithTag("live_tv_guide_now").assertIsDisplayed()
        val beforeEmpty = compose.runOnIdle { currentReturnToNow }
        compose.runOnIdle {
            beforeEmpty()
            hasChannels.value = false
        }
        compose.onNodeWithTag("live_tv_guide_now").assertDoesNotExist()
        compose.runOnIdle { hasChannels.value = true }
        compose.waitForIdle()
        expectMinutes(180)
        compose.onNodeWithTag("live_tv_guide_now").performClick()
        expectMinutes(30)
        assertEquals(1, actualNowButtonCalls)
    }

    @Test
    @Config(qualifiers = "en-rUS-w900dp-h580dp-land")
    fun tabletHiddenGuideDoesNotJumpAndEmptyGuideDoesNotOfferReturn() {
        fontScale.value = 1f
        fixture()
        expectMinutes(30)
        browseMinutes(240)
        compose.onNodeWithTag("live_tv_guide_now").assertIsDisplayed()
        compose.onNodeWithText("Now", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { screenActive.value = false }
        compose.runOnIdle {
            window.value = start + 30 * minute
            now.value = window.value + 30 * minute
        }
        expectMinutes(240)
        compose.runOnIdle { screenActive.value = true }
        expectMinutes(210)
        compose.onNodeWithTag("live_tv_guide_now").performClick()
        expectMinutes(15)
        compose.onNodeWithTag("live_tv_guide_now").assertDoesNotExist()
        compose.runOnIdle { hasChannels.value = false }
        compose.onNodeWithTag("live_tv_guide_now").assertDoesNotExist()
        compose.runOnIdle { isGuide.value = false }
        compose.runOnIdle {
            hasChannels.value = true
            isGuide.value = true
        }
        expectMinutes(15)
    }
}
