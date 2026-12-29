package com.nuvio.app.features.home.components

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeHeroActiveTitleMotionTest {
    @Test
    fun onlyTheSelectedTitleOwnsVisibleInkAtEitherHandoffSide() {
        for (selected in 0..1) {
            val first = heroTitleOpacity(active = selected == 0)
            val second = heroTitleOpacity(active = selected == 1)
            assertEquals(1f, first + second)
            assertEquals(0f, first * second)
        }
    }

    @Test
    fun selectedTitleMovementIsBoundedAndContinuousAtNearestPageHandoff() {
        val profile = HomeHeroMotionProfile.FULL
        for (step in -200..200) {
            val offset = step / 100f
            val displacement = profile.activeTitleSwipeOffsetFraction(offset)
            assertTrue(abs(displacement) <= 0.0112501f)
            assertEquals(displacement, -profile.activeTitleSwipeOffsetFraction(-offset), 0.000001f)
            if (abs(offset) >= 0.5f || offset == 0f) assertEquals(0f, abs(displacement))
        }
        assertEquals(0.01125f, abs(profile.activeTitleSwipeOffsetFraction(0.25f)), 0.000001f)
        // The title switches from the old page at -0.5 to the new at +0.5.
        // Equal one-sided slopes avoid a sudden change in visible spatial motion.
        val beforeHandoff = (profile.activeTitleSwipeOffsetFraction(-0.5f) -
            profile.activeTitleSwipeOffsetFraction(-0.499f)) / -0.001f
        val afterHandoff = (profile.activeTitleSwipeOffsetFraction(0.499f) -
            profile.activeTitleSwipeOffsetFraction(0.5f)) / -0.001f
        assertEquals(beforeHandoff, afterHandoff, 0.00001f)
    }

    @Test
    fun reducedMotionAndNonfiniteOffsetsCannotDisplaceTitle() {
        for (offset in listOf(-2f, -0.5f, -0.25f, 0f, 0.25f, 0.5f, 2f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertEquals(0f, abs(HomeHeroMotionProfile.REDUCED.activeTitleSwipeOffsetFraction(offset)))
        }
        assertEquals(0f, abs(HomeHeroMotionProfile.FULL.activeTitleSwipeOffsetFraction(Float.NaN)))
        assertEquals(0f, abs(HomeHeroMotionProfile.FULL.activeTitleSwipeOffsetFraction(Float.NEGATIVE_INFINITY)))
    }
}
