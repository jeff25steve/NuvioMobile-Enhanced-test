package com.nuvio.app.core.ui

import kotlinx.atomicfu.atomic

/**
 * Fences delayed post-playback image-resume callbacks from a later playback session.
 *
 * A resume captures the current generation when playback exits. Starting another
 * playback advances the generation, making any previous delayed resume stale.
 */
internal class PlaybackImageResumeGeneration {
    private val generation = atomic(0L)

    fun beginPlayback(): Long = generation.incrementAndGet()

    fun captureForResume(): Long = generation.value

    fun isCurrent(capturedGeneration: Long): Boolean =
        generation.value == capturedGeneration
}
