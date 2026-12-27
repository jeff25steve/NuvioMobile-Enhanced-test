package com.nuvio.app.features.autosync

import kotlin.math.abs

private const val ANCHOR_INTERVALS = 4
private const val MAX_ANCHORS = 24
private const val MAX_REFERENCE_STARTS = 20_000
private const val MIN_LOCAL_SPAN_MS = 4_000L
private const val LOCAL_RESIDUAL_MS = 5.0
private const val GLOBAL_RESIDUAL_MS = 100.0
private const val MIN_MATCHING_ANCHORS = 6

/**
 * Propose one nonstandard affine scale from unique local timing patterns spread
 * over the subtitle. Unlike a full-span ratio, this tolerates different intros
 * and credits. It only supplies a candidate to the normal activity/DP gates.
 *
 * The work is bounded to 24 samples of five consecutive cue starts, at most
 * 20,000 reference starts per sample, and at most 276 long-baseline pair slopes.
 * Repeated or ambiguous local patterns do not supply anchors.
 */
internal fun inferAffineScaleFromCueStarts(
    referenceStarts: LongArray,
    targetStarts: LongArray,
    minScale: Double,
    maxScale: Double,
    cancellationCheck: (() -> Unit)? = null,
): Double? {
    if (referenceStarts.size !in MAX_ANCHORS..MAX_REFERENCE_STARTS || targetStarts.size < MAX_ANCHORS) return null
    val targetSpan = targetStarts.last() - targetStarts.first()
    if (targetSpan <= 0L) return null

    data class Anchor(val target: Long, val reference: Long, val segment: Int)
    val anchors = ArrayList<Anchor>(MAX_ANCHORS)
    val targetLastAnchor = targetStarts.lastIndex - ANCHOR_INTERVALS
    val referenceLastAnchor = referenceStarts.lastIndex - ANCHOR_INTERVALS
    val sampleCount = minOf(MAX_ANCHORS, targetLastAnchor + 1)

    for (sample in 0 until sampleCount) {
        cancellationCheck?.invoke()
        val targetIndex = (sample.toLong() * targetLastAnchor / (sampleCount - 1)).toInt()
        val start = targetStarts[targetIndex]
        val span = targetStarts[targetIndex + ANCHOR_INTERVALS] - start
        if (span < MIN_LOCAL_SPAN_MS) continue
        if ((1..ANCHOR_INTERVALS).any { targetStarts[targetIndex + it] <= targetStarts[targetIndex + it - 1] }) continue

        var uniqueIndex = -1
        for (referenceIndex in 0..referenceLastAnchor) {
            if ((referenceIndex and 0xFF) == 0) cancellationCheck?.invoke()
            val referenceStart = referenceStarts[referenceIndex]
            val referenceSpan = referenceStarts[referenceIndex + ANCHOR_INTERVALS] - referenceStart
            val localScale = referenceSpan.toDouble() / span
            if (localScale !in minScale..maxScale) continue
            var matches = true
            for (step in 1 until ANCHOR_INTERVALS) {
                val expected = (targetStarts[targetIndex + step] - start) * localScale
                val actual = referenceStarts[referenceIndex + step] - referenceStart
                if (referenceStarts[referenceIndex + step] <= referenceStarts[referenceIndex + step - 1] ||
                    abs(actual - expected) > LOCAL_RESIDUAL_MS
                ) {
                    matches = false
                    break
                }
            }
            if (!matches || referenceStarts[referenceIndex + ANCHOR_INTERVALS] <=
                referenceStarts[referenceIndex + ANCHOR_INTERVALS - 1]
            ) continue
            if (uniqueIndex >= 0) {
                uniqueIndex = -1
                break
            }
            uniqueIndex = referenceIndex
        }
        if (uniqueIndex >= 0) {
            val segment = ((start - targetStarts.first()).toDouble() / targetSpan * 3).toInt().coerceIn(0, 2)
            anchors += Anchor(start, referenceStarts[uniqueIndex], segment)
        }
    }
    if (anchors.size < MIN_MATCHING_ANCHORS) return null

    // Fit over a long baseline to avoid magnifying millisecond rounding in short
    // local windows. The median of separated slopes tolerates isolated bad anchors.
    val slopes = ArrayList<Double>(anchors.size * (anchors.size - 1) / 2)
    for (left in anchors.indices) {
        for (right in left + 1 until anchors.size) {
            val targetDelta = anchors[right].target - anchors[left].target
            if (targetDelta < targetSpan / 3 || targetDelta <= 0L) continue
            val scale = (anchors[right].reference - anchors[left].reference).toDouble() / targetDelta
            if (scale in minScale..maxScale) slopes += scale
        }
    }
    if (slopes.isEmpty()) return null
    slopes.sort()
    val scale = slopes[slopes.size / 2]
    val intercepts = anchors.map { it.reference - it.target * scale }.sorted()
    val intercept = intercepts[intercepts.size / 2]
    val segmentSupport = IntArray(3)
    var support = 0
    for (anchor in anchors) {
        if (abs(anchor.reference - (anchor.target * scale + intercept)) <= GLOBAL_RESIDUAL_MS) {
            support++
            segmentSupport[anchor.segment]++
        }
    }
    if (support < MIN_MATCHING_ANCHORS || support * 4 < anchors.size * 3 ||
        segmentSupport.any { it < 2 }
    ) return null
    return scale
}
