package com.nuvio.app.features.player

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val DEFAULT_STILL_WATCHING_EPISODE_THRESHOLD = 3
const val MIN_STILL_WATCHING_EPISODE_THRESHOLD = 2
const val MAX_STILL_WATCHING_EPISODE_THRESHOLD = 6

internal const val STILL_WATCHING_COUNTDOWN_SECONDS = 60
private const val STILL_WATCHING_COUNTDOWN_TICK_MS = 1_000L

internal fun normalizeStillWatchingEpisodeThreshold(value: Int): Int =
    value.coerceIn(MIN_STILL_WATCHING_EPISODE_THRESHOLD, MAX_STILL_WATCHING_EPISODE_THRESHOLD)

internal fun shouldEnterStillWatchingPrompt(
    stillWatchingEnabled: Boolean,
    autoPlayNextEpisodeEnabled: Boolean,
    nextEpisodeHasAired: Boolean,
    consecutiveAutoPlayCount: Int,
    threshold: Int,
): Boolean = stillWatchingEnabled &&
    autoPlayNextEpisodeEnabled &&
    nextEpisodeHasAired &&
    consecutiveAutoPlayCount >= threshold

internal fun nextConsecutiveAutoPlayCount(
    currentCount: Int,
    isAutoPlay: Boolean,
): Int = if (isAutoPlay) currentCount + 1 else 0

internal fun PlayerScreenRuntime.countEpisodeSwitch(isAutoPlay: Boolean) {
    consecutiveAutoPlayCount = nextConsecutiveAutoPlayCount(consecutiveAutoPlayCount, isAutoPlay)
}

internal fun PlayerScreenRuntime.enterStillWatchingPrompt() {
    if (stillWatchingCountdown != null) return
    shouldPlay = false
    playerController?.pause()
    publishPartyPlayback(positionMs = currentPlaybackPositionMs())
    controlsVisible = false
    stillWatchingCountdown = STILL_WATCHING_COUNTDOWN_SECONDS
    stillWatchingJob?.cancel()
    lateinit var countdownJob: Job
    countdownJob = scope.launch(start = CoroutineStart.LAZY) {
        try {
            for (remaining in (STILL_WATCHING_COUNTDOWN_SECONDS - 1) downTo 0) {
                delay(STILL_WATCHING_COUNTDOWN_TICK_MS)
                stillWatchingCountdown = remaining
            }
        } finally {
            // An older cancelled countdown must never clear a newer prompt's Job reference.
            if (stillWatchingJob === countdownJob) stillWatchingJob = null
        }
        if (stillWatchingCountdown == 0) exitFromStillWatching()
    }
    stillWatchingJob = countdownJob
    countdownJob.start()
}

internal fun shouldDismissStillWatchingPrompt(
    promptActive: Boolean,
    playRequested: Boolean,
    isActuallyPlaying: Boolean,
): Boolean = promptActive && playRequested && isActuallyPlaying

// Resuming playback while the prompt is open (controls, media session, PiP) answers it.
internal fun PlayerScreenRuntime.onStillWatchingPlaybackChanged(
    isPlaying: Boolean,
    playRequested: Boolean,
) {
    // Engine playback can briefly stop/restart during buffering or seeking. Treat only an
    // explicit Play request as an answer to the prompt, not an isPlaying transition alone.
    if (!shouldDismissStillWatchingPrompt(
        promptActive = stillWatchingCountdown != null,
        playRequested = playRequested,
        isActuallyPlaying = isPlaying,
    )
) return
    cancelStillWatchingPrompt()
    consecutiveAutoPlayCount = 0
    shouldPlay = true
    playerController?.play()
    publishPartyPlayback(positionMs = currentPlaybackPositionMs())
    nextEpisodeCardDismissed = true
    showNextEpisodeCard = false
}

internal fun PlayerScreenRuntime.onStillWatchingContinue() {
    cancelStillWatchingPrompt()
    consecutiveAutoPlayCount = 0
    playNextEpisode()
}

internal fun PlayerScreenRuntime.exitFromStillWatching() {
    cancelStillWatchingPrompt()
    consecutiveAutoPlayCount = 0
    flushWatchProgress()
    args.onBack()
}

internal fun PlayerScreenRuntime.cancelStillWatchingPrompt() {
    stillWatchingJob?.cancel()
    stillWatchingJob = null
    stillWatchingCountdown = null
}
