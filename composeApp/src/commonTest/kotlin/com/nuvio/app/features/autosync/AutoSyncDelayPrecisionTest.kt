package com.nuvio.app.features.autosync

import com.nuvio.app.features.player.SubtitleSyncCue
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AutoSyncDelayPrecisionTest {
    @Test
    fun estimatedDurationsPreserveMillisecondCueStartPrecision() {
        val base = realisticMovieCues()
        val estimated = base.mapIndexed { index, cue ->
            val next = base.getOrNull(index + 1)?.startTimeMs ?: (cue.startTimeMs + 4_000L)
            SubtitleSyncCue(cue.startTimeMs, minOf(next, cue.startTimeMs + 4_000L).coerceAtLeast(cue.startTimeMs + 100L), "")
        }
        val estimatedStarts = estimated.mapTo(hashSetOf()) { it.startTimeMs }
        for (shift in listOf(47L, 1_247L, -3_863L)) {
            val target = shiftCues(base, -shift)
            val result = checkNotNull(AutoSyncTimelineRetimer.retime(
                estimated, target, 1.0, 0.0, discoverAlignment = true,
                referenceEstimatedEndStartsMs = estimatedStarts,
            ))
            assertTrue(result.confident, "shift=$shift reason=${result.rejectReason}")
            assertEquals("delay-only-validated", result.alignmentSource)
            assertTrue(abs(result.alignmentInterceptMs - shift) <= 15.0, "shift=$shift actual=${result.alignmentInterceptMs}")
            assertTrue(abs(result.cues.first().startTimeMs - base.first().startTimeMs) <= 15L)
        }
    }

    @Test
    fun cleanDelayRetainsPreciseOffsetAndDuration() {
        val reference = realisticMovieCues()
        val target = shiftCues(reference, -1_247L)
        val alignment = checkNotNull(AutoSyncTimelineRetimer.findDelayOnlyAlignment(reference, target))
        assertTrue(abs(alignment.offsetMs - 1_247.0) <= 15.0, "actual=${alignment.offsetMs}")
        val result = AutoSyncTimelineRetimer.buildDelayOnlyTimeline(target, alignment)
        assertEquals(reference.map { it.endTimeMs - it.startTimeMs }, result.cues.map { it.endTimeMs - it.startTimeMs })
    }

    @Test
    fun refinementRejectsInconsistentAndReusedCueStarts() {
        val targetStarts = LongArray(30) { it * 2_000L + 10_000L }
        val seed = 1_000L
        val drifting = LongArray(targetStarts.size) { index ->
            targetStarts[index] + seed + if (index < 20) 47L else -47L
        }
        assertEquals(seed, refineValidatedDelayOffset(drifting, targetStarts, seed))

        val duplicatedTargets = LongArray(30) { 10_000L }
        assertEquals(seed, refineValidatedDelayOffset(longArrayOf(11_047L), duplicatedTargets, seed))
    }

    @Test
    fun refinementToleratesAnOutlierButStaysInsideValidatedBin() {
        val targetStarts = LongArray(90) { it * 2_000L + 10_000L }
        val reference = LongArray(targetStarts.size) { index ->
            targetStarts[index] + 1_047L + if (index == 12) 36L else 0L
        }
        assertEquals(1_047L, refineValidatedDelayOffset(reference, targetStarts, 1_000L))
        assertEquals(1_200L, refineValidatedDelayOffset(reference, targetStarts, 1_200L))
    }

    private fun shiftCues(cues: List<SubtitleSyncCue>, deltaMs: Long): List<SubtitleSyncCue> =
        cues.map { SubtitleSyncCue(it.startTimeMs + deltaMs, it.endTimeMs + deltaMs, it.text) }

    private fun realisticMovieCues(): List<SubtitleSyncCue> {
        val rng = Random(1111)
        var timeMs = 20_000L
        return List(300) { index ->
            val duration = 900L + rng.nextLong(2_600L)
            val cue = SubtitleSyncCue(timeMs, timeMs + duration, "Dialogue line $index")
            timeMs += duration + 1_800L + rng.nextLong(4_400L) + if (index % 17 == 0) 6_000L else 0L
            cue
        }
    }
}
