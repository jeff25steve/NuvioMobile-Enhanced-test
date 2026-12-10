package com.nuvio.app.features.streams

/**
 * Skip only work queued by a search that began before the player became active.
 * Searches deliberately started from the active player's sources panel remain enabled.
 */
internal fun shouldSkipPluginScraperSearch(
    searchStartedDuringPlayback: Boolean,
    playbackActive: Boolean,
    allowPluginScrapingDuringPlayback: Boolean = false,
): Boolean = !allowPluginScrapingDuringPlayback && !searchStartedDuringPlayback && playbackActive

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
