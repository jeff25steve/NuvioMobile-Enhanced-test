package com.nuvio.app.features.player.skip

import com.nuvio.app.features.details.MetaVideo
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerNextEpisodeRulesTest {
    @Test
    fun duplicateCurrentEpisodeIsSkippedWithOneLinearPass() {
        val first = MetaVideo("first", "First", season = 1, episode = 2)
        val duplicate = first.copy(id = "duplicate")
        var reads = 0
        val videos = object : AbstractList<MetaVideo>() {
            override val size = 100
            override fun get(index: Int): MetaVideo {
                reads++
                return when (index) {
                    0 -> first
                    1 -> duplicate
                    else -> first.copy(episode = index + 1)
                }
            }
        }
        assertEquals(first.copy(episode = 3), PlayerNextEpisodeRules.resolveNextEpisode(videos, 1, 2))
        assertEquals(videos.size, reads)
    }

    @Test
    fun finalEpisodeWithDuplicateProviderRowsHasNoSuccessor() {
        val current = MetaVideo("current", "Current", season = 2, episode = 8)
        assertNull(PlayerNextEpisodeRules.resolveNextEpisode(listOf(current, current.copy(id = "alias")), 2, 8))
    }

    @Test
    fun nextEpisodeMatchesStableOrderForUnsortedAndIncompleteCatalogues() {
        val random = Random(42)
        val catalogue = listOf(0, 1, 2, Int.MAX_VALUE, null).flatMap { season ->
            listOf(null, 1, 2, 2, Int.MAX_VALUE).mapIndexed { index, episode ->
                MetaVideo("$season-$index", "Video", season = season, episode = episode)
            }
        }
        repeat(24) {
            val videos = catalogue.shuffled(random).take(random.nextInt(catalogue.size + 1))
            val ordered = videos.filter { it.season != null && it.episode != null }
                .sortedWith(compareBy(MetaVideo::season, MetaVideo::episode))
            for (seed in catalogue) {
                val index = ordered.indexOfFirst { it.season == seed.season && it.episode == seed.episode }
                val expected = if (index < 0) null else ordered.drop(index + 1).firstOrNull {
                    it.season != seed.season || it.episode != seed.episode
                }
                assertEquals(expected, PlayerNextEpisodeRules.resolveNextEpisode(videos, seed.season, seed.episode))
            }
        }
    }

    @Test
    fun preloadPositionSaturatesInsteadOfWrappingAtLongMax() {
        assertEquals(Long.MAX_VALUE, PlayerNextEpisodeRules.preloadPositionMs(Long.MAX_VALUE - 5L, 10L))
        assertEquals(11_000L, PlayerNextEpisodeRules.preloadPositionMs(1_000L, 10_000L))
    }

    private fun outro(startSec: Double, endSec: Double) =
        SkipInterval(startTime = startSec, endTime = endSec, type = "outro", provider = "introdb")

    @Test
    fun postCreditsSkipStartsAtTheOutroFollowedByAnExplicitScene() {
        val intervals = listOf(
            outro(startSec = 2_400.0, endSec = 2_520.0),
            SkipInterval(startTime = 2_525.0, endTime = 2_580.0, type = "post-credits", provider = "introdb"),
        )
        assertEquals(2_400_000L, PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }

    @Test
    fun postCreditsSkipStartsAtTheOutroFollowedByALongTail() {
        val intervals = listOf(outro(startSec = 2_400.0, endSec = 2_520.0))
        assertEquals(2_400_000L, PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }

    @Test
    fun noPostCreditsSkipWhenTheOutroEndsAtTheFileEnd() {
        val intervals = listOf(outro(startSec = 2_400.0, endSec = 2_598.0))
        assertNull(PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }

    @Test
    fun noPostCreditsSkipWithoutCreditsIntervals() {
        val intervals = listOf(
            SkipInterval(startTime = 60.0, endTime = 150.0, type = "intro", provider = "introdb"),
        )
        assertNull(PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }
    private val outroAfterFileEnd = listOf(outro(startSec = 2_506.0, endSec = 2_531.0))

    private fun shouldShowWithOutro(
        positionMs: Long,
        durationMs: Long,
        mode: NextEpisodeThresholdMode = NextEpisodeThresholdMode.MINUTES_BEFORE_END,
    ) = PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
        positionMs = positionMs,
        durationMs = durationMs,
        skipIntervals = outroAfterFileEnd,
        thresholdMode = mode,
        thresholdPercent = 99f,
        thresholdMinutesBeforeEnd = 1f,
    )

    @Test
    fun anOutroStartingAfterTheEndOfTheFileFallsBackToThePercentageThreshold() {
        val mode = NextEpisodeThresholdMode.PERCENTAGE
        assertFalse(shouldShowWithOutro(positionMs = 2_403_000L, durationMs = 2_428_000L, mode = mode))
        assertTrue(shouldShowWithOutro(positionMs = 2_404_000L, durationMs = 2_428_000L, mode = mode))
    }

    @Test
    fun anOutroStartingAfterTheEndOfTheFileFallsBackToTheMinutesThreshold() {
        assertFalse(shouldShowWithOutro(positionMs = 2_367_000L, durationMs = 2_428_000L))
        assertTrue(shouldShowWithOutro(positionMs = 2_368_000L, durationMs = 2_428_000L))
    }

    @Test
    fun anOutroEndingNearTheFileEndStillFiresAtTheOutroStart() {
        assertFalse(shouldShowWithOutro(positionMs = 2_505_000L, durationMs = 2_533_000L))
        assertTrue(shouldShowWithOutro(positionMs = 2_506_000L, durationMs = 2_533_000L))
    }

    @Test
    fun aShortHeuristicTailAfterAnOutroShowsNoCard() {
        assertFalse(shouldShowWithOutro(positionMs = 2_540_000L, durationMs = 2_550_000L))
    }

    @Test
    fun nextEpisodeTimingPlanNeverRescansStableTimelineDuringPositionTicks() {
        val raw = listOf(outro(2_400.0, 2_520.0), SkipInterval(2_525.0, 2_580.0, "post-credits", "introdb"))
        var reads = 0
        val intervals = object : AbstractList<SkipInterval>() {
            override val size = raw.size
            override fun get(index: Int): SkipInterval { reads++; return raw[index] }
        }
        val cache = NextEpisodeTimingCache()
        fun plan() = cache.plan(2_600_000L, intervals, NextEpisodeThresholdMode.PERCENTAGE, 99f, 1f)
        val warmed = plan()
        assertFalse(warmed.shouldShowCard(2_579_999L))
        assertTrue(warmed.shouldShowCard(2_580_000L))
        val readsAfterCard = reads
        assertTrue(readsAfterCard > 0)
        repeat(1_000) { assertFalse(warmed.shouldShowCard(it.toLong())) }
        assertEquals(readsAfterCard, reads)
        assertEquals(2_400_000L, warmed.postCreditsStartMs)
        assertTrue(reads > readsAfterCard)
        val readsAtWarmup = reads
        assertTrue(readsAtWarmup > 0)
        repeat(1_000) { positionMs ->
            val current = plan()
            assertFalse(current.shouldShowCard(positionMs.toLong()))
            assertEquals(2_400_000L, current.postCreditsStartMs)
        }
        assertEquals(readsAtWarmup, reads)
        assertTrue(warmed === plan())
    }

    @Test
    fun timingPlanInvalidatesEachStaticInput() {
        val intervals = listOf(outro(2_400.0, 2_598.0))
        val cache = NextEpisodeTimingCache()
        fun original() = cache.plan(2_600_000L, intervals, NextEpisodeThresholdMode.PERCENTAGE, 99f, 1f)
        var previous = original()
        assertTrue(previous.shouldShowCard(2_400_000L))
        val replaced = cache.plan(2_600_000L, listOf(outro(2_450.0, 2_598.0)), NextEpisodeThresholdMode.PERCENTAGE, 99f, 1f)
        assertTrue(replaced !== previous)
        assertFalse(replaced.shouldShowCard(2_400_000L))
        assertTrue(replaced.shouldShowCard(2_450_000L))
        previous = original()
        assertTrue(cache.plan(2_620_000L, intervals, NextEpisodeThresholdMode.PERCENTAGE, 99f, 1f) !== previous)
        previous = original()
        assertTrue(cache.plan(2_600_000L, intervals, NextEpisodeThresholdMode.MINUTES_BEFORE_END, 99f, 1f) !== previous)
        previous = original()
        assertTrue(cache.plan(2_600_000L, intervals, NextEpisodeThresholdMode.PERCENTAGE, 98f, 1f) !== previous)
        previous = original()
        assertTrue(cache.plan(2_600_000L, intervals, NextEpisodeThresholdMode.PERCENTAGE, 99f, 2f) !== previous)
    }

    @Test
    fun timingPlanKeepsIeeeAndOverflowBoundaries() {
        val cache = NextEpisodeTimingCache()
        val empty = emptyList<SkipInterval>()
        val none = cache.plan(0L, empty, NextEpisodeThresholdMode.PERCENTAGE, 99f, 1f)
        assertFalse(none.shouldShowCard(Long.MAX_VALUE))
        assertNull(none.postCreditsStartMs)
        val placeholder = cache.plan(120_999L, empty, NextEpisodeThresholdMode.MINUTES_BEFORE_END, 99f, 3.5f)
        assertFalse(placeholder.shouldShowCard(Long.MAX_VALUE))
        val nan = cache.plan(Long.MAX_VALUE, empty, NextEpisodeThresholdMode.PERCENTAGE, Float.NaN, 1f)
        assertFalse(nan.shouldShowCard(Long.MAX_VALUE))
        val minutesNan = cache.plan(2_600_000L, empty, NextEpisodeThresholdMode.MINUTES_BEFORE_END, 99f, Float.NaN)
        assertTrue(minutesNan.shouldShowCard(2_600_000L))
        assertFalse(minutesNan.shouldShowCard(2_599_999L))
        val minutes = cache.plan(Long.MAX_VALUE, empty, NextEpisodeThresholdMode.MINUTES_BEFORE_END, 99f, 0f)
        // Keep the existing Long difference semantics even at artificial input extremes.
        assertTrue(minutes.shouldShowCard(Long.MIN_VALUE))
        assertFalse(minutes.shouldShowCard(Long.MAX_VALUE - 1L))
        assertTrue(minutes.shouldShowCard(Long.MAX_VALUE))
    }

    @Test
    fun timingCacheUsesExactFloatInputBits() {
        val cache = NextEpisodeTimingCache()
        val empty = emptyList<SkipInterval>()
        val firstNaN = Float.fromBits(0x7fc00001)
        val secondNaN = Float.fromBits(0x7fc00002)
        fun plan(percent: Float, minutes: Float = 0f) =
            cache.plan(2_600_000L, empty, NextEpisodeThresholdMode.PERCENTAGE, percent, minutes)
        val first = plan(firstNaN)
        assertTrue(first === plan(firstNaN))
        val second = plan(secondNaN)
        assertTrue(first !== second)
        assertFalse(second.shouldShowCard(2_600_000L))
        val zero = plan(99f, 0f)
        assertTrue(zero !== plan(99f, -0.0f))
    }

    @Test
    fun failedPreloadTimingCanBeRetriedWithoutDiscardingTheCardPlan() {
        var fail = false
        val raw = listOf(outro(2_400.0, 2_520.0))
        val intervals = object : AbstractList<SkipInterval>() {
            override val size = raw.size
            override fun get(index: Int): SkipInterval {
                if (fail) error("unavailable timeline")
                return raw[index]
            }
        }
        val cache = NextEpisodeTimingCache()
        val plan = cache.plan(2_600_000L, intervals, NextEpisodeThresholdMode.PERCENTAGE, 99f, 1f)
        fail = true
        assertTrue(runCatching { plan.postCreditsStartMs }.exceptionOrNull() is IllegalStateException)
        fail = false
        assertEquals(2_400_000L, plan.postCreditsStartMs)
        assertTrue(plan === cache.plan(2_600_000L, intervals, NextEpisodeThresholdMode.PERCENTAGE, 99f, 1f))
    }
}
