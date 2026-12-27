package com.nuvio.app.features.autosync

import com.nuvio.app.features.player.SubtitleSyncCue
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertNull
import kotlin.test.assertNotNull

class AutoSyncNonstandardAffineTest {
    @Test
    fun nonstandardDriftWithUnmatchedIntroAndCredits() {
        val core = realisticMovieCues(400, startMs = 90_000L, seed = 1313)
        val reference = core + (0 until 20).map { index ->
            val start = core.last().endTimeMs + 5_000L + index * 2_800L
            SubtitleSyncCue(start, start + 1_500L, "Credit $index")
        }
        val target = (0 until 20).map { index ->
            SubtitleSyncCue(2_000L + index * 2_500L, 3_200L + index * 2_500L, "Intro $index")
        } + scaleAndShiftCues(core, 1.0038, 4_500.0)

        val result = checkNotNull(AutoSyncTimelineRetimer.retime(reference, target, 1.0, 0.0, discoverAlignment = true))
        assertTrue(result.confident, "scale=${result.alignmentScale} score=${result.activityScore} reason=${result.rejectReason}")
        assertTrue(abs(result.alignmentScale - 1.0038) <= 0.0006)
        assertTrue(abs(result.cues[20 + core.size / 2].startTimeMs - core[core.size / 2].startTimeMs) <= 150L)
    }

    @Test
    fun unrelatedUnevenCadencesDoNotLock() {
        val reference = realisticMovieCues(400, startMs = 90_000L, seed = 1313)
        val unrelated = realisticMovieCues(400, startMs = 85_000L, seed = 7766)
        val result = AutoSyncTimelineRetimer.retime(reference, unrelated, 1.0, 0.0, discoverAlignment = true)
        assertTrue(result == null || !result.confident)
    }

    @Test
    fun usualFpsRatioRemainsAccurate() {
        val reference = realisticMovieCues(300, startMs = 80_000L, seed = 1414)
        val scale = 25.0 / 23.976
        val target = scaleAndShiftCues(reference, scale, 4_100.0)
        val result = checkNotNull(AutoSyncTimelineRetimer.retime(reference, target, 1.0, 0.0, discoverAlignment = true))
        assertTrue(result.confident, "reason=${result.rejectReason}")
        assertTrue(abs(result.alignmentScale - scale) <= 0.0006)
        assertTrue(abs(result.cues.last().startTimeMs - reference.last().startTimeMs) <= 150L)
    }

    @Test
    fun affineEvidenceRejectsRepeatingAndUnrelatedLocalPatterns() {
        val periodic = LongArray(120) { 20_000L + it * 2_500L }
        assertNull(inferAffineScaleFromCueStarts(periodic, periodic.copyOf(), 0.94, 1.06))
        val ref = realisticMovieCues(400, 90_000L, 1313).map { it.startTimeMs }.toLongArray()
        val unrelated = realisticMovieCues(400, 85_000L, 7766).map { it.startTimeMs }.toLongArray()
        assertNull(inferAffineScaleFromCueStarts(ref, unrelated, 0.94, 1.06))
    }

    @Test
    fun affineEvidenceRecoversBothSignsOfNonstandardDrift() {
        val reference = realisticMovieCues(400, 90_000L, 1313)
        val starts = reference.map { it.startTimeMs }.toLongArray()
        for (scale in listOf(1.0038, 0.9962)) {
            val target = scaleAndShiftCues(reference, scale, 4_500.0).map { it.startTimeMs }.toLongArray()
            val inferred = assertNotNull(inferAffineScaleFromCueStarts(starts, target, 0.94, 1.06))
            assertTrue(abs(inferred - scale) <= 0.00001)
        }
    }

    private fun scaleAndShiftCues(cues: List<SubtitleSyncCue>, scale: Double, interceptMs: Double): List<SubtitleSyncCue> =
        cues.mapNotNull { cue ->
            val s = ((cue.startTimeMs - interceptMs) / scale).roundToLong()
            val e = ((cue.endTimeMs - interceptMs) / scale).roundToLong()
            if (s >= 0L) SubtitleSyncCue(s, e.coerceAtLeast(s + 100L), cue.text) else null
        }

    private fun realisticMovieCues(count: Int, startMs: Long, seed: Int): List<SubtitleSyncCue> {
        val rng = Random(seed)
        var timeMs = startMs
        return List(count) { index ->
            val duration = 900L + rng.nextLong(2_600L)
            val cue = SubtitleSyncCue(timeMs, timeMs + duration, "Dialogue line $index")
            timeMs += duration + 1_800L + rng.nextLong(4_400L) + if (index % 17 == 0) 6_000L else 0L
            cue
        }
    }
}
