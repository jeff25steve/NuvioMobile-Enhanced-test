package com.nuvio.app.features.home

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.home.components.HomeHeroSection
import com.nuvio.app.features.home.components.HomeHeroSelectionObservation
import com.nuvio.app.features.home.components.observeHomeHeroTouch
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h844dp")
class HomeHeroPagerTest {
    @get:Rule
    val compose = createComposeRule()

    private val items = List(8) { index ->
        MetaPreview(id = "hero-$index", type = "movie", name = "Hero $index")
    }

    @Test
    fun swipingAcrossEitherEndOnlyShowsTheFirstAndLastTitles() {
        showHero()

        swipeRight()
        assertWrapFrames(expectedIndex = 7)

        compose.onNodeWithTag("hero").performTouchInput {
            swipe(Offset(width * 0.7f, height * 0.3f), Offset(width * 0.3f, height * 0.3f))
        }
        assertWrapFrames(expectedIndex = 0)
    }

    @Test
    fun automaticCyclingFromLastToFirstDoesNotShowOtherTitles() {
        showHero()
        swipeRight()
        assertWrapFrames(expectedIndex = 7)

        compose.mainClock.advanceTimeBy(6_000L)
        assertWrapFrames(expectedIndex = 0)
    }

    @Test
    fun holdingMultipleFingersPausesCyclingUntilLastReleaseThenRestartsFullDwell() {
        showHero()
        compose.mainClock.advanceTimeBy(7_500L)
        compose.onNodeWithTag("hero").performTouchInput {
            down(0, Offset(width * 0.4f, height * 0.2f))
            down(1, Offset(width * 0.6f, height * 0.2f))
        }
        commitPointerFrame()
        compose.mainClock.advanceTimeBy(10_000L)
        compose.onNodeWithText("Hero 0").assertIsDisplayed()

        compose.onNodeWithTag("hero").performTouchInput { up(0) }
        commitPointerFrame()
        compose.mainClock.advanceTimeBy(10_000L)
        compose.onNodeWithText("Hero 0").assertIsDisplayed()

        compose.onNodeWithTag("hero").performTouchInput { up(1) }
        commitPointerFrame()
        compose.mainClock.advanceTimeBy(7_000L)
        compose.onNodeWithText("Hero 0").assertIsDisplayed()

        compose.mainClock.advanceTimeBy(2_000L)
        compose.onNodeWithText("Hero 1").assertIsDisplayed()
    }

    @Test
    fun cancelledGestureRearmsTheDwellWithoutLeavingAutoplayPaused() {
        showHero()
        compose.mainClock.advanceTimeBy(7_500L)
        compose.onNodeWithTag("hero").performTouchInput {
            down(Offset(width * 0.5f, height * 0.2f))
        }
        commitPointerFrame()
        compose.mainClock.advanceTimeBy(10_000L)
        compose.onNodeWithText("Hero 0").assertIsDisplayed()

        compose.onNodeWithTag("hero").performTouchInput { cancel() }
        commitPointerFrame()
        compose.mainClock.advanceTimeBy(7_000L)
        compose.onNodeWithText("Hero 0").assertIsDisplayed()

        compose.mainClock.advanceTimeBy(2_000L)
        compose.onNodeWithText("Hero 1").assertIsDisplayed()
    }

    @Test
    fun quickTitleTapStillOpensTheItemAndRearmsTheDwell() {
        var clicked: String? = null
        showHero(onItemClick = { clicked = it.id })
        compose.mainClock.advanceTimeBy(7_500L)
        compose.onNodeWithText("Hero 0").performTouchInput { click(center) }
        compose.runOnIdle { assertEquals("hero-0", clicked) }
        compose.mainClock.advanceTimeBy(7_000L)
        compose.onNodeWithText("Hero 0").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(2_000L)
        compose.onNodeWithText("Hero 1").assertIsDisplayed()
    }

