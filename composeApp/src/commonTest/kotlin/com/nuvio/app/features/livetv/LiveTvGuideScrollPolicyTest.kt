package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull

class LiveTvGuideScrollPolicyTest {
    private val minute = 60_000L
    private val window = 1_767_137_400_000L
    private val ppm = 8f
    private val max = 5_000

    @Test fun initialAndExplicitNowUseFifteenMinuteLead() {
        val initial = liveTvGuideScrollPlan(null, 0, window + 45 * minute, window, ppm, max)
        assertEquals(240, initial.offsetPx)
        assertEquals(240, initial.anchor.followedOffsetPx)
        val now = liveTvGuideScrollPlan(initial.anchor, 1700, window + 50 * minute, window, ppm, max, forceNow = true)
        assertEquals(280, now.offsetPx)
        assertEquals(280, now.anchor.followedOffsetPx)
    }

    @Test fun futureBrowsePreservesAbsoluteTimeAcrossSlotAndMidnight() {
        val initial = liveTvGuideScrollPlan(null, 0, window + 45 * minute, window, ppm, max)
        val nextWindow = window + 30 * minute
        val next = liveTvGuideScrollPlan(initial.anchor, 1440, nextWindow + 30 * minute, nextWindow, ppm, max)
        assertEquals(1200, next.offsetPx)
        assertNull(next.anchor.followedOffsetPx)
        val subsequent = liveTvGuideScrollPlan(next.anchor, 1200, nextWindow + 60 * minute, nextWindow + 30 * minute, ppm, max)
        assertEquals(960, subsequent.offsetPx)
    }

    @Test fun unchangedAutoPositionFollowsNowButSameWindowDoesNotRecenter() {
        val initial = liveTvGuideScrollPlan(null, 0, window + 59 * minute, window, ppm, max)
        val paused = liveTvGuideScrollPlan(initial.anchor, initial.offsetPx, window + 59 * minute + 45_000, window, ppm, max)
        assertEquals(initial.offsetPx, paused.offsetPx)
        val nextWindow = window + 30 * minute
        val next = liveTvGuideScrollPlan(paused.anchor, paused.offsetPx, nextWindow + 31 * minute, nextWindow, ppm, max)
        assertEquals(128, next.offsetPx)
        assertEquals(128, next.anchor.followedOffsetPx)
    }

    @Test fun densityChangePreservesBrowsedAbsoluteTimeAndClamps() {
        val initial = liveTvGuideScrollPlan(null, 0, window + 45 * minute, window, ppm, max)
        val denser = liveTvGuideScrollPlan(initial.anchor, 1200, window + 45 * minute, window, 12f, max)
        assertEquals(1800, denser.offsetPx)
        val roll = liveTvGuideScrollPlan(denser.anchor, 1800, window + 100 * minute, window + 60 * minute, 12f, 900)
        assertEquals(900, roll.offsetPx)
        val past = liveTvGuideScrollPlan(initial.anchor, 0, window + 60 * minute, window + 30 * minute, ppm, max)
        assertEquals(0, past.offsetPx)
    }

    @Test fun activeDensityGestureMovementIsAppliedToRemappedAnchorAndStopsFollowing() {
        val initial = liveTvGuideScrollPlan(null, 0, window + 45 * minute, window, ppm, max)
        val moved = liveTvGuideScrollPlan(
            initial.anchor, 960, window + 45 * minute, window, 4f, 600, movementAfterMeasurePx = -40,
        )
        assertEquals(440, moved.offsetPx)
        assertNull(moved.anchor.followedOffsetPx)
        val fromFollow = liveTvGuideScrollPlan(
            initial.anchor, initial.offsetPx, window + 45 * minute, window, 4f, 600, movementAfterMeasurePx = 40,
        )
        assertEquals(160, fromFollow.offsetPx)
        assertNull(fromFollow.anchor.followedOffsetPx)
        val bounded = liveTvGuideScrollPlan(
            initial.anchor, 960, window + 45 * minute, window, 4f, 600, movementAfterMeasurePx = Int.MIN_VALUE,
        )
        assertEquals(0, bounded.offsetPx)
    }

    @Test fun viewportOnlyShowsReturnWhenRealMarkerIsOutside() {
        assertFalse(liveTvGuideNowIsOutsideViewport(0, 0, window + 45 * minute, window, ppm))
        assertFalse(liveTvGuideNowIsOutsideViewport(160, 300, window + 45 * minute, window, ppm))
        assertTrue(liveTvGuideNowIsOutsideViewport(361, 300, window + 45 * minute, window, ppm))
        assertTrue(liveTvGuideNowIsOutsideViewport(0, 360, window + 45 * minute, window, ppm))
        assertFalse(liveTvGuideNowIsOutsideViewport(0, 360, window - minute, window, ppm))
        assertFalse(liveTvGuideNowIsOutsideViewport(0, 360, window + 721 * minute, window, ppm))
        assertFalse(liveTvGuideNowIsOutsideViewport(Int.MAX_VALUE, Int.MAX_VALUE, window + 45 * minute, window, Float.NaN))
    }

    @Test fun boundedOffsetsRejectInvalidDensityAndNeverOverflow() {
        assertEquals(0, liveTvGuideNowOffsetPx(Long.MAX_VALUE, Long.MIN_VALUE, Float.NaN, max))
        assertEquals(max, liveTvGuideNowOffsetPx(Long.MAX_VALUE, Long.MIN_VALUE, ppm, max))
        assertEquals(0, liveTvGuideNowOffsetPx(Long.MIN_VALUE, Long.MAX_VALUE, ppm, max))
        assertEquals(0, liveTvGuideNowOffsetPx(window + 45 * minute, window, ppm, 0))
    }
}
