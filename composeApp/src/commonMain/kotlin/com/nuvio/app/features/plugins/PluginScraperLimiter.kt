package com.nuvio.app.features.plugins

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal const val MAX_CONCURRENT_PLUGIN_SCRAPERS = 3

/**
 * Bounds plugin scraper work across all active stream searches.
 *
 * The limiter is shared by StreamSearchSessions rather than created per search,
 * so switching episodes cannot multiply the number of active plugin runtimes.
 */
internal class PluginScraperLimiter(
    permits: Int = MAX_CONCURRENT_PLUGIN_SCRAPERS,
) {
    private val semaphore = Semaphore(permits)

    suspend fun <T> withSlot(block: suspend () -> T): T =
        semaphore.withPermit { block() }
}
