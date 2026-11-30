package com.nuvio.app.features.voice

import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.catalog.fetchCatalogPage
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.search.SearchCatalogRequest
import com.nuvio.app.features.search.SearchRepository
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.features.servers.ServerMediaKind
import com.nuvio.app.features.servers.ServerSearchRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

private const val CONNECTED_SEARCH_TIMEOUT_MS = 8_000L
private const val CONNECTED_SEARCH_CONCURRENCY = 4
private const val CONNECTED_SEARCH_MAX_SOURCE_RESULTS = 20
private const val CONNECTED_SEARCH_MAX_TOTAL_RESULTS = 50
private const val CONNECTED_SEARCH_MAX_SOURCE_REQUESTS = 32
private const val CONNECTED_SEARCH_MAX_QUERY_LENGTH = 160

/**
 * The only network-capable path for voice-title fallback.
 *
 * It deliberately bypasses SearchRepository.search() and its UI/history pipeline. It reads the
 * already-loaded enabled source definitions, sends only the final title and catalogue media type,
 * and returns in-memory metadata for the caller's explicit chooser.
 */
internal object ConnectedVoiceSearchFallback {
    suspend fun search(
        finalTitle: String,
        includeMovies: Boolean,
        includeTvShows: Boolean,
        onCandidates: suspend (List<VoiceSearchCandidate>) -> Unit = {},
    ): List<VoiceSearchCandidate> {
        val query = finalTitle.trim()
        // Never silently alter what was recognised: reject oversized titles rather than
        // sending a truncated, potentially different query to third-party sources.
        if (query.length !in 2..CONNECTED_SEARCH_MAX_QUERY_LENGTH ||
            (!includeMovies && !includeTvShows)
        ) return emptyList()

        // Do not initialize AddonRepository or ServerRepository here. Voice fallback may only use
        // sources that are already enabled and available in the current in-memory configuration.
        val addons = AddonRepository.uiState.value.addons.enabledAddons()
        val addonRequests = SearchRepository.buildSearchRequests(addons, query)
            .filter { request -> isMediaTypeEnabled(request.type, includeMovies, includeTvShows) }
            .take(CONNECTED_SEARCH_MAX_SOURCE_REQUESTS)
        val serverRequests = ServerCatalog.searchTargets()
            .filter { ref ->
                when (ref.kind) {
                    ServerMediaKind.MOVIE -> includeMovies
                    ServerMediaKind.SERIES -> includeTvShows
                    else -> false
                }
            }
            .take((CONNECTED_SEARCH_MAX_SOURCE_REQUESTS - addonRequests.size).coerceAtLeast(0))

        if (addonRequests.isEmpty() && serverRequests.isEmpty()) return emptyList()

        val semaphore = Semaphore(CONNECTED_SEARCH_CONCURRENCY)
        val completed = withTimeoutOrNull(CONNECTED_SEARCH_TIMEOUT_MS) {
            coroutineScope {
                val addonJobs = addonRequests.map { request ->
                    async {
                        semaphore.withPermit {
                            loadAddon(request, query, includeMovies, includeTvShows)
                        }.also { candidates ->
                            val scored = scoreConnectedVoiceSearchCandidates(query, candidates)
                            if (scored.isNotEmpty()) onCandidates(scored)
                        }
                    }
                }
                val serverJobs = serverRequests.map { request ->
                    async {
                        semaphore.withPermit {
                            loadServer(request, query, includeMovies, includeTvShows)
                        }.also { candidates ->
                            val scored = scoreConnectedVoiceSearchCandidates(query, candidates)
                            if (scored.isNotEmpty()) onCandidates(scored)
                        }
                    }
                }
                (addonJobs + serverJobs).awaitAll().flatten()
            }
        } ?: emptyList()

        val scored = scoreConnectedVoiceSearchCandidates(query, completed)
        return rankVoiceSearchCandidates(
            sources = listOf(scored),
            maximumResults = CONNECTED_SEARCH_MAX_TOTAL_RESULTS,
        )
    }

    private suspend fun loadAddon(
        request: SearchCatalogRequest,
        query: String,
        includeMovies: Boolean,
        includeTvShows: Boolean,
    ): List<VoiceSearchCandidate> = try {
        val manifest = request.addon.manifest ?: return emptyList()
        fetchCatalogPage(
            manifestUrl = manifest.transportUrl,
            type = request.type,
            catalogId = request.catalogId,
            search = query,
            maxItems = CONNECTED_SEARCH_MAX_SOURCE_RESULTS,
            shareInFlightRequest = false,
        ).items
            .asSequence()
             .filter { preview -> isMediaTypeEnabled(preview.type, includeMovies, includeTvShows) }
            .take(CONNECTED_SEARCH_MAX_SOURCE_RESULTS)
            .map { preview -> preview.toVoiceSearchCandidate(request.addon.displayTitle) }
            .toList()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        emptyList()
    }

