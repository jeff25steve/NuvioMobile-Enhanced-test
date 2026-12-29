package com.nuvio.app.features.home

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import com.nuvio.app.features.home.components.HomeHeroSection
import com.nuvio.app.features.home.components.observeHomeHeroTouch
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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
    @Config(qualifiers = "en-rUS-w390dp-h844dp")
    fun cancelledHorizontalDragRestoresOriginalPageAndRestartsFullDwell() {
        showHero()
        compose.mainClock.advanceTimeBy(7_500L)
        val hero = compose.onNodeWithTag("hero")
        hero.performTouchInput {
            down(Offset(width * 0.8f, height * 0.2f))
            // A real release here would pass the page-change threshold.
            moveTo(Offset(width * 0.2f, height * 0.2f))
        }
        commitPointerFrame()
        hero.performTouchInput { cancel() }
        commitPointerFrame()

        // Allow any requested snap/remeasure, and keep the original page
        // visible without allowing a full auto-cycle dwell to elapse.
        compose.mainClock.advanceTimeBy(1_000L)
        compose.onNodeWithText("Hero 0").assertIsDisplayed()
        compose.onAllNodes(hasText("Hero 1")).assertCountEquals(0)
        val dots = compose.onNodeWithContentDescription("Featured titles")
        dots.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "1 of 8"))

        compose.mainClock.advanceTimeBy(5_500L)
        compose.onNodeWithText("Hero 0").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(2_500L)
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
    @Config(qualifiers = "en-rUS-w390dp-h844dp")
    fun cardIndicatorHoldAndCurrentDotTapRestartFullDwell() {
        compose.setContent {
            MaterialTheme {
                HomeHeroSection(
                    items = items, heroStyle = HomeHeroStyle.CARD,
                    modifier = Modifier.width(390.dp).testTag("hero"),
                    trailerPlaybackEnabled = false,
                )
            }
        }
        val dots = compose.onNodeWithContentDescription("Featured titles")
        fun assertSelected(position: Int) {
            dots.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "$position of 8"))
        }
        assertSelected(1)
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(7_500L)
        // Hold the selected pill and a second finger on the sibling artwork;
        // the one enclosing observer must keep the original dwell paused
        // until both are released, regardless of which child received input.
        val hero = compose.onNodeWithTag("hero")
        val heroBounds = hero.fetchSemanticsNode().boundsInRoot
        val dotBounds = dots.fetchSemanticsNode().boundsInRoot
        val firstDot = Offset(
            dotBounds.left - heroBounds.left + dotBounds.width * 0.08f,
            dotBounds.center.y - heroBounds.top,
        )
        hero.performTouchInput {
            down(0, firstDot)
            down(1, Offset(width * 0.5f, height * 0.25f))
        }
        commitPointerFrame()
        compose.mainClock.advanceTimeBy(10_000L)
        assertSelected(1)
        hero.performTouchInput { up(1) }
        commitPointerFrame()
        compose.mainClock.advanceTimeBy(10_000L)
        assertSelected(1)
        hero.performTouchInput { up(0) }
        commitPointerFrame()
        compose.mainClock.advanceTimeBy(7_000L)
        assertSelected(1)

        // Tap the already selected dot, which does not change the page but
        // must independently renew the full dwell interval.
        dots.performTouchInput { click(Offset(width * 0.08f, height * 0.5f)) }
        commitPointerFrame()
        compose.mainClock.advanceTimeBy(7_000L)
        assertSelected(1)
        compose.mainClock.advanceTimeBy(2_000L)
        assertSelected(2)
    }

    @Test
    fun rightToLeftPhysicalSwipeAdvancesAndReversesLogicalPages() {
        showHero(layoutDirection = LayoutDirection.Rtl)
        swipeRight()
        compose.mainClock.advanceTimeBy(2_000L)
        compose.onNodeWithText("Hero 1").assertIsDisplayed()

        compose.onNodeWithTag("hero").performTouchInput {
            swipe(Offset(width * 0.7f, height * 0.3f), Offset(width * 0.3f, height * 0.3f))
        }
        compose.mainClock.advanceTimeBy(2_000L)
        compose.onNodeWithText("Hero 0").assertIsDisplayed()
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
    @Test
    @Config(qualifiers = "en-rUS-w390dp-h844dp")
    fun washArtworkFollowsVisibleTitleDuringAnimatedIndicatorSelection() {
        // Distinct local-only artwork identities; no external image provider or palette sampling.
        // This verifies the active URL published to DynamicArtworkBackground, not its pixels.
        val firstUrl = "file:///android_asset/nuvio-test-hero-wash-first.png"
        val secondUrl = "file:///android_asset/nuvio-test-hero-wash-second.png"
        val first = MetaPreview(id = "wash-first", type = "movie", name = "Warm title", poster = firstUrl, banner = firstUrl)
        val second = MetaPreview(id = "wash-second", type = "movie", name = "Cool title", poster = secondUrl, banner = secondUrl)
        var published: String? = null
        compose.setContent {
            MaterialTheme {
                HomeHeroSection(
                    items = listOf(first, second),
                    modifier = Modifier.width(390.dp).testTag("hero"),
                    trailerPlaybackEnabled = false,
                    onActiveArtworkChange = { published = it },
                )
            }
        }
        compose.onNodeWithText(first.name).assertIsDisplayed()
        compose.runOnIdle { assertEquals(firstUrl, published) }
        compose.mainClock.autoAdvance = false
        try {
            compose.onNodeWithContentDescription("Featured titles")
                .performSemanticsAction(SemanticsActions.SetProgress) { select ->
                    assertTrue(select(1f))
                }
            var outgoingFrames = 0
            var incomingFrames = 0
            repeat(60) {
                commitPointerFrame()
                val outgoing = compose.onAllNodes(hasText(first.name)).fetchSemanticsNodes().isNotEmpty()
                val incoming = compose.onAllNodes(hasText(second.name)).fetchSemanticsNodes().isNotEmpty()
                assertTrue(outgoing xor incoming, "Exactly one title owns each animation frame")
                val expected = if (outgoing) {
                    outgoingFrames++
                    firstUrl
                } else {
                    incomingFrames++
                    secondUrl
                }
                compose.runOnIdle { assertEquals(expected, published, "Published wash must follow the visible title") }
            }
            assertTrue(outgoingFrames > 0, "Exercise animation frames before the selected title changes")
            assertTrue(incomingFrames > 0, "Exercise the incoming title after the page changes")
            compose.onNodeWithText(second.name).assertIsDisplayed()
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    // SDK35 native graphics supports the actual indicator's child shader.
    @Config(sdk = [35], qualifiers = "en-rUS-w390dp-h844dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun selectionSurvivesSameSessionReorderResizeButResetsOnRemovalOrSessionLoss() {
        val heroItems = mutableStateOf(items.take(3))
        val sessionEpoch = mutableStateOf<Long?>(1L)
        var clicked: String? = null
        compose.setContent {
            MaterialTheme {
                HomeHeroSection(
                    items = heroItems.value,
                    modifier = Modifier.width(390.dp).testTag("hero"),
                    selectionSessionEpoch = sessionEpoch.value,
                    trailerPlaybackEnabled = false,
                    onItemClick = { clicked = it.id },
                )
            }
        }
        compose.onNodeWithText("Hero 0").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        // The original #744 diagnostic established that the outer update can
        // precede the committed pager layout by one frame. Commit both before
        // checking actual title/action/dot agreement, never a fixed wall sleep.
        fun assertSelection(title: String, id: String, position: Int, count: Int) {
            repeat(2) { commitPointerFrame() }
            compose.onNodeWithText(title).assertIsDisplayed()
            val allTitles = (items.map { it.name } + "Hydrated Hero 2")
                .filterNot { it == title }.map { hasText(it) }.reduce { a, b -> a or b }
            compose.onAllNodes(allTitles).assertCountEquals(0)
            compose.onNodeWithContentDescription("Featured titles")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "$position of $count"))
            compose.runOnIdle { clicked = null }
            compose.onNodeWithText(title).performTouchInput { click(center) }
            compose.runOnIdle { assertEquals(id, clicked) }
        }
        try {
            swipeRight()
            compose.mainClock.advanceTimeBy(1_000L)
            assertSelection("Hero 2", "hero-2", 3, 3)
            captureSelectionEvidence("before-reorder")

            compose.runOnIdle { heroItems.value = listOf(items[2], items[0], items[1]) }
            assertSelection("Hero 2", "hero-2", 1, 3)
            captureSelectionEvidence("after-reorder")
            compose.runOnIdle { heroItems.value = listOf(items[1], items[2], items[0], items[3]) }
            assertSelection("Hero 2", "hero-2", 2, 4)
            captureSelectionEvidence("after-resize")
            compose.runOnIdle {
                heroItems.value = heroItems.value.map { if (it.id == "hero-2") it.copy(name = "Hydrated Hero 2") else it }
            }
            assertSelection("Hydrated Hero 2", "hero-2", 2, 4)

            compose.runOnIdle { heroItems.value = listOf(items[1], items[0], items[3]) }
            assertSelection("Hero 1", "hero-1", 1, 3)
            swipeRight()
            compose.mainClock.advanceTimeBy(1_000L)
            assertSelection("Hero 3", "hero-3", 3, 3)

            // Losing the ready UI session resets only local selection; raw
            // legacy hero content is still visible and explicitly actionable.
            compose.runOnIdle { sessionEpoch.value = null }
            assertSelection("Hero 1", "hero-1", 1, 3)
            swipeRight()
            compose.mainClock.advanceTimeBy(1_000L)
            assertSelection("Hero 3", "hero-3", 3, 3)
            // While the session is unknown, a remap falls back to the first item.
            compose.runOnIdle { heroItems.value = listOf(items[0], items[1], items[3]) }
            assertSelection("Hero 0", "hero-0", 1, 3)
            swipeRight()
            compose.mainClock.advanceTimeBy(1_000L)
            assertSelection("Hero 3", "hero-3", 3, 3)

            // New UI session with precisely the same raw keys: first item,
            // not a relabelled source proof or restored previous selection.
            compose.runOnIdle { sessionEpoch.value = 2L }
            assertSelection("Hero 0", "hero-0", 1, 3)
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w390dp-h844dp")
    fun sameSessionPagerRemapKeepsHeldTouchAndNewSessionRestartsDwell() {
        val heroItems = mutableStateOf(items.take(3))
        val sessionEpoch = mutableStateOf<Long?>(1L)
        compose.setContent {
            MaterialTheme {
                HomeHeroSection(
                    items = heroItems.value,
                    modifier = Modifier.width(390.dp).testTag("hero"),
                    selectionSessionEpoch = sessionEpoch.value,
                    trailerPlaybackEnabled = false,
                )
            }
        }
        compose.onNodeWithText("Hero 0").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        try {
            val hero = compose.onNodeWithTag("hero")
            hero.performTouchInput { down(Offset(width * 0.5f, height * 0.2f)) }
            commitPointerFrame()
            compose.runOnIdle { heroItems.value = listOf(items[0], items[2], items[1]) }
            repeat(2) { commitPointerFrame() }
            compose.mainClock.advanceTimeBy(10_000L)
            compose.onNodeWithText("Hero 0").assertIsDisplayed()
            hero.performTouchInput { up(0) }
            commitPointerFrame()
            compose.mainClock.advanceTimeBy(7_000L)
            compose.onNodeWithText("Hero 0").assertIsDisplayed()
            compose.mainClock.advanceTimeBy(2_000L)
            compose.onNodeWithText("Hero 2").assertIsDisplayed()

            swipeRight()
            compose.mainClock.advanceTimeBy(1_000L)
            repeat(2) { commitPointerFrame() }
            compose.onNodeWithText("Hero 0").assertIsDisplayed()
            compose.runOnIdle { sessionEpoch.value = 2L }
            repeat(2) { commitPointerFrame() }
            compose.mainClock.advanceTimeBy(7_000L)
            compose.onNodeWithText("Hero 0").assertIsDisplayed()
            compose.mainClock.advanceTimeBy(2_000L)
            compose.onNodeWithText("Hero 2").assertIsDisplayed()
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w390dp-h844dp")
    fun heldIndicatorPressDoesNotRetargetAcrossSameSessionReorder() {
        val heroItems = mutableStateOf(items.take(3))
        compose.setContent {
            MaterialTheme {
                HomeHeroSection(
                    items = heroItems.value,
                    modifier = Modifier.width(390.dp).testTag("hero"),
                    selectionSessionEpoch = 1L,
                    trailerPlaybackEnabled = false,
                )
            }
        }
        val dots = compose.onNodeWithContentDescription("Featured titles")
        compose.onNodeWithText("Hero 0").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        try {
            // At page zero the final inactive dot occupies the rightmost
            // eight of 64dp. Capture its physical location on actual down.
            dots.performTouchInput { down(Offset(width * 0.94f, height * 0.5f)) }
            commitPointerFrame()
            // Index two was Hero 2 but is now Hero 1. This press must cancel,
            // not retarget a freshly mapped pager via rememberUpdatedState.
            compose.runOnIdle { heroItems.value = listOf(items[0], items[2], items[1]) }
            repeat(2) { commitPointerFrame() }
            dots.performTouchInput { up(0) }
            commitPointerFrame()
            compose.mainClock.advanceTimeBy(1_000L)
            compose.onNodeWithText("Hero 0").assertIsDisplayed()
            dots.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "1 of 3"))

            // A fresh direct press at the same physical dot is still valid.
            dots.performTouchInput { click(Offset(width * 0.94f, height * 0.5f)) }
            commitPointerFrame()
            compose.mainClock.advanceTimeBy(1_000L)
            compose.onNodeWithText("Hero 1").assertIsDisplayed()
            dots.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "3 of 3"))
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    private fun captureSelectionEvidence(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "home-hero-selection-$name.png").outputStream().use { stream ->
            val image = compose.onNodeWithTag("hero").captureToImage().asAndroidBitmap()
            try {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
            } finally {
                image.recycle()
            }
        }
    }

    private fun commitPointerFrame() {
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    private fun showHero(
        onItemClick: ((MetaPreview) -> Unit)? = null,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                MaterialTheme {
                    HomeHeroSection(
                        items = items,
                        modifier = Modifier.width(390.dp).testTag("hero"),
                        onItemClick = onItemClick,
                    )
                }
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
