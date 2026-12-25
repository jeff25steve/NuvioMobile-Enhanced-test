package com.nuvio.app.features.details

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

// Match Android's existing add-on dispatcher per-host limit. Keep excess episode-rating
// work suspended before entering the shared HTTP client rather than enqueueing every season.
private val omdbEpisodeRequestPermits = Semaphore(8)

internal suspend fun <T> withOmdbEpisodeRequestBudget(request: suspend () -> T): T =
    omdbEpisodeRequestPermits.withPermit { request() }