    @Test
    fun selectionSurvivesReorderAndResizeButNotRemovalOrOwnerChange() {
        val heroItems = mutableStateOf(items.take(3))
        val owner = mutableStateOf("fixture-owner-a")
        val observations = mutableListOf<HomeHeroSelectionObservation>()
        val pagerIdentities = mutableListOf<Any>()
        var lastOuter: HomeHeroSelectionObservation? = null
        var lastVisible: HomeHeroSelectionObservation? = null
        // The callback touches only a bounded test-local collection, never Compose state.
        fun observe(sample: HomeHeroSelectionObservation) {
            if (observations.size == 64) observations.removeAt(0)
            observations += sample
            when (sample.stage) {
                "outer" -> lastOuter = sample
                "visible-content" -> lastVisible = sample
            }
        }
        fun dump(label: String) {
            val samples = compose.runOnIdle {
                // Latest samples remain available even if no composition occurred
                // during the newly advanced frame. Read their actual pager states.
                val eventSamples = observations.map { "event" to it }
                val latestSamples = listOfNotNull(lastOuter, lastVisible).map { "latest" to it }
                (eventSamples + latestSamples).map { (kind, sample) ->
                    val pager = sample.pagerState
                    var id = pagerIdentities.indexOfFirst { it === pager }
                    if (id < 0) {
                        pagerIdentities += pager
                        id = pagerIdentities.lastIndex
                    }
                    val liveCurrent = pager.currentPage
                    val liveSettled = pager.settledPage
                    val size = sample.itemKeys.size
                    "$kind stage=${sample.stage} owner=${sample.ownerKey} pager=$id " +
                        "keys=${sample.itemKeys} selected=${sample.previousSelectedKey}->${sample.selectedKey} " +
                        "recordedCurrent=${sample.recordedCurrentPage} " +
                        "recordedSettled=${sample.recordedSettledPage} " +
                        "recordedOffset=${sample.recordedOffset} " +
                        "composedActive=${sample.composedActiveKey} " +
                        "liveCurrent=$liveCurrent:${sample.itemKeys[liveCurrent % size]} " +
                        "liveSettled=$liveSettled:${sample.itemKeys[liveSettled % size]} " +
                        "liveOffset=${pager.currentPageOffsetFraction} scrolling=${pager.isScrollInProgress}"
                }.also { observations.clear() }
            }
            println("HERO-DIAG $label samples=${samples.size}")
            samples.forEach { println("HERO-DIAG $it") }
            val displayed = listOf("Hero 1", "Hero 0", "Hero 3").filter { title ->
                runCatching { compose.onNodeWithText(title).assertIsDisplayed() }.isSuccess
            }
            println("HERO-DIAG $label mergedDisplayed=$displayed")
        }
        compose.setContent {
            MaterialTheme {
                HomeHeroSection(
                    items = heroItems.value,
                    modifier = Modifier.width(390.dp).testTag("hero"),
                    selectionOwnerKey = owner.value,
                    selectionDiagnostic = ::observe,
                )
            }
        }
        compose.onNodeWithText("Hero 0").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        swipeRight()
        compose.mainClock.advanceTimeBy(1_000L)
        commitPointerFrame()
        compose.onNodeWithText("Hero 2").assertIsDisplayed()

        // Same-size reorder changes the numeric index, not the title.
        compose.runOnIdle { heroItems.value = listOf(items[2], items[0], items[1]) }
        commitPointerFrame()
        compose.onNodeWithText("Hero 2").assertIsDisplayed()

        // Resize while the selected identity is still available.
        compose.runOnIdle { heroItems.value = listOf(items[1], items[2], items[0], items[3]) }
        commitPointerFrame()
        compose.onNodeWithText("Hero 2").assertIsDisplayed()

        // Hydrating presentation data without changing item identities does not reset selection.
        compose.runOnIdle {
            heroItems.value = heroItems.value.map { if (it.id == "hero-2") it.copy(name = "Hydrated Hero 2") else it }
        }
        commitPointerFrame()
        compose.onNodeWithText("Hydrated Hero 2").assertIsDisplayed()

        compose.runOnIdle { heroItems.value = listOf(items[1], items[0], items[3]) }
        commitPointerFrame()
        compose.onNodeWithText("Hero 1").assertIsDisplayed()
        swipeRight()
        compose.mainClock.advanceTimeBy(1_000L)
        commitPointerFrame()
        compose.onNodeWithText("Hero 3").assertIsDisplayed()

        // Same catalogue identities, different local owner: never restore the prior selection.
        compose.runOnIdle { owner.value = "fixture-owner-b" }
        commitPointerFrame()
        // Distinguish stale selection from a new title that is not placed during layout.
        try {
            compose.onNodeWithText("Hero 1").assertExists()
            compose.onNodeWithText("Hero 1").assertIsDisplayed()
        } catch (original: AssertionError) {
            // Do not change the original failure. Advance additional frames
            // only after it has already occurred, and preserve the throwable.
            runCatching {
                dump("original failed frame")
                repeat(6) { frame ->
                    commitPointerFrame()
                    dump("additional frame ${frame + 1}")
                }
            }.exceptionOrNull()?.let { original.addSuppressed(it) }
            throw original
        }
        dump("original passed frame")
    }

