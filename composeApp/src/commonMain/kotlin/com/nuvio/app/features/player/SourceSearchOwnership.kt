package com.nuvio.app.features.player

/**
 * Tracks which caller owns the currently active source-search generation.
 * A stale caller must not stop work started by a newer request.
 */
internal class SourceSearchOwnership {
    private var generation = 0L

    fun begin(): Long {
        generation = if (generation == Long.MAX_VALUE) 1L else generation + 1L
        return generation
    }

    fun invalidate() {
        begin()
    }

    fun owns(candidate: Long): Boolean = candidate == generation
}
