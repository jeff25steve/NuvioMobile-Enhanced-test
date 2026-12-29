package com.nuvio.app.features.home.components

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeHeroMotionTest {
    @Test
    fun fullBleedSwipePreservesCoverageAtAllOffsetsAndRest() {
        val profile = homeHeroMotionProfile(reducedMotion = false, cardStyle = false)
        assertEquals(1f, profile.artworkSwipeScale(0f))
        for (step in -200..200) {
            val offset = step / 100f
            val translation = profile.artworkSwipeOffsetFraction(offset)
            val margin = (profile.artworkSwipeScale(offset) - 1f) / 2f
            assertEquals(abs(translation), margin, 0.000001f)
            assertTrue(abs(translation) <= 0.04f)
            assertEquals(translation, -profile.artworkSwipeOffsetFraction(-offset), 0.000001f)
        }
    }

    @Test
    fun scrollIsBoundedToHeroAndDensityIndependent() {
        val profile = HomeHeroMotionProfile.FULL
        assertEquals(0f, profile.scrollTranslationY(-50f, 600f))
        assertEquals(0f, profile.scrollTranslationY(Float.NaN, 600f))
        assertEquals(1f, profile.scrollScale(Float.POSITIVE_INFINITY, 600f))
        assertEquals(1f, profile.scrollScale(100f, 0f))
        assertEquals(profile.scrollScale(300f, 600f), profile.scrollScale(900f, 1800f))
        assertEquals(180f, profile.scrollTranslationY(900f, 600f), 0.0001f)
        assertEquals(1.08f, profile.scrollScale(900f, 600f), 0.000001f)
    }

    @Test
    fun cardNeverMovesArtworkAndReducedMotionDisablesAllSpatialTransforms() {
        val card = homeHeroMotionProfile(reducedMotion = false, cardStyle = true)
        assertEquals(0f, abs(card.artworkSwipeOffsetFraction(1f)))
        assertEquals(1f, card.artworkSwipeScale(1f))
        assertTrue(abs(card.contentSwipeOffsetFraction(1f)) > 0f)
        for (cardStyle in listOf(false, true)) {
            val reduced = homeHeroMotionProfile(reducedMotion = true, cardStyle = cardStyle)
            for (offset in listOf(-2f, -0.5f, 0f, 0.5f, 2f, Float.NaN, Float.POSITIVE_INFINITY)) {
                assertEquals(0f, abs(reduced.artworkSwipeOffsetFraction(offset)))
                assertEquals(1f, reduced.artworkSwipeScale(offset))
                assertEquals(0f, abs(reduced.contentSwipeOffsetFraction(offset)))
                assertEquals(0f, reduced.scrollTranslationY(offset, 600f))
                assertEquals(1f, reduced.scrollScale(offset, 600f))
            }
        }
    }
}