    @Test
    fun sameIndexReorderKeepsHeldTouchAndNewPagerAutoplayRearms() {
        val heroItems = mutableStateOf(items.take(3))
        val owner = mutableStateOf("fixture-owner-a")
        compose.setContent {
            MaterialTheme {
                HomeHeroSection(
                    items = heroItems.value,
                    modifier = Modifier.width(390.dp).testTag("hero"),
                    selectionOwnerKey = owner.value,
                )
            }
        }
        compose.onNodeWithText("Hero 0").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("hero").performTouchInput {
            down(Offset(width * 0.5f, height * 0.2f))
        }
        commitPointerFrame()
        // The selected item stays at index zero but the actual pager mapping changes.
        compose.runOnIdle { heroItems.value = listOf(items[0], items[2], items[1]) }
        commitPointerFrame()
        compose.mainClock.advanceTimeBy(10_000L)
        compose.onNodeWithText("Hero 0").assertIsDisplayed()

        compose.onNodeWithTag("hero").performTouchInput { up(0) }
        commitPointerFrame()
        compose.mainClock.advanceTimeBy(7_000L)
        compose.onNodeWithText("Hero 0").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(2_000L)
        compose.onNodeWithText("Hero 2").assertIsDisplayed()

        swipeRight()
        compose.mainClock.advanceTimeBy(1_000L)
        commitPointerFrame()
        compose.onNodeWithText("Hero 0").assertIsDisplayed()
        // A new owner's initial pager is at the same numeric page. Its timer must still be new.
        compose.runOnIdle { owner.value = "fixture-owner-b" }
        commitPointerFrame()
        compose.mainClock.advanceTimeBy(7_000L)
        compose.onNodeWithText("Hero 0").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(2_000L)
        compose.onNodeWithText("Hero 2").assertIsDisplayed()
    }

    @Test
    fun observerDeliversLastPointerReleaseAndGestureCancellation() {
        val transitions = mutableListOf<Boolean>()
        compose.setContent {
            val pagerState = rememberPagerState(pageCount = { 2 })
            Box(
                Modifier.size(200.dp)
                    .testTag("touch-observer")
                    .observeHomeHeroTouch(pagerState, 2) { transitions += it },
            )
        }
        compose.mainClock.autoAdvance = false
        commitPointerFrame()

        val observer = compose.onNodeWithTag("touch-observer")
        observer.performTouchInput {
            down(0, Offset(width * 0.4f, height * 0.3f))
            down(1, Offset(width * 0.6f, height * 0.3f))
        }
        commitPointerFrame()
        compose.runOnIdle { assertEquals(listOf(true), transitions) }
        compose.mainClock.advanceTimeBy(10_000L)

        observer.performTouchInput { up(0) }
        commitPointerFrame()
        compose.runOnIdle { assertEquals(listOf(true), transitions) }
        compose.mainClock.advanceTimeBy(10_000L)

        observer.performTouchInput { up(1) }
        commitPointerFrame()
        compose.runOnIdle { assertEquals(listOf(true, false), transitions) }

        observer.performTouchInput { down(center) }
        commitPointerFrame()
        compose.runOnIdle { assertEquals(listOf(true, false, true), transitions) }
        compose.mainClock.advanceTimeBy(10_000L)
        observer.performTouchInput { cancel() }
        commitPointerFrame()
        compose.runOnIdle { assertEquals(listOf(true, false, true, false), transitions) }
    }

    /** Commit pointer-triggered recomposition before measuring the next dwell on the paused clock. */
    private fun commitPointerFrame() {
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    private fun showHero(onItemClick: ((MetaPreview) -> Unit)? = null) {
        compose.setContent {
            MaterialTheme {
                HomeHeroSection(
                    items = items,
                    modifier = Modifier.width(390.dp).testTag("hero"),
                    onItemClick = onItemClick,
                )
            }
        }
        compose.onNodeWithText("Hero 0").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
    }

    private fun swipeRight() {
        compose.onNodeWithTag("hero").performTouchInput {
            swipe(Offset(width * 0.3f, height * 0.3f), Offset(width * 0.7f, height * 0.3f))
        }
    }

    private fun assertWrapFrames(expectedIndex: Int) {
        val intermediateTitle = (1..6)
            .map { hasText("Hero $it") }
            .reduce { matcher, next -> matcher or next }
        repeat(100) {
            compose.mainClock.advanceTimeByFrame()
            compose.onAllNodes(intermediateTitle).assertCountEquals(0)
        }
        compose.onNodeWithText("Hero $expectedIndex").assertIsDisplayed()
    }
}
