package com.nuvio.app.features.streams

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.*

/**
 * Skip non-player plugin searches whenever a player surface is active.
 * Player-originated source and next-episode searches explicitly opt in.
 */
internal fun shouldSkipPluginScraperSearch(
    playbackActive: Boolean,
    allowPluginScrapingDuringPlayback: Boolean = false,
): Boolean = playbackActive && !allowPluginScrapingDuringPlayback

/** A player source request must not reuse a session whose plugin results were intentionally skipped. */
internal fun shouldRestartStreamSearchForPlayer(
    allowPluginScrapingDuringPlayback: Boolean,
    pluginWorkSkipped: Boolean,
): Boolean = allowPluginScrapingDuringPlayback && pluginWorkSkipped

/** A search with skipped plugin work is partial and must be fetched again before it is cached. */
internal fun shouldCacheStreamSearchResults(
    hasResults: Boolean,
    pluginWorkSkipped: Boolean,
): Boolean = hasResults && !pluginWorkSkipped

/**
 * Waits until playback remains idle across the hand-off to queued scraper work.
 * Re-check after every idle signal because playback can become active again
 * before the waiting coroutine resumes.
 */
internal suspend fun awaitPluginScraperTurn(
    shouldPause: () -> Boolean,
    awaitIdle: suspend () -> Unit,
    awaitPriority: suspend () -> Unit,
) {
    while (shouldPause()) {
        coroutineScope {
            val idleWait = async { awaitIdle() }
            val priorityWait = async { awaitPriority() }
            select<Unit> {
                idleWait.onAwait { }
                priorityWait.onAwait { }
            }
            idleWait.cancel()
            priorityWait.cancel()
        }
    }
}

/**
 * Waits for playback to be idle before entering a potentially contended scraper slot.
 * Keeping the wait outside the semaphore prevents paused background work from starving
 * player-originated or otherwise eligible scraper tasks.
 */
internal suspend fun <T> runAfterPlaybackIdle(
    shouldPause: () -> Boolean,
    awaitIdle: suspend () -> Unit,
    awaitPriority: suspend () -> Unit,
    block: suspend () -> T,
): T {
    awaitPluginScraperTurn(shouldPause, awaitIdle, awaitPriority)
    return block()
}

/**
 * Checks eligibility both before queueing and after acquiring the shared scraper slot.
 * The second check prevents a background request from starting after playback begins
 * while it waits for a permit.
 */
internal suspend fun <T> runPluginScraperIfAllowed(
    shouldSkip: suspend () -> Boolean,
    onSkipped: () -> T,
    withSlot: suspend (suspend () -> T) -> T,
    execute: suspend () -> T,
): T {
    if (shouldSkip()) return onSkipped()
    return withSlot {
        if (shouldSkip()) onSkipped() else execute()
    }
}
