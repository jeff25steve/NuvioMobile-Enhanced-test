package com.nuvio.app.features.player.seekpreview

/**
 * Controller-confined cache. A frame's dimensions stay fixed, so measure it once
 * and keep the total in sync with replacements, evictions and feed resets.
 */
internal class SeekPreviewFrameCache<T : Any>(
    maxEntries: Int,
    maxBytes: Long,
    private val sizeInBytes: (T) -> Long,
) {
    private class Entry<T>(val value: T, val bytes: Long)

    private val entries = LinkedHashMap<Long, Entry<T>>()
    private val entryLimit = maxEntries.coerceAtLeast(0)
    private val byteLimit = maxBytes.coerceAtLeast(0L)
    val keys: Set<Long> get() = entries.keys
    var retainedBytes = 0L
        private set

    operator fun get(position: Long): T? = entries[position]?.value

    /** Only explicit fallback hits change recency. Preview lookups leave it alone. */
    fun promote(position: Long): T? {
        val entry = entries.remove(position) ?: return null
        entries[position] = entry
        return entry.value
    }

    operator fun set(position: Long, value: T) {
        val bytes = sizeInBytes(value).coerceAtLeast(0L)
        if (entryLimit == 0 || bytes > byteLimit) {
            // Oldest-first trimming would evict everything including this frame.
            clear()
            return
        }
        entries.remove(position)?.let { retainedBytes -= it.bytes }
        // Make room before adding so even a Long.MAX_VALUE budget cannot overflow.
        if (entries.size >= entryLimit || retainedBytes > byteLimit - bytes) {
            val oldest = entries.values.iterator()
            while (entries.size >= entryLimit || retainedBytes > byteLimit - bytes) {
                retainedBytes -= oldest.next().bytes
                oldest.remove()
            }
        }
        entries[position] = Entry(value, bytes)
        retainedBytes += bytes
    }

    fun clear() {
        entries.clear()
        retainedBytes = 0L
    }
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

internal fun isSeekPreviewCacheHitUsable(
    cachedPositionMs: Long?,
    requestedPositionMs: Long,
    maxDistanceMs: Long,
): Boolean = cachedPositionMs != null &&
    isSeekPreviewFrameWithinDistance(cachedPositionMs, requestedPositionMs, maxDistanceMs)

/**
 * Native thumbnails are keyed to the video keyframe at or before the requested timestamp.
 * A long GOP can make that keyframe much more than two seconds earlier; it is still the
 * correct preview for that request.
 */
internal fun isSeekPreviewKeyframeAtOrBeforeTarget(
    framePositionMs: Long,
    requestedPositionMs: Long,
): Boolean = framePositionMs >= 0L &&
    requestedPositionMs >= 0L &&
    framePositionMs <= requestedPositionMs

internal fun isSeekPreviewPrefetchResultForTarget(
    framePositionMs: Long,
    requestedPositionMs: Long,
    availableKeyframePositions: Iterable<Long>,
): Boolean = isSeekPreviewKeyframeAtOrBeforeTarget(framePositionMs, requestedPositionMs) &&
    // The arriving frame participates even if blank. Check before inserting it
    // because eviction could hide a newer preceding keyframe.
    availableKeyframePositions.none { it > framePositionMs && it <= requestedPositionMs }

/**
 * Finds the closest cached frame that is still representative of the requested timeline position.
 * Distant cache entries are ignored so an old preview is not shown for a new seek.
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
        val distance = if (candidate >= requestedPositionMs) candidate - requestedPositionMs
            else requestedPositionMs - candidate
        if (distance < bestDistance) {
            bestDistance = distance
            bestPosition = candidate
        }
    }
    return bestPosition
}

/**
 * Finds the most recent cached native keyframe at or before the requested timeline position.
 * Native thumbnails use this same preceding-keyframe contract, so a future frame is not a valid
 * fallback even when it happens to be closer in absolute time.
 */
internal fun nearestSeekPreviewCachePositionAtOrBeforeTarget(
    cachePositions: Iterable<Long>,
    requestedPositionMs: Long,
    maxDistanceMs: Long,
): Long? {
    if (requestedPositionMs < 0L || maxDistanceMs < 0L) return null
    var bestPosition: Long? = null
    for (candidate in cachePositions) {
        if (candidate > requestedPositionMs) continue
        if (!isSeekPreviewFrameWithinDistance(candidate, requestedPositionMs, maxDistanceMs)) continue
        if (bestPosition == null || candidate > bestPosition) bestPosition = candidate
    }
    return bestPosition
}

/**
 * A native keyframe is publishable for the active seek/warm-up target when it is not after it.
 * Do not apply the cache-hit distance tolerance here: keyframe gaps vary by source and may be
 * longer than two seconds.
 */
internal fun shouldPublishSeekPreviewFrame(
    candidatePositionMs: Long,
    requestedPositionMs: Long?,
    warmUpAnchorMs: Long?,
): Boolean {
    val target = requestedPositionMs ?: warmUpAnchorMs ?: return false
    return isSeekPreviewKeyframeAtOrBeforeTarget(candidatePositionMs, target)
}

internal fun seekPreviewPrefetchTargets(
    anchorMs: Long,
    durationMs: Long,
    stepMs: Long,
    targetCount: Int = 48,
    localOffsetsMs: List<Long> = listOf(5_000L, 10_000L, 20_000L, 30_000L, 60_000L),
): Sequence<Long> = sequence {
    if (durationMs < 0L || stepMs <= 0L || targetCount <= 0) return@sequence
    val anchor = anchorMs.coerceIn(0L, durationMs)
    val seen = LinkedHashSet<Long>(targetCount)
    yield(anchor)
    seen += anchor

    for (offset in localOffsetsMs) {
        if (seen.size >= targetCount) break
        if (offset <= 0L) continue
        if (offset <= durationMs - anchor && seen.add(anchor + offset)) yield(anchor + offset)
        if (seen.size >= targetCount) break
        if (offset <= anchor && seen.add(anchor - offset)) yield(anchor - offset)
    }

    var offset = stepMs
    while (seen.size < targetCount && (offset <= durationMs - anchor || offset <= anchor)) {
        if (offset <= durationMs - anchor && seen.add(anchor + offset)) yield(anchor + offset)
        if (seen.size >= targetCount) break
        if (offset <= anchor && seen.add(anchor - offset)) yield(anchor - offset)

        if (Long.MAX_VALUE - offset < stepMs) break
        offset += stepMs
    }
}

internal fun shouldRunSeekPreviewSpeculation(
    enabled: Boolean,
    controlsVisible: Boolean,
    playbackBuffering: Boolean,
    scrubbing: Boolean,
    hasFeed: Boolean,
): Boolean = enabled && controlsVisible && !playbackBuffering && !scrubbing && hasFeed

/** Probe the center first, but check every pixel before discarding a dark scene. */
internal inline fun hasSeekPreviewContent(
    width: Int,
    height: Int,
    readRows: (pixels: IntArray, start: Int, count: Int) -> Unit,
): Boolean {
    if (width <= 0 || height <= 0) return false
    val rows = minOf(4, height)
    val pixels = IntArray(width * rows)
    val center = (height / 2) / rows * rows
    var start = center
    do {
        val count = minOf(rows, height - start)
        readRows(pixels, start, count)
        for (index in 0 until count * width) {
            val argb = pixels[index]
            // Ignore fully transparent pixels and the lowest two bits of JPEG noise.
            if (argb ushr 24 != 0 && (argb and 0x00fcfcfc) != 0) return true
        }
        start += count
        if (start == height) start = 0
    } while (start != center)
    return false
}

internal fun shouldDecodeSeekPreview(
    cached: Boolean,
    scrubbing: Boolean,
    buffering: Boolean,
    speculationAllowed: Boolean,
): Boolean = !cached && (scrubbing || (!buffering && speculationAllowed))
