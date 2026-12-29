package com.nuvio.app.features.home.components

import com.nuvio.app.features.watchprogress.ContinueWatchingSectionStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeHeroSectionTest {
    @Test
    fun scrollZoomFollowsVisibleFractionAcrossDensities() {
        assertEquals(1f, heroBackgroundScrollScale(0f, 0f))
        assertEquals(1f, heroBackgroundScrollScale(0f, 600f))
        assertEquals(heroBackgroundScrollScale(300f, 600f), heroBackgroundScrollScale(900f, 1800f))
        assertTrue(heroBackgroundScrollScale(1000f, 600f) <= 1.08f)
    }

    @Test
    fun genreLinePreservesProviderSpellingAndSkipsRepeats() {
        assertEquals(listOf("Sci-Fi", "Drama"), heroGenres(listOf(" ", " Sci-Fi ", "sci-fi", "Drama", "Mystery")))
        assertEquals(emptyList(), heroGenres(listOf("", " ")))
    }

    @Test
    fun titleRemainsOpaqueForTheSelectedOwnerAndNeverOverprintsItsNeighbour() {
        assertEquals(1f, heroTitleOpacity(active = true))
        assertEquals(0f, heroTitleOpacity(active = false))
        // Pager selection and title action use this same currentPage owner.
        // On either side of the midpoint, exactly one title remains opaque,
        // never the old zero-plus-zero handoff or a two-title crossfade.
        for (currentPage in 0..1) {
            val first = heroTitleOpacity(active = currentPage == 0)
            val second = heroTitleOpacity(active = currentPage == 1)
            assertEquals(1f, first + second)
            assertEquals(0f, first * second)
        }
    }

    @Test
    fun wideLogosReleaseUnusedSpaceWhileTallMarksKeepTheirFullBox() {
        assertEquals(40, heroLogoHeight(240, 92, 6f))
        assertEquals(92, heroLogoHeight(240, 92, 1f))
        assertEquals(92, heroLogoHeight(240, 92, Float.NaN))
        assertEquals(92, heroLogoHeight(240, 92, 0f))
    }

    @Test
    fun fullBleedOnlyZoomsEnoughToCoverSwipeTravel() {
        assertEquals(1f, heroSwipeScale(0f))
        for (i in -100..100) {
            val offset = i / 100f
            val margin = (heroSwipeScale(offset) - 1f) / 2f
            assertEquals(kotlin.math.abs(offset * HERO_BACKGROUND_PARALLAX), margin, 0.00001f)
        }
    }

    @Test
    fun twoItemPagerSharesIndicatorProgressInEitherDirection() {
        assertEquals(0.35f, heroItemVisibility(80, 0.35f, 1, 2), 0.001f)
        assertEquals(0.35f, heroItemVisibility(80, -0.35f, 1, 2), 0.001f)
        assertEquals(0.65f, heroItemVisibility(80, 0.35f, 0, 2), 0.001f)
        assertEquals(0f, heroItemVisibility(80, -0.35f, 1, 8))
        assertEquals(0.35f, heroItemVisibility(80, -0.35f, 7, 8), 0.001f)
    }


    @Test
    fun `first and last indicators select adjacent pages across the loop`() {
        assertEquals(79, heroPageForItem(currentPage = 80, itemIndex = 7, itemCount = 8))
        assertEquals(88, heroPageForItem(currentPage = 87, itemIndex = 0, itemCount = 8))
    }

    @Test
    fun `indicators keep the current page when selecting the active title`() {
        assertEquals(83, heroPageForItem(currentPage = 83, itemIndex = 3, itemCount = 8))
    }

    @Test
    fun `indicators select the closest occurrence of a title`() {
        assertEquals(85, heroPageForItem(currentPage = 83, itemIndex = 5, itemCount = 8))
        assertEquals(81, heroPageForItem(currentPage = 83, itemIndex = 1, itemCount = 8))
    }

    @Test
    fun `mobile hero preserves portrait poster framing without continue watching`() {
        val layout = homeHeroLayout(
            maxWidthDp = 390f,
            viewportHeightDp = 844f,
        )

        assertEquals(false, layout.isTablet)
        assertEquals(585f, layout.heroHeight.value, 0.001f)
    }

    @Test
    fun `tablet hero height remains width driven even with viewport height`() {
        val layout = homeHeroLayout(
            maxWidthDp = 840f,
            viewportHeightDp = 1200f,
        )

        assertEquals(true, layout.isTablet)
        assertEquals(386.4f, layout.heroHeight.value, 0.001f)
    }

    @Test
    fun `mobile hero height leaves room for continue watching card section`() {
        val viewportHeight = 844f
        val continueWatchingLayout = rememberContinueWatchingLayout(maxWidthDp = 390f)
        val continueWatchingHeight = continueWatchingSectionHeightEstimate(
            style = ContinueWatchingSectionStyle.Card,
            layout = continueWatchingLayout,
            basePosterWidthDp = 110,
        )
        val reserveHeight = continueWatchingHeroViewportReserveHeight(
            style = ContinueWatchingSectionStyle.Card,
            layout = continueWatchingLayout,
            basePosterWidthDp = 110,
        )
        val layout = homeHeroLayout(
            maxWidthDp = 390f,
            viewportHeightDp = viewportHeight,
            mobileBelowSectionHeightHintDp = reserveHeight.value,
        )

        assertTrue(viewportHeight - layout.heroHeight.value - continueWatchingHeight.value >= 24f)
    }

    @Test
    fun `mobile hero can shrink below default minimum to fit short viewport`() {
        val layout = homeHeroLayout(
            maxWidthDp = 390f,
            viewportHeightDp = 568f,
            mobileBelowSectionHeightHintDp = 300f,
        )

        assertEquals(false, layout.isTablet)
        assertEquals(268f, layout.heroHeight.value, 0.001f)
    }
}
