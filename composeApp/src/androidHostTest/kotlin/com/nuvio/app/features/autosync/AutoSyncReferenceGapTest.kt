package com.nuvio.app.features.autosync

import com.nuvio.app.features.player.SubtitleSyncCue
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.random.Random
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoSyncReferenceGapTest {
    @Test
    fun delayAlignmentBridgesLongMissingReferenceRun() {
        val full = realisticMovieCues(400, startMs = 20_000L, seed = 1010)
        val kept = full.take(130) + full.drop(270)
        val result = AutoSyncTimelineRetimer.retime(full, shiftCues(kept, -5_430L), 1.0, 0.0, discoverAlignment = true)
        assertNotNull("A reference gap must not disconnect the DP corridor", result)
        assertTrue(result!!.rejectReason, result.confident)
        assertTrue(abs(result.alignmentInterceptMs - 5_430.0) <= 30.0)
    }

    @Test
    fun fpsAlignmentBridgesLongMissingReferenceRun() {
        val full = realisticMovieCues(400, startMs = 20_000L, seed = 1010)
        val kept = full.take(130) + full.drop(270)
        val scale = 25.0 / 23.976
        val result = AutoSyncTimelineRetimer.retime(full, scaleAndShiftCues(kept, scale, 2_000.0), 1.0, 0.0, discoverAlignment = true)
        assertNotNull("A reference gap must not disconnect the DP corridor", result)
        assertTrue(result!!.rejectReason, result.confident)
        assertTrue(abs(result.alignmentScale - scale) <= 0.001)
        assertTrue(abs(result.cues[135].startTimeMs - kept[135].startTimeMs) <= 100L)
    }

    @Test
    fun unrelatedSparseTargetIsNotAccepted() {
        val full = realisticMovieCues(400, startMs = 20_000L, seed = 1010)
        val unrelated = realisticMovieCues(260, startMs = 20_000L, seed = 2121, stepSpreadMs = 6500L)
        val result = AutoSyncTimelineRetimer.retime(full, unrelated, 1.0, 0.0, discoverAlignment = true)
        assertTrue(result == null || !result.confident)
    }

    @Test
    fun ordinaryDelayStillLocks() {
        val full = realisticMovieCues(260, startMs = 20_000L, seed = 1010)
        val result = AutoSyncTimelineRetimer.retime(full, shiftCues(full, -5_400L), 1.0, 0.0, discoverAlignment = true)
        assertNotNull(result)
        assertTrue(result!!.rejectReason, result.confident)
        assertTrue(abs(result.alignmentInterceptMs - 5_400.0) <= 30.0)
    }

    private fun shiftCues(cues: List<SubtitleSyncCue>, deltaMs: Long): List<SubtitleSyncCue> =
        cues.map { SubtitleSyncCue(it.startTimeMs + deltaMs, it.endTimeMs + deltaMs, it.text) }

    private fun scaleAndShiftCues(cues: List<SubtitleSyncCue>, scale: Double, interceptMs: Double): List<SubtitleSyncCue> =
        cues.mapNotNull { cue ->
            val s = ((cue.startTimeMs - interceptMs) / scale).roundToLong()
            val e = ((cue.endTimeMs - interceptMs) / scale).roundToLong()
            if (s >= 0L) SubtitleSyncCue(s, e.coerceAtLeast(s + 100L), cue.text) else null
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
