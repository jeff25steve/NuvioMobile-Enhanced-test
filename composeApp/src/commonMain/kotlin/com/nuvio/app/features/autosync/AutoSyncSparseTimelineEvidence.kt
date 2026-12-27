package com.nuvio.app.features.autosync

import com.nuvio.app.features.player.SubtitleSyncCue
import kotlin.math.abs

/**
 * Exact-boundary proof for a sparse, full-length forced subtitle against dense dialogue.
 * The ordinary activity score penalizes the many intentionally absent reference cues.
 * Only accept a single global transform with unique, ordered matches for EVERY target
 * cue, including its end time. This is deliberately not a relaxed activity/DP threshold.
 */
internal object AutoSyncSparseTimelineEvidence {
    private const val MIN_TARGET_CUES = 12
    private const val MAX_TARGET_CUES = 100
    private const val MIN_REFERENCE_RATIO = 10
    private const val MAX_REFERENCE_CUES = 20_000
    private const val MAX_TIMELINE_MS = 8L * 60L * 60L * 1_000L
    private const val MAX_OFFSET_MS = 180_000.0
    private const val TOLERANCE_MS = 25.0
    private const val MIN_REFERENCE_SPAN_FRACTION = 0.75
    private const val MAX_CANDIDATES = 256

    internal data class Match(
        val scale: Double,
        val offsetMs: Double,
        val referenceIndices: IntArray,
    )

    fun find(
        reference: List<SubtitleSyncCue>,
        target: List<SubtitleSyncCue>,
        scales: () -> List<Double>,
        cancellationCheck: (() -> Unit)?,
    ): Match? {
        if (target.size !in MIN_TARGET_CUES..MAX_TARGET_CUES ||
            reference.size !in (target.size * MIN_REFERENCE_RATIO)..MAX_REFERENCE_CUES
        ) return null
        if (!validOrderedTimeline(reference, cancellationCheck) ||
            !validOrderedTimeline(target, cancellationCheck)
        ) return null

        val referenceSpan = reference.last().startTimeMs - reference.first().startTimeMs
        val targetSpan = target.last().startTimeMs - target.first().startTimeMs
        var proven: Match? = null
        var candidates = 0
        for (scale in scales()) {
            cancellationCheck?.invoke()
            if (targetSpan * scale < referenceSpan * MIN_REFERENCE_SPAN_FRACTION) continue

            val transformedFirst = target.first().startTimeMs * scale
            var anchor = lowerBound(reference, transformedFirst - MAX_OFFSET_MS, 0)
            while (anchor < reference.size && reference[anchor].startTimeMs <= transformedFirst + MAX_OFFSET_MS) {
                if (anchor % 64 == 0) cancellationCheck?.invoke()
                val offset = reference[anchor].startTimeMs - transformedFirst
                // The first cue determines a candidate; its independently measured end
                // rejects most anchors before any whole-timeline verification.
                if (abs(reference[anchor].endTimeMs - (target.first().endTimeMs * scale + offset)) <= TOLERANCE_MS) {
                    if (++candidates > MAX_CANDIDATES) return null
                    val indices = verify(reference, target, scale, offset, referenceSpan, cancellationCheck)
                    if (indices != null) {
                        // Do not guess between two complete timing explanations.
                        if (proven != null) return null
                        proven = Match(scale, offset, indices)
                    }
                }
                anchor++
            }
        }
        return proven
    }

    private fun verify(
        reference: List<SubtitleSyncCue>,
        target: List<SubtitleSyncCue>,
        scale: Double,
        offset: Double,
        referenceSpan: Long,
        cancellationCheck: (() -> Unit)?,
    ): IntArray? {
        val indices = IntArray(target.size)
        val thirds = IntArray(3)
        var minimum = 0
        for (i in target.indices) {
            if (i % 16 == 0) cancellationCheck?.invoke()
            val expectedStart = target[i].startTimeMs * scale + offset
            val expectedEnd = target[i].endTimeMs * scale + offset
            var j = lowerBound(reference, expectedStart - TOLERANCE_MS, minimum)
            var found = -1
            while (j < reference.size && reference[j].startTimeMs <= expectedStart + TOLERANCE_MS) {
                if (abs(reference[j].endTimeMs - expectedEnd) <= TOLERANCE_MS) {
                    if (found != -1) return null
                    found = j
                }
                j++
            }
            if (found == -1) return null
            indices[i] = found
            minimum = found + 1
            val third = (((reference[found].startTimeMs - reference.first().startTimeMs) * 3L) /
                (referenceSpan + 1L)).toInt().coerceIn(0, 2)
            thirds[third]++
        }
        if (thirds.any { it < 2 }) return null
        if (reference[indices.last()].startTimeMs - reference[indices.first()].startTimeMs <
            referenceSpan * MIN_REFERENCE_SPAN_FRACTION
        ) return null
        return indices
    }

    private fun validOrderedTimeline(cues: List<SubtitleSyncCue>, cancellationCheck: (() -> Unit)?): Boolean {
        var previous = -1L
        for ((i, cue) in cues.withIndex()) {
            if (i % 128 == 0) cancellationCheck?.invoke()
            if (cue.startTimeMs <= previous || cue.endTimeMs <= cue.startTimeMs ||
                cue.endTimeMs > MAX_TIMELINE_MS
            ) return false
            previous = cue.startTimeMs
        }
        return true
    }

    private fun lowerBound(reference: List<SubtitleSyncCue>, start: Double, minimum: Int): Int {
        var low = minimum
        var high = reference.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (reference[middle].startTimeMs < start) low = middle + 1 else high = middle
        }
        return low
    }
}
