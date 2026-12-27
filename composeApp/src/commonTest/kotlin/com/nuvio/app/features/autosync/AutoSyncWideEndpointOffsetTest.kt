package com.nuvio.app.features.autosync

import com.nuvio.app.features.player.SubtitleSyncCue
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AutoSyncWideEndpointOffsetTest {
    @Test
    fun fullLengthIdenticalCueTimelinesDiscoverWideDelayInEitherDirection() {
        val reference = realisticMovieCues(600, startMs = 450_000L, seed = 1414)
        for (offset in listOf(360_000L, -420_000L)) {
            val shifted = reference.map { cue ->
                cue.copy(startTimeMs = cue.startTimeMs - offset, endTimeMs = cue.endTimeMs - offset)
            }
            val result = assertNotNull(AutoSyncTimelineRetimer.retime(reference, shifted, 1.0, 0.0, discoverAlignment = true))
            assertTrue(result.confident, "offset=$offset reject=${result.rejectReason}")
            assertTrue(abs(result.alignmentInterceptMs - offset) <= 40.0, "offset=$offset found=${result.alignmentInterceptMs}")
        }
    }

    @Test
    fun fullLengthFpsDriftAndWideOffsetRetainAffineAccuracy() {
        val reference = realisticMovieCues(500, startMs = 420_000L, seed = 1818)
        val scale = 25.0 / 23.976
        val shift = 360_000.0
        val target = reference.map { cue ->
            cue.copy(
                startTimeMs = ((cue.startTimeMs - shift) / scale).roundToLong(),
                endTimeMs = ((cue.endTimeMs - shift) / scale).roundToLong(),
            )
        }
        val result = assertNotNull(AutoSyncTimelineRetimer.retime(reference, target, 1.0, 0.0, discoverAlignment = true))
        assertTrue(result.confident, result.rejectReason)
        assertTrue(abs(result.alignmentScale - scale) <= 0.001)
        assertTrue(abs(result.alignmentInterceptMs - shift) <= 400.0)
    }

    @Test
    fun wideEndpointSearchEvidenceRemainsSparseAndReusable() {
        val reference = realisticMovieCues(250, startMs = 450_000L, seed = 7)
        val target = reference.map { cue ->
            cue.copy(startTimeMs = cue.startTimeMs - 360_000L, endTimeMs = cue.endTimeMs - 360_000L)
        }
        val refActivity = assertNotNull(AutoSyncTimelineRetimer.prepareUnitActivity(reference))
        val targetActivity = assertNotNull(AutoSyncTimelineRetimer.prepareUnitActivity(target))
        val evidence = assertNotNull(AutoSyncTimelineRetimer.prepareDelayOnlySearchEvidence(refActivity, targetActivity))
        // 240s, between the ordinary ±180s sweep and the endpoint window starting at 300s.
        assertTrue(evidence.coarseScores[480 - evidence.firstOffsetBins].isNaN())
        assertTrue(evidence.coarseScores.count { !it.isNaN() } <= 962)
        val direct = assertNotNull(AutoSyncTimelineRetimer.retime(reference, target, 1.0, 0.0, discoverAlignment = true))
        val reused = assertNotNull(AutoSyncTimelineRetimer.retime(
            reference, target, 1.0, 0.0, discoverAlignment = true,
            preparedReferenceActivity = refActivity,
            preparedTargetActivity = targetActivity,
            precomputedDelayOnlyEvidence = evidence,
        ))
        assertTrue(direct.confident && reused.confident)
        assertTrue(abs(direct.alignmentInterceptMs - reused.alignmentInterceptMs) <= 1.0)
    }

    @Test
    fun wideNegativeOffsetWithUnmatchedRecapPrefix() {
        val reference = realisticMovieCues(600, startMs = 15_000L, seed = 1415)
        val target = (0 until 45).map { i ->
            SubtitleSyncCue(5_000L + i * 8_500L, 7_200L + i * 8_500L, "Recap $i")
        } + reference.map { cue ->
            cue.copy(startTimeMs = cue.startTimeMs + 420_000L, endTimeMs = cue.endTimeMs + 420_000L)
        }
        val result = assertNotNull(AutoSyncTimelineRetimer.retime(reference, target, 1.0, 0.0, discoverAlignment = true))
        assertTrue(result.confident, result.rejectReason)
        assertTrue(abs(result.alignmentInterceptMs + 420_000.0) <= 40.0)
    }

    @Test
    fun unrelatedWideTimelinesStillFailConfidenceGates() {
        val reference = realisticMovieCues(500, startMs = 450_000L, seed = 1414)
        for (seed in listOf(333, 999)) {
            val unrelated = realisticMovieCues(480, startMs = 90_000L, seed = seed)
            assertFalse(AutoSyncTimelineRetimer.retime(reference, unrelated, 1.0, 0.0, discoverAlignment = true)?.confident == true)
        }
    }

    private fun realisticMovieCues(
        count: Int,
        startMs: Long,
        seed: Int,
    ): List<SubtitleSyncCue> {
        val rng = Random(seed)
        var t = startMs
        return List(count) { i ->
            val dur = 900L + rng.nextLong(2_600L)
            val cue = SubtitleSyncCue(t, t + dur, "Dialogue line $i")
            t += dur + 2_000L + rng.nextLong(3_500L) + if (i % 17 == 0) 6_000L else 0L
            cue
        }
    }
}