    private suspend fun loadServer(
        request: ServerSearchRef,
        query: String,
        includeMovies: Boolean,
        includeTvShows: Boolean,
    ): List<VoiceSearchCandidate> = try {
        val expectedType = when (request.kind) {
            ServerMediaKind.MOVIE -> "movie"
            ServerMediaKind.SERIES -> "series"
            else -> return emptyList()
        }
        ServerCatalog.search(request, query)
            .asSequence()
            .filter { preview ->
                normalizeVoiceSearchMediaType(preview.type) == expectedType &&
                    isMediaTypeEnabled(preview.type, includeMovies, includeTvShows)
            }
            .take(CONNECTED_SEARCH_MAX_SOURCE_RESULTS)
            .map { preview -> preview.toVoiceSearchCandidate(request.connection.name) }
            .toList()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        emptyList()
    }
}

internal fun scoreConnectedVoiceSearchCandidates(
    spokenTitle: String,
    candidates: List<VoiceSearchCandidate>,
): List<VoiceSearchCandidate> = candidates.mapNotNull { candidate ->
    val score = LocalTitleMatcher.scoreTitle(spokenTitle, candidate.title) ?: return@mapNotNull null
    candidate.copy(score = score)
}

/**
 * Deduplicate and rank all candidate sources together. Relevance takes precedence over source
 * enumeration so one slow or broad provider cannot crowd exact local/remote title matches out.
 */
internal fun rankVoiceSearchCandidates(
    sources: List<List<VoiceSearchCandidate>>,
    maximumResults: Int = CONNECTED_SEARCH_MAX_TOTAL_RESULTS,
): List<VoiceSearchCandidate> {
    if (maximumResults <= 0) return emptyList()
    val ranked = sources.asSequence()
        .flatten()
        .sortedWith(
            compareByDescending<VoiceSearchCandidate> { it.score }
                .thenBy { it.title.lowercase() }
                .thenBy { it.identity }
                .thenBy { it.sourceLabel.lowercase() },
        )
        .toList()
    return mergeVoiceSearchCandidates(listOf(ranked), maximumResults)
}

internal fun mergeVoiceSearchCandidates(
    sources: List<List<VoiceSearchCandidate>>,
    maximumResults: Int = CONNECTED_SEARCH_MAX_TOTAL_RESULTS,
): List<VoiceSearchCandidate> {
    if (maximumResults <= 0) return emptyList()
    val unique = linkedMapOf<String, VoiceSearchCandidate>()
    for (candidates in sources) {
        for (candidate in candidates) {
            if (candidate.mediaId.isBlank() || candidate.title.isBlank()) continue
            val mediaType = normalizeVoiceSearchMediaType(candidate.mediaType) ?: continue
            val canonical = candidate.copy(
                mediaType = mediaType,
                artworkUrl = candidate.artworkUrl?.takeIf(String::isNotBlank),
            )
            val existing = unique[canonical.identity]
            when {
                existing == null -> unique[canonical.identity] = canonical
                existing.artworkUrl.isNullOrBlank() && !canonical.artworkUrl.isNullOrBlank() ->
                    unique[canonical.identity] = existing.copy(artworkUrl = canonical.artworkUrl)
            }
            if (unique.size >= maximumResults) return unique.values.toList()
        }
    }
    return unique.values.toList()
}

internal fun isMediaTypeEnabled(
    mediaType: String,
    includeMovies: Boolean,
    includeTvShows: Boolean,
): Boolean = when (normalizeVoiceSearchMediaType(mediaType)) {
    "movie" -> includeMovies
    "series" -> includeTvShows
    else -> false
}

internal fun normalizeVoiceSearchMediaType(type: String): String? = when (
    type.trim().lowercase().replace(" ", "").replace("_", "")
) {
    "movie", "film" -> "movie"
    "series", "show", "tv", "tvshow" -> "series"
    else -> null
}

internal fun MetaPreview.toVoiceSearchCandidate(sourceLabel: String): VoiceSearchCandidate {
    val canonicalType = requireNotNull(normalizeVoiceSearchMediaType(type))
    return VoiceSearchCandidate(
        mediaId = id,
        mediaType = canonicalType,
        title = name,
        sourceLabel = sourceLabel,
        score = 0,
        artworkUrl = landscapePoster?.takeIf(String::isNotBlank)
            ?: banner?.takeIf(String::isNotBlank)
            ?: poster?.takeIf(String::isNotBlank),
    )
}
