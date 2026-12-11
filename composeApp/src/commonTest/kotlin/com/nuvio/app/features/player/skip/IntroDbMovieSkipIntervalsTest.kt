package com.nuvio.app.features.player.skip

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IntroDbMovieSkipIntervalsTest {
    @Test
    fun overlappingCreditsAreTruncatedBeforeThePostCreditsScene() {
        val intervals = IntroDbSegmentsResponse(
            outro = IntroDbSegment(startSec = 100.0, endSec = 200.0),
            postCredits = IntroDbSegment(startSec = 180.0, endSec = 230.0),
        ).movieSkipIntervals()

        assertEquals(
            listOf(
                SkipInterval(100.0, 180.0, "movie-credits", "introdb"),
                SkipInterval(180.0, 230.0, "post-credits", "introdb"),
            ),
            intervals,
        )
    }

    @Test
    fun nonOverlappingCreditsAndPostCreditsKeepTheirOriginalRanges() {
        val intervals = IntroDbSegmentsResponse(
            outro = IntroDbSegment(startSec = 100.0, endSec = 160.0),
            postCredits = IntroDbSegment(startSec = 180.0, endSec = 230.0),
        ).movieSkipIntervals()

        assertEquals(
            listOf(
                SkipInterval(100.0, 160.0, "movie-credits", "introdb"),
                SkipInterval(180.0, 230.0, "post-credits", "introdb"),
            ),
            intervals,
        )
    }

    @Test
    fun postCreditsCoveringTheWholeOutroDropsTheEmptyCreditsInterval() {
        val intervals = IntroDbSegmentsResponse(
            outro = IntroDbSegment(startSec = 100.0, endSec = 200.0),
            postCredits = IntroDbSegment(startSec = 90.0, endSec = 210.0),
        ).movieSkipIntervals()

        assertEquals(
            listOf(SkipInterval(90.0, 210.0, "post-credits", "introdb")),
            intervals,
        )
    }

    @Test
    fun millisecondFieldsAreConvertedToSecondsWhenSecondFieldsAreAbsent() {
        val intervals = IntroDbSegmentsResponse(
            outro = IntroDbSegment(startMs = 1_000L, endMs = 3_500L),
        ).movieSkipIntervals()

        assertEquals(
            listOf(SkipInterval(1.0, 3.5, "movie-credits", "introdb")),
            intervals,
        )
    }

    @Test
    fun nonFiniteNegativeAndNonPositiveRangesAreRejected() {
        val intervals = IntroDbSegmentsResponse(
            outro = IntroDbSegment(startSec = Double.NaN, endSec = 200.0),
            postCredits = IntroDbSegment(startSec = -1.0, endSec = 0.0),
        ).movieSkipIntervals()

        assertTrue(intervals.isEmpty())
    }
}
