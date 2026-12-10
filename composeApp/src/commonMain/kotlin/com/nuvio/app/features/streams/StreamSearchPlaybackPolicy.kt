package com.nuvio.app.features.streams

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
