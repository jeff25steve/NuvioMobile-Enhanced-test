package com.nuvio.app.features.player.seekpreview

/**
 * Trims an insertion-ordered seek-preview cache by both entry count and estimated retained bytes.
 *
 * Entries are removed from the eldest end, so callers can maintain LRU order by moving hits to
 * the end before calling this function. An individual frame larger than the whole budget is
 * evicted rather than allowing one oversized image to exceed the memory ceiling.
 *
 * @return the estimated bytes retained by the cache after trimming.
 */
internal fun <T> trimSeekPreviewCache(
    cache: LinkedHashMap<Long, T>,
    maxEntries: Int,
    maxBytes: Long,
    sizeInBytes: (T) -> Long,
): Long {
    val entryLimit = maxEntries.coerceAtLeast(0)
    val byteLimit = maxBytes.coerceAtLeast(0L)
    var retainedBytes = 0L

    cache.values.forEach { value ->
        val size = sizeInBytes(value).coerceAtLeast(0L)
        retainedBytes = if (Long.MAX_VALUE - retainedBytes < size) Long.MAX_VALUE else retainedBytes + size
    }

    val iterator = cache.entries.iterator()
    while ((cache.size > entryLimit || retainedBytes > byteLimit) && iterator.hasNext()) {
        val removedBytes = sizeInBytes(iterator.next().value).coerceAtLeast(0L)
        iterator.remove()
        retainedBytes = if (retainedBytes == Long.MAX_VALUE) {
            cache.values.fold(0L) { total, value ->
                val size = sizeInBytes(value).coerceAtLeast(0L)
                if (Long.MAX_VALUE - total < size) Long.MAX_VALUE else total + size
            }
        } else {
            (retainedBytes - removedBytes).coerceAtLeast(0L)
        }
    }
    return retainedBytes
}

internal fun isSeekPreviewFrameWithinDistance(
    candidatePositionMs: Long,
    requestedPositionMs: Long,
    maxDistanceMs: Long,
): Boolean {
    if (candidatePositionMs < 0L || requestedPositionMs < 0L || maxDistanceMs < 0L) return false
    val distance = if (candidatePositionMs >= requestedPositionMs) {
        candidatePositionMs - requestedPositionMs
    } else {
        requestedPositionMs - candidatePositionMs
    }
    return distance <= maxDistanceMs
}

/**
 * Finds the closest cached frame that is still representative of the requested timeline position.
 * Distant cache entries are deliberately ignored so an old preview is not shown for a new seek.
 */
internal fun nearestSeekPreviewCachePosition(
    cachePositions: Iterable<Long>,
    requestedPositionMs: Long,
    maxDistanceMs: Long,
): Long? {
    if (requestedPositionMs < 0L || maxDistanceMs < 0L) return null
    var bestPosition: Long? = null
    var bestDistance = Long.MAX_VALUE
    for (candidate in cachePositions) {
        if (!isSeekPreviewFrameWithinDistance(candidate, requestedPositionMs, maxDistanceMs)) continue
        val distance = if (candidate >= requestedPositionMs) {
            candidate - requestedPositionMs
        } else {
            requestedPositionMs - candidate
        }
        if (distance < bestDistance) {
            bestDistance = distance
            bestPosition = candidate
        }
    }
    return bestPosition
}

/**
 * A late thumbnail is useful only when it is still close to the pointer (or warm-up anchor).
 * This prevents a slow response to an earlier seek from replacing the current preview.
 */
internal fun shouldPublishSeekPreviewFrame(
    candidatePositionMs: Long,
    requestedPositionMs: Long?,
    warmUpAnchorMs: Long?,
    maxDistanceMs: Long,
): Boolean {
    val target = requestedPositionMs ?: warmUpAnchorMs ?: return false
    return isSeekPreviewFrameWithinDistance(candidatePositionMs, target, maxDistanceMs)
}

/**
 * Produces bounded seek-preview prefetch positions without overflowing timeline arithmetic.
 * The anchor is emitted first, followed by symmetric forward/backward positions.
 */
internal fun seekPreviewPrefetchTargets(
    anchorMs: Long,
    durationMs: Long,
    stepMs: Long,
): Sequence<Long> = sequence {
    if (durationMs < 0L || stepMs <= 0L) return@sequence
    val anchor = anchorMs.coerceIn(0L, durationMs)
    yield(anchor)

    var offset = stepMs
    while (offset <= durationMs - anchor || offset <= anchor) {
        if (offset <= durationMs - anchor) yield(anchor + offset)
        if (offset <= anchor) yield(anchor - offset)

        // Stop before the next increment can wrap negative and keep the sequence alive forever.
        if (Long.MAX_VALUE - offset < stepMs) break
        offset += stepMs
    }
}
