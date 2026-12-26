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
}
