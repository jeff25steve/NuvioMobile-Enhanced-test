package com.nuvio.app.features.search

import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.voice.LocalTitleMatcher
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * One ephemeral search-screen source. Do not initialize any repository,
 * read storage, hydrate artwork, or start a provider request for this optional local lane.
 * The caller confines mutation to Main; every query retires its predecessor.
 */
internal class RecentCatalogSearchSession(
    private val capture: suspend () -> RecentCatalogSearchInput? = { HomeRepository.captureRecentCatalogSearchInput() },
    private val today: () -> String = CurrentDateProvider::todayIsoDate,
    private val now: () -> Long = EpisodeReleaseDatePlatform::nowEpochMs,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private var cached: RecentCatalogSearchInput? = null
    private var generation = 0L

    suspend fun find(query: String, hideUnreleasedContent: Boolean): RecentCatalogMatchResult? {
        val request = ++generation
        val normalized = query.trim()
        if (normalized.isEmpty()) {
            clear()
            return null
        }
        if (query.length > 256 || LocalTitleMatcher.normalize(normalized).length < 2) return null
        val input = cached?.takeIf(RecentCatalogSearchInput::isCurrent) ?: run {
            cached = null
            val acquired = capture() ?: return null
            currentCoroutineContext().ensureActive()
            if (request != generation || !acquired.isCurrent()) return null
            cached = acquired
            acquired
        }
        val matches = withContext(dispatcher) {
            val context = currentCoroutineContext()
            buildRecentCatalogMatches(
                sections = input.sections,
                ownedManifestUrls = input.ownedManifestUrls,
                query = normalized,
                hideUnreleasedContent = hideUnreleasedContent,
                todayIsoDate = today(),
                nowEpochMs = now(),
                checkCancelled = { context.ensureActive() },
            )
        }
        currentCoroutineContext().ensureActive()
        if (request != generation) return null
        if (!input.isCurrent()) {
            if (cached === input) clear()
            return null
        }
        return RecentCatalogMatchResult(normalized, hideUnreleasedContent, matches) {
            request == generation && input.isCurrent()
        }
    }

    fun clear() {
        generation++
        cached = null
    }
}
