package com.nuvio.app.features.autosync

import kotlin.math.abs

private const val REFINEMENT_RADIUS_MS = 100
private const val REFINEMENT_CONSENSUS_MS = 15
private const val REFINEMENT_MIN_CUES = 12

/**
 * Refine an already validated constant-delay bin using distinct, ordered cue starts.
 * Require tight agreement in every third of the subtitle; otherwise retain the validated bin.
 * The search never leaves one fine bin, so it cannot discover or authorize a different alignment.
 */
internal fun refineValidatedDelayOffset(
    referenceStarts: LongArray,
    targetStarts: LongArray,
    validatedOffsetMs: Long,
    cancellationCheck: (() -> Unit)? = null,
): Long {
    if (targetStarts.size < REFINEMENT_MIN_CUES || referenceStarts.isEmpty()) return validatedOffsetMs

    val buckets = IntArray(REFINEMENT_RADIUS_MS * 2 + 1)
    val segmentBuckets = Array(3) { IntArray(buckets.size) }
    val segmentSizes = IntArray(3)
    var referenceCursor = 0
    var matches = 0
    for (index in targetStarts.indices) {
        if ((index and 0xFF) == 0) cancellationCheck?.invoke()
        val segment = (index.toLong() * 3 / targetStarts.size).toInt()
        segmentSizes[segment]++
        val predicted = targetStarts[index] + validatedOffsetMs
        while (referenceCursor < referenceStarts.size &&
            referenceStarts[referenceCursor] < predicted - REFINEMENT_RADIUS_MS
        ) {
            referenceCursor++
        }
        if (referenceCursor == referenceStarts.size) continue

        var nearest = referenceCursor
        // Both inputs are sorted. Advancing to the closest start and consuming it
        // prevents one embedded cue from supplying evidence for multiple target cues.
        while (nearest < referenceStarts.lastIndex &&
            abs(referenceStarts[nearest + 1] - predicted) < abs(referenceStarts[nearest] - predicted)
        ) {
            nearest++
        }
        val residual = referenceStarts[nearest] - predicted
        if (abs(residual) > REFINEMENT_RADIUS_MS) continue
        referenceCursor = nearest + 1
        val bucket = residual.toInt() + REFINEMENT_RADIUS_MS
        buckets[bucket]++
        segmentBuckets[segment][bucket]++
        matches++
    }
    if (matches.toLong() * 10 < targetStarts.size.toLong() * 9) return validatedOffsetMs

    var cumulative = 0
    val medianBucket = buckets.indexOfFirst { count ->
        cumulative += count
        cumulative > matches / 2
    }
    if (medianBucket < 0) return validatedOffsetMs

    val first = (medianBucket - REFINEMENT_CONSENSUS_MS).coerceAtLeast(0)
    val last = (medianBucket + REFINEMENT_CONSENSUS_MS).coerceAtMost(buckets.lastIndex)
    for (segment in segmentBuckets.indices) {
        var support = 0
        for (bucket in first..last) {
            support += segmentBuckets[segment][bucket]
        }
        if (support.toLong() * 10 < segmentSizes[segment].toLong() * 9) return validatedOffsetMs
    }

    return validatedOffsetMs + medianBucket - REFINEMENT_RADIUS_MS
}
