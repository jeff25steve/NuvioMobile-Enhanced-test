package com.nuvio.app.features.player

import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NextEpisodeReleaseRefreshTest {
    private val raw = "2026-07-16T01:00:00+02:00"
    private val deadline = requireNotNull(parseEpisodeReleaseEpochMs(raw))

    private fun episode(released: String? = raw, aired: Boolean = false) = NextEpisodeInfo(
        videoId = "episode-2",
        season = 1,
        episode = 2,
        title = "Episode two",
        thumbnail = null,
        overview = null,
        released = released,
        hasAired = aired,
        isWatched = false,
        unairedMessage = if (aired) null else "Unaired",
    )

    @Test
    fun publishesOnceAtExactBoundaryAndPreservesAllOtherFields() = runTest {
        val candidate = episode()
        var now = deadline - 1
        val waits = mutableListOf<Long>()
        val published = mutableListOf<NextEpisodeInfo>()
        refreshNextEpisodeAtRelease(candidate, { true }, { published += it }, { now }) {
            waits += it
            assertTrue(published.isEmpty())
            now += it
        }
        assertEquals(listOf(1L), waits)
        assertEquals(listOf(candidate.copy(hasAired = true, unairedMessage = null)), published)
    }

    @Test
    fun earlyWakeAfterClockRollbackWaitsOnlyForRemainingDeadline() = runTest {
        var now = deadline - 100
        val waits = mutableListOf<Long>()
        val published = mutableListOf<NextEpisodeInfo>()
        refreshNextEpisodeAtRelease(episode(), { true }, { published += it }, { now }) {
            waits += it
            assertTrue(published.isEmpty())
            now = if (waits.size == 1) deadline - 50 else deadline + 20
        }
        assertEquals(listOf(100L, 50L), waits)
        assertEquals(1, published.size)
        assertTrue(published.single().hasAired)
    }

    @Test
    fun alreadyAiredAndUnknownDoNotSleepOrPublish() = runTest {
        for (candidate in listOf(episode(aired = true), episode(released = null), episode(released = "TBA"))) {
            refreshNextEpisodeAtRelease(candidate, { true }, { error("Unexpected publication") }, { deadline }) {
                error("Unexpected sleep")
            }
        }
        val published = mutableListOf<NextEpisodeInfo>()
        refreshNextEpisodeAtRelease(episode(), { true }, { published += it }, { deadline }) {
            error("Already at boundary")
        }
        assertEquals(1, published.size)
        assertTrue(published.single().hasAired)
    }

    @Test
    fun cancelledOldSelectionCannotMutateReplacement() = runTest {
        val candidate = episode()
        val replacement = candidate.copy(videoId = "episode-3", episode = 3)
        var current = candidate
        val start = deadline - 100
        val worker = launch {
            refreshNextEpisodeAtRelease(
                candidate, { current === candidate }, { current = it },
                nowEpochMs = { start + testScheduler.currentTime },
            )
        }
        runCurrent()
        advanceTimeBy(99)
        current = replacement
        worker.cancel()
        advanceTimeBy(1)
        runCurrent()
        assertTrue(worker.isCancelled)
        assertSame(replacement, current)
    }

    @Test
    fun equalContentReplacementRetainsSelectionOwnership() = runTest {
        val candidate = episode()
        val published = mutableListOf<NextEpisodeInfo>()
        val ownerVideos = listOf("episode-1", "episode-2")
        var currentVideos = ownerVideos
        var now = deadline - 1
        refreshNextEpisodeAtRelease(
            candidate, { currentVideos == ownerVideos }, { published += it }, { now },
        ) {
            currentVideos = ownerVideos.toList()
            assertTrue(currentVideos !== ownerVideos)
            now += it
        }
        assertEquals(listOf(candidate.copy(hasAired = true, unairedMessage = null)), published)
    }

    @Test
    fun changedOwnerDuringSleepCannotPublishEvenIfCandidateHasNotBeenReplacedYet() = runTest {
        val candidate = episode()
        val published = mutableListOf<NextEpisodeInfo>()
        var ownerCurrent = true
        var now = deadline - 1
        refreshNextEpisodeAtRelease(candidate, { ownerCurrent }, { published += it }, { now }) {
            ownerCurrent = false
            now += it
        }
        assertTrue(published.isEmpty())
    }

    @Test
    fun replacementDuringSleepWithoutCancellationCannotBeOverwritten() = runTest {
        val candidate = episode()
        val replacement = candidate.copy(videoId = "episode-3", episode = 3)
        var current = candidate
        var now = deadline - 1
        refreshNextEpisodeAtRelease(candidate, { current === candidate }, { current = it }, { now }) {
            current = replacement
            now += it
        }
        assertSame(replacement, current)
    }
}
