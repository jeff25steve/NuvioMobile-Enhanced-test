package com.nuvio.app.features.player

import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/**
 * Refresh only the already-selected episode when its release instant arrives. Sleeping until
 * the deadline (rather than polling) costs no work while waiting. The owner is checked again
 * after suspension; cancellation or replacing the selection never publishes a late result.
 */
internal suspend fun refreshNextEpisodeAtRelease(
    candidate: NextEpisodeInfo,
    isCurrent: () -> Boolean,
    publish: (NextEpisodeInfo) -> Unit,
    nowEpochMs: () -> Long = EpisodeReleaseDatePlatform::nowEpochMs,
    sleep: suspend (Long) -> Unit = { delay(it) },
) {
    if (candidate.hasAired) return
    val releaseEpochMs = parseEpisodeReleaseEpochMs(candidate.released) ?: return
    while (true) {
        currentCoroutineContext().ensureActive()
        if (!isCurrent()) return
        val now = nowEpochMs()
        if (now >= releaseEpochMs) {
            publish(candidate.copy(hasAired = true, unairedMessage = null))
            return
        }
        // A backward wall-clock adjustment can make an otherwise timely wake early. In that
        // case wait for the remaining deadline, without periodic checks.
        sleep(releaseEpochMs - now)
    }
}
