package com.nuvio.app.features.autosync

import com.nuvio.app.features.player.SubtitleSyncCue
import kotlin.random.Random
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AutoSyncActivityRejectionTest {
    @Test
    fun unrelatedPartialTimelineDoesNotClaimFullActivityRejection() {
        val reference = realisticMovieCues(250, seed = 1)
        val partial = realisticMovieCues(80, startMs = 30_000L, seed = 999)
        var path: String? = null
        AutoSyncTimelineRetimer.retime(
            reference, partial, 1.0, 0.0, discoverAlignment = true,
            timingObserver = { path = it.path },
        )
        assertNotEquals("activity-rejected", path)
    }

    @Test
    fun estimatedReferenceEndsDoNotProveActivityRejection() {
        val reference = realisticMovieCues(250, seed = 1)
        val unrelated = realisticMovieCues(240, seed = 999)
        var path: String? = null
        AutoSyncTimelineRetimer.retime(
            reference, unrelated, 1.0, 0.0, discoverAlignment = true,
            referenceEstimatedEndStartsMs = reference.mapTo(hashSetOf()) { it.startTimeMs },
            timingObserver = { path = it.path },
        )
        assertNotEquals("activity-rejected", path)
    }

    @Test
    fun shortTimelineDoesNotClaimFullActivityRejection() {
        val reference = realisticMovieCues(18, seed = 1)
        val unrelated = realisticMovieCues(18, seed = 999)
        var path: String? = null
        AutoSyncTimelineRetimer.retime(
            reference, unrelated, 1.0, 0.0, discoverAlignment = true,
            timingObserver = { path = it.path },
        )
        assertNotEquals("activity-rejected", path)
    }

    private fun realisticMovieCues(
        count: Int,
        startMs: Long = 15_000L,
        stepMinMs: Long = 1_800L,
        stepSpreadMs: Long = 4_400L,
        seed: Int = 42,
    ): List<SubtitleSyncCue> {
        val rng = Random(seed)
        var t = startMs
        return List(count) { i ->
            val dur = 900L + rng.nextLong(2_600L)
            val cue = SubtitleSyncCue(t, t + dur, "Dialogue line $i")
            t += dur + stepMinMs + rng.nextLong(stepSpreadMs) + if (i % 17 == 0) 6_000L else 0L
            cue
        }
    }
}
