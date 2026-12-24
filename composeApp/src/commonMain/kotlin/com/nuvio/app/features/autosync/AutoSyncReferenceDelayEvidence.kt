package com.nuvio.app.features.autosync

import com.nuvio.app.features.player.SubtitleSyncCue
import kotlin.math.abs

private const val REFERENCE_DELAY_MIN_CUES = 60
private const val REFERENCE_DELAY_MAX_SEED_DELTA_MS = 100.0
private const val REFERENCE_DELAY_BOUNDARY_TOLERANCE_MS = 20L
private const val REFERENCE_DELAY_MIN_THIRD_COVERAGE = 0.90
private const val REFERENCE_DELAY_MIN_PAIR_AGREEMENT = 0.95

/**
 * Extra external cues must not be mistaken for drift. Require distinct, one-to-one
 * reference anchors across every third, agreement at both cue boundaries and a
 * single tight delay close to the already unambiguous activity candidate.
 * This is not a general sparse-cue or low-confidence alignment path.
 */
internal fun proveReferenceDelayForExtraCues(
    reference: List<SubtitleSyncCue>,
    target: List<SubtitleSyncCue>,
    candidateOffsetMs: Double,
    cancellationCheck: (() -> Unit)? = null,
): Long? {
    if (reference.size < REFERENCE_DELAY_MIN_CUES || !candidateOffsetMs.isFinite()) return null
    // DP may correctly group one dialogue line with nearby signs. Independently
    // verify the original cue boundaries rather than treating those groups as
    // missing anchors. The bounded two-pointer scan rejects ambiguous neighbors.
    for (index in 1 until reference.size) {
        if ((index and 0xFF) == 0) cancellationCheck?.invoke()
        if (reference[index].startTimeMs < reference[index - 1].startTimeMs) return null
    }
    for (index in 1 until target.size) {
        if ((index and 0xFF) == 0) cancellationCheck?.invoke()
        if (target[index].startTimeMs < target[index - 1].startTimeMs) return null
    }
    val pairs = ArrayList<Pair<Int, Int>>()
    val offsets = ArrayList<Long>()
    var targetIndex = 0
    for (referenceIndex in reference.indices) {
        if ((referenceIndex and 0xFF) == 0) cancellationCheck?.invoke()
        val ref = reference[referenceIndex]
        val expected = ref.startTimeMs - candidateOffsetMs
        val lower = expected - REFERENCE_DELAY_MAX_SEED_DELTA_MS
        val upper = expected + REFERENCE_DELAY_MAX_SEED_DELTA_MS
        while (targetIndex < target.size && target[targetIndex].startTimeMs < lower) {
            if ((targetIndex and 0xFF) == 0) cancellationCheck?.invoke()
            targetIndex++
        }
        val external = target.getOrNull(targetIndex) ?: break
        if (external.startTimeMs > upper) continue
        if (target.getOrNull(targetIndex + 1)?.let { it.startTimeMs <= upper } == true) continue
        val predictedReference = external.startTimeMs + candidateOffsetMs
        if (reference.getOrNull(referenceIndex - 1)?.let {
                abs(it.startTimeMs - predictedReference) <= REFERENCE_DELAY_MAX_SEED_DELTA_MS
            } == true ||
            reference.getOrNull(referenceIndex + 1)?.let {
                abs(it.startTimeMs - predictedReference) <= REFERENCE_DELAY_MAX_SEED_DELTA_MS
            } == true
        ) continue
        pairs += referenceIndex to targetIndex
        offsets += ref.startTimeMs - external.startTimeMs
        targetIndex++
    }
    if (pairs.size < reference.size * REFERENCE_DELAY_MIN_THIRD_COVERAGE) return null
    offsets.sort()
    val delay = offsets[offsets.size / 2]
    if (abs(delay - candidateOffsetMs) > REFERENCE_DELAY_MAX_SEED_DELTA_MS) return null

    val totalByThird = IntArray(3)
    for (index in reference.indices) {
        totalByThird[((index.toLong() * 3) / reference.size).toInt()]++
    }
    val matchingByThird = IntArray(3)
    var matchingPairs = 0
    for ((index, pair) in pairs.withIndex()) {
        if ((index and 0xFF) == 0) cancellationCheck?.invoke()
        val ref = reference[pair.first]
        val external = target[pair.second]
        if (abs(ref.startTimeMs - external.startTimeMs - delay) > REFERENCE_DELAY_BOUNDARY_TOLERANCE_MS ||
            abs(ref.endTimeMs - external.endTimeMs - delay) > REFERENCE_DELAY_BOUNDARY_TOLERANCE_MS
        ) continue
        matchingPairs++
        matchingByThird[((pair.first.toLong() * 3) / reference.size).toInt()]++
    }
    if (matchingPairs < pairs.size * REFERENCE_DELAY_MIN_PAIR_AGREEMENT) return null
    if ((0..2).any { matchingByThird[it] < totalByThird[it] * REFERENCE_DELAY_MIN_THIRD_COVERAGE }) return null
    return delay
}
