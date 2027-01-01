package com.nuvio.app.features.autosync

import com.nuvio.app.features.player.SubtitleSyncCue
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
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

    @Test
    fun partialTimelineCoarseEvidenceMatchesUnpackedOracleAtEveryOffset() {
        val reference = realisticMovieCues(120, startMs = 7_000L, seed = 1414)
        val refPrepared = assertNotNull(AutoSyncTimelineRetimer.prepareUnitActivity(reference))
        val ref = refPrepared.coarse
        for (targetEnd in listOf(48, 80)) {
            val short = targetEnd == 48
            for (shift in listOf(-32_000L, -31_500L, 31_500L, 32_000L)) {
                val partial = reference.subList(30, targetEnd).map { cue ->
                    cue.copy(
                        startTimeMs = cue.startTimeMs - shift,
                        endTimeMs = cue.endTimeMs - shift,
                    )
                }
                val targetPrepared = assertNotNull(AutoSyncTimelineRetimer.prepareUnitActivity(partial))
                val target = targetPrepared.coarse
                val targetSpan = target.lastActive - target.firstActive
                if (short) {
                    // Both sweep margins extend beyond this short active span.
                    assertTrue(targetSpan in 64 until 360)
                } else {
                    // The longer partial fixture independently covers more interior words.
                    assertTrue(targetSpan >= 360)
                }
                val evidence = assertNotNull(
                    AutoSyncTimelineRetimer.prepareDelayOnlySearchEvidence(refPrepared, targetPrepared),
                )

                // Partial-span search is contiguous, including both clipped edges. Check
                // all offsets, not just the winning candidate or selected word boundaries.
                val expectedFirst = minOf(-360, ref.firstActive - target.firstActive - 360)
                val expectedLast = maxOf(360, ref.lastActive - target.lastActive + 360)
                assertEquals(expectedFirst, evidence.firstOffsetBins)
                assertEquals(expectedLast - expectedFirst + 1, evidence.coarseScores.size)
                val totalTarget = target.bins.count { it }
                var leftClipped = false
                var rightClipped = false
                var unscorable = false
                for (offset in expectedFirst..expectedLast) {
                    val start = maxOf(0, -offset)
                    val end = minOf(target.bins.lastIndex, ref.bins.lastIndex - offset)
                    var visible = 0
                    var intersection = 0
                    for (i in start..end) {
                        if (target.bins[i]) {
                            visible++
                            if (ref.bins[i + offset]) intersection++
                        }
                    }
                    val windowStart = maxOf(0, target.firstActive + offset)
                    val windowEnd = minOf(ref.bins.lastIndex, target.lastActive + offset)
                    var referenceInWindow = 0
                    for (i in windowStart..windowEnd) {
                        if (ref.bins[i]) referenceInWindow++
                    }
                    val actual = evidence.coarseScores[offset - expectedFirst]
                    if (visible == 0 || referenceInWindow == 0) {
                        assertTrue(actual.isNaN(), "shift=$shift offset=$offset")
                        unscorable = true
                    } else {
                        val precision = intersection.toDouble() / visible.toDouble()
                        val recall = intersection.toDouble() / referenceInWindow.toDouble()
                        val visibility = visible.toDouble() / totalTarget.toDouble()
                        val expected = (precision * 0.72 + recall * 0.28) *
                            (0.85 + 0.15 * visibility.coerceIn(0.0, 1.0))
                        assertEquals(expected.toRawBits(), actual.toRawBits(), "shift=$shift offset=$offset")
                        if (start > 0) leftClipped = true
                        if (end < target.bins.lastIndex) rightClipped = true
                    }
                }
                assertTrue(
                    leftClipped && rightClipped,
                    "targetEnd=$targetEnd shift=$shift left=$leftClipped right=$rightClipped",
                )
                if (short) {
                    assertTrue(unscorable, "shift=$shift")
                    assertTrue(evidence.coarseScores.first().isNaN())
                    assertTrue(evidence.coarseScores.last().isNaN())
                    val firstOverlap = ref.firstActive - target.lastActive
                    val lastOverlap = ref.lastActive - target.firstActive
                    assertTrue(evidence.coarseScores[firstOverlap - expectedFirst].isFinite())
                    assertTrue(evidence.coarseScores[lastOverlap - expectedFirst].isFinite())
                }
            }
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
