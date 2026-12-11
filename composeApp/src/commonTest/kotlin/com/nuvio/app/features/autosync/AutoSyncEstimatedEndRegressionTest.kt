package com.nuvio.app.features.autosync

import com.nuvio.app.features.player.SubtitleSyncCue
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

class AutoSyncEstimatedEndRegressionTest {
    @Test
    fun retimeRecoversUnitScaleWhenDenseEstimatedEndSdhSaturatesActivity() {
        val random = Random(42)
        val reference = ArrayList<SubtitleSyncCue>(1_050)
        val target = ArrayList<SubtitleSyncCue>(900)
        var timeMs = 4_000L

        for (index in 0 until 1_020) {
            // Occasional scene pauses (~10% silence), while intra-scene gaps stay below 4s.
            val gapMs = if (index > 0 && index % 35 == 0) {
                6_500L + random.nextInt(4_500)
            } else {
                1_400L + random.nextInt(1_900)
            }
            val nextStartMs = timeMs + gapMs
            val realDurationMs = minOf(gapMs - 100L, 1_100L + random.nextInt(1_300))
            val estimatedEndMs = minOf(nextStartMs, timeMs + 4_000L).coerceAtLeast(timeMs + 100L)
            val isSdhOnly = index % 8 == 3

            reference += SubtitleSyncCue(
                startTimeMs = timeMs,
                endTimeMs = estimatedEndMs,
                text = if (isSdhOnly) "[music]" else "line $index",
            )
            if (!isSdhOnly) {
                target += SubtitleSyncCue(
                    startTimeMs = timeMs,
                    endTimeMs = timeMs + realDurationMs,
                    text = "translated $index",
                )
            }
            timeMs = nextStartMs
        }

        val estimatedStarts = reference.mapTo(hashSetOf()) { it.startTimeMs }
        val result = checkNotNull(
            AutoSyncTimelineRetimer.retime(
                reference = reference,
                target = target,
                coarseScale = 1.0,
                coarseInterceptMs = 0.0,
                discoverAlignment = true,
                allowAmbiguousDelayOnlyMargin = true,
                referenceEstimatedEndStartsMs = estimatedStarts,
            ),
        ) { "dense estimated-end SDH pair returned null" }

        assertTrue(
            result.confident,
            "expected confident lock, got rejectReason=${result.rejectReason} " +
                "scale=${result.alignmentScale} margin=${result.activityMargin}",
        )
        assertTrue(abs(result.alignmentScale - 1.0) < 1e-6, "expected scale 1.0, got ${result.alignmentScale}")
        val shiftMs = result.cues.first().startTimeMs - result.cues.first().originalStartTimeMs
        assertTrue(abs(shiftMs) <= 100L, "expected ~0ms shift, got $shiftMs")
    }

    @Test
    fun denseEstimatedEndSdhFallbackRejectsUnrelatedTiming() {
        val random = Random(99)
        val reference = ArrayList<SubtitleSyncCue>(1_050)
        val decoy = ArrayList<SubtitleSyncCue>(900)
        var referenceTimeMs = 4_000L
        var decoyTimeMs = 4_000L

        for (index in 0 until 1_020) {
            val referenceGapMs = if (index > 0 && index % 35 == 0) {
                7_000L + random.nextInt(4_000)
            } else {
                1_400L + random.nextInt(1_900)
            }
            val estimatedEndMs = minOf(referenceTimeMs + referenceGapMs, referenceTimeMs + 4_000L)
                .coerceAtLeast(referenceTimeMs + 100L)
            reference += SubtitleSyncCue(referenceTimeMs, estimatedEndMs, "reference $index")
            referenceTimeMs += referenceGapMs

            if (index < 880) {
                // Keep the decoy cadence materially outside the retimer's supported affine
                // scale range. Similar dense random walks can legitimately correlate even
                // when generated independently, so they are not a valid unrelated-track fixture.
                val decoyGapMs = 5_000L + random.nextInt(1_500)
                val durationMs = minOf(decoyGapMs - 100L, 1_100L + random.nextInt(1_400))
                decoy += SubtitleSyncCue(
                    startTimeMs = decoyTimeMs,
                    endTimeMs = decoyTimeMs + durationMs,
                    text = "decoy $index",
                )
                decoyTimeMs += decoyGapMs
            }
        }

        val estimatedStarts = reference.mapTo(hashSetOf()) { it.startTimeMs }
        val result = AutoSyncTimelineRetimer.retime(
            reference = reference,
            target = decoy,
            coarseScale = 1.0,
            coarseInterceptMs = 0.0,
            discoverAlignment = true,
            allowAmbiguousDelayOnlyMargin = true,
            referenceEstimatedEndStartsMs = estimatedStarts,
        )

        assertTrue(result == null || !result.confident, "unrelated decoy must not lock confidently")
    }
}
