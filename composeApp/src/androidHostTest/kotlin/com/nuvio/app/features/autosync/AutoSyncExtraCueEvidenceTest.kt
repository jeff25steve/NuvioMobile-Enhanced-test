package com.nuvio.app.features.autosync

import com.nuvio.app.features.player.SubtitleSyncCue
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class AutoSyncExtraCueEvidenceTest {
    @Test
    fun exactReferenceCoverageRecoversExtraTargetCues() {
        // 1. Symmetric high-reference-coverage gate with 40 recap + unbracketed sign cues
        val ref = realisticMovieCues(230, startMs = 45_000L, seed = 909)
        val shiftMs = 1_750L
        val targetWithExtras = buildList {
            for (i in 0 until 40) add(SubtitleSyncCue(2_000L + i * 950L, 2_700L + i * 950L, "Previously line $i"))
            for (i in ref.indices) {
                val cue = ref[i]
                add(SubtitleSyncCue(cue.startTimeMs - shiftMs, cue.endTimeMs - shiftMs, cue.text))
                if (i % 9 == 4 && i + 1 < ref.size && ref[i + 1].startTimeMs - (cue.endTimeMs + 250L) >= 900L) {
                    add(SubtitleSyncCue(cue.endTimeMs + 250L - shiftMs, cue.endTimeMs + 900L - shiftMs, "Unbracketed sign"))
                }
            }
        }
        val resExtra = AutoSyncTimelineRetimer.retime(ref, AutoSyncTimelineRetimer.normalizeExternalTimeline(targetWithExtras), 1.0, 0.0, discoverAlignment = true)!!
        assertTrue(resExtra.rejectReason, resExtra.confident)
        assertTrue(resExtra.targetCoverage < 0.90 && resExtra.referenceCoverage >= 0.90)
        assertTrue(abs(resExtra.alignmentInterceptMs - shiftMs) <= 15.0)
        // The extra lines must keep their original relative timing instead of snapping.
        assertEquals(targetWithExtras.first().startTimeMs + shiftMs, resExtra.cues.first().startTimeMs)
        assertEquals(targetWithExtras.first().endTimeMs + shiftMs, resExtra.cues.first().endTimeMs)
    }

    @Test
    fun unrelatedReferenceDoesNotLock() {
        val reference = realisticMovieCues(230, startMs = 45_000L, seed = 909)
        val unrelated = realisticMovieCues(270, startMs = 2_000L, seed = 222)
        val result = AutoSyncTimelineRetimer.retime(reference, unrelated, 1.0, 0.0, discoverAlignment = true)
        assertTrue(result == null || !result.confident)
    }

    @Test
    fun spliceWithDifferentOffsetsCannotUseReferenceDelayEvidence() {
        val reference = realisticMovieCues(230, startMs = 45_000L, seed = 909)
        val intro = List(40) { i -> SubtitleSyncCue(2_000L + i * 950L, 2_700L + i * 950L, "Recap $i") }
        val target = intro + reference.mapIndexed { index, cue ->
            val shift = if (index >= 154) 2_750L else 1_750L
            cue.copy(startTimeMs = cue.startTimeMs - shift, endTimeMs = cue.endTimeMs - shift)
        }
        val result = AutoSyncTimelineRetimer.retime(reference, target, 1.0, 0.0, discoverAlignment = true)
        assertTrue(result == null || result.alignmentSource != "reference-delay-validated")
    }

    @Test
    fun referenceProofRejectsMissingTemporalThirdAndWrongEnds() {
        val reference = realisticMovieCues(230, startMs = 45_000L, seed = 909)
        val target = shiftCues(reference, -1_750L)
        val missingThird = target.take(154) + target.drop(154).map { cue ->
            cue.copy(startTimeMs = cue.startTimeMs - 1_000L, endTimeMs = cue.endTimeMs - 1_000L)
        }
        assertNull(proveReferenceDelayForExtraCues(reference, missingThird, 1_800.0))
        val wrongEnds = target.mapIndexed { index, cue ->
            if (index >= 154) cue.copy(endTimeMs = cue.endTimeMs + 150L) else cue
        }
        assertNull(proveReferenceDelayForExtraCues(reference, wrongEnds, 1_800.0))
    }

    @Test
    fun referenceProofRejectsAmbiguousNeighbors() {
        val reference = realisticMovieCues(230, startMs = 45_000L, seed = 909)
        val target = shiftCues(reference, -1_750L).flatMap { cue ->
            listOf(cue.copy(startTimeMs = cue.startTimeMs - 10L), cue)
        }
        assertNull(proveReferenceDelayForExtraCues(reference, target, 1_800.0))
    }

    @Test
    fun ordinaryExactDelayRemainsConfident() {
        val reference = realisticMovieCues(230, startMs = 45_000L, seed = 909)
        val result = AutoSyncTimelineRetimer.retime(reference, shiftCues(reference, -1_800L), 1.0, 0.0, discoverAlignment = true)!!
        assertTrue(result.rejectReason, result.confident)
        assertTrue(abs(result.alignmentInterceptMs - 1_800.0) <= 30.0)
    }

    private fun shiftCues(cues: List<SubtitleSyncCue>, deltaMs: Long): List<SubtitleSyncCue> =
        cues.map { SubtitleSyncCue(it.startTimeMs + deltaMs, it.endTimeMs + deltaMs, it.text) }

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
