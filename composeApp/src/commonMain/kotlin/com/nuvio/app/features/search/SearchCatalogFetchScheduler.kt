package com.nuvio.app.features.search

import com.nuvio.app.features.home.homeCatalogFetchResults
import kotlinx.coroutines.flow.Flow

internal const val SEARCH_CATALOG_MAX_CONCURRENT_FETCHES = 6

/**
 * Runs Search catalog loaders through the same bounded FIFO worker-pool policy as Home.
 *
 * The original loader index is retained so progressive results can still be displayed in
 * the configured provider order even though requests finish at different times.
 */
internal fun <R> searchCatalogFetchResults(
    loaders: List<suspend () -> R>,
): Flow<Pair<Int, Result<R>>> = homeCatalogFetchResults(
    requests = loaders.indices.toList(),
    maxConcurrent = SEARCH_CATALOG_MAX_CONCURRENT_FETCHES,
) { index ->
    loaders[index]()
}
