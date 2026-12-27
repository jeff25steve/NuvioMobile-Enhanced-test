package com.nuvio.app.features.autosync

import com.nuvio.app.features.player.SubtitleSyncCue
import java.util.concurrent.CancellationException
import kotlin.random.Random
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class AutoSyncSparseExactTimelineTest {
    @Test
    fun rejectsSparseTimelineWithWrongDurations() {
        val full = realisticMovieCues(1_500, startMs = 25_000L, seed = 505)
        val sparse = (0 until 18).map { full[it * 80 + 20] }.map {
            it.copy(startTimeMs = it.startTimeMs - 19_640L, endTimeMs = it.endTimeMs - 19_140L)
        }
        val result = AutoSyncTimelineRetimer.retime(full, sparse, 1.0, 0.0, discoverAlignment = true)
        assertFalse(result?.alignmentSource?.startsWith("sparse-target-") == true)
    }

    @Test
    fun estimatedReferenceEndsDoNotProveExactBoundaryMatch() {
        val full = realisticMovieCues(1_500, startMs = 25_000L, seed = 505)
        val sparse = (0 until 18).map { full[it * 80 + 20] }
        val result = AutoSyncTimelineRetimer.retime(
            full, shiftCues(sparse, -19_640L), 1.0, 0.0, discoverAlignment = true,
            referenceEstimatedEndStartsMs = full.mapTo(hashSetOf()) { it.startTimeMs },
        )
        assertFalse(result?.alignmentSource?.startsWith("sparse-target-") == true)
    }

    @Test
    fun rejectsAmbiguousRepeatedSparseTiming() {
        val full = List(1_500) { index ->
            val start = 25_000L + index * 6_000L
            SubtitleSyncCue(start, start + 2_000L, "Reference $index")
        }
        val sparse = (0 until 18).map { full[it * 80 + 20] }
        val result = AutoSyncTimelineRetimer.retime(full, shiftCues(sparse, -19_640L), 1.0, 0.0, discoverAlignment = true)
        assertFalse(result?.alignmentSource?.startsWith("sparse-target-") == true)
    }

    @Test
    fun propagatesCancellationDuringSparseProof() {
        val full = realisticMovieCues(1_500, startMs = 25_000L, seed = 505)
        val sparse = (0 until 18).map { full[it * 80 + 20] }
        var checks = 0
        assertThrows(CancellationException::class.java) {
            AutoSyncTimelineRetimer.retime(
                full, shiftCues(sparse, -19_640L), 1.0, 0.0, discoverAlignment = true,
                cancellationCheck = {
                    if (++checks == 4) throw CancellationException("cancelled")
                },
            )
        }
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
