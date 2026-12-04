package com.nuvio.app.features.voice

import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.voiceSearchProviderKey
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
 * Interleave query-specific work so the primary ASR hypothesis cannot consume the entire
 * connected-source request budget before alternatives are considered.
 */
internal fun <T> interleaveVoiceSearchAlternatives(perAlternative: List<List<T>>): List<T> {
    val maximumDepth = perAlternative.maxOfOrNull { it.size } ?: return emptyList()
    return buildList {
        for (index in 0 until maximumDepth) {
            perAlternative.forEach { requests -> requests.getOrNull(index)?.let(::add) }
        }
    }
}

/** Reserve half the bounded request budget for each enabled source family, then redistribute. */
internal fun connectedVoiceSearchRequestBudgets(
    addonRequestCount: Int,
    serverRequestCount: Int,
    maximumRequests: Int = CONNECTED_SEARCH_MAX_SOURCE_REQUESTS,
): Pair<Int, Int> {
    val addonCount = addonRequestCount.coerceAtLeast(0)
    val serverCount = serverRequestCount.coerceAtLeast(0)
    val budget = maximumRequests.coerceAtLeast(0)
    if (serverCount == 0) return minOf(addonCount, budget) to 0
    if (addonCount == 0) return 0 to minOf(serverCount, budget)

    var addonLimit = minOf(addonCount, budget / 2)
    var serverLimit = minOf(serverCount, budget - budget / 2)
    var remaining = budget - addonLimit - serverLimit
    val addonExtra = minOf(remaining, addonCount - addonLimit)
    addonLimit += addonExtra
    remaining -= addonExtra
    serverLimit += minOf(remaining, serverCount - serverLimit)
    return addonLimit to serverLimit
}

/**
 * The only network-capable path for voice-title fallback.
 *
 * It deliberately bypasses SearchRepository.search() and its UI/history pipeline. It reads the
 * already-loaded enabled source definitions, sends only bounded on-device transcript hypotheses
 * and catalogue media types, and returns in-memory metadata for the caller's explicit chooser.
 */
internal object ConnectedVoiceSearchFallback {
    suspend fun search(
        transcriptAlternatives: List<VoiceSearchTranscriptAlternative>,
        includeMovies: Boolean,
        includeTvShows: Boolean,
        onCandidates: suspend (List<VoiceSearchCandidate>) -> Unit = {},
    ): List<VoiceSearchCandidate> {
        val queries = rankVoiceSearchTranscriptQuality(transcriptAlternatives)
            .filter { it.text.length in 2..CONNECTED_SEARCH_MAX_QUERY_LENGTH }
            .distinctBy { LocalTitleMatcher.normalize(it.text) }
            .take(5)
        if (queries.isEmpty() || (!includeMovies && !includeTvShows)) return emptyList()

        // Do not initialize AddonRepository or ServerRepository here. Voice fallback may only use
        // sources that are already enabled and available in the current in-memory configuration.
        val addons = AddonRepository.uiState.value.addons.enabledAddons()
        val addonRequestsByQuery = queries.map { hypothesis ->
            SearchRepository.buildSearchRequests(addons, hypothesis.text)
                .filter { request -> isMediaTypeEnabled(request.type, includeMovies, includeTvShows) }
                .map { request -> Triple(hypothesis.text, hypothesis.confidence, request) }
        }
        val serverTargets = ServerCatalog.searchTargets().filter { ref ->
            when (ref.kind) {
                ServerMediaKind.MOVIE -> includeMovies
                ServerMediaKind.SERIES -> includeTvShows
                else -> false
            }
        }
        val serverRequestsByQuery = queries.map { hypothesis ->
            serverTargets.map { request -> Triple(hypothesis.text, hypothesis.confidence, request) }
        }
        val allAddonRequests = interleaveVoiceSearchAlternatives(addonRequestsByQuery)
        val allServerRequests = interleaveVoiceSearchAlternatives(serverRequestsByQuery)
        val (addonLimit, serverLimit) = connectedVoiceSearchRequestBudgets(
            addonRequestCount = allAddonRequests.size,
            serverRequestCount = allServerRequests.size,
        )
        val addonRequests = allAddonRequests.take(addonLimit)
        val serverRequests = allServerRequests.take(serverLimit)
        if (addonRequests.isEmpty() && serverRequests.isEmpty()) return emptyList()

        val semaphore = Semaphore(CONNECTED_SEARCH_CONCURRENCY)
        val completed = withTimeoutOrNull(CONNECTED_SEARCH_TIMEOUT_MS) {
            coroutineScope {
                val addonJobs = addonRequests.map { (query, confidence, request) ->
                    async {
                        semaphore.withPermit {
                            loadAddon(request, query, includeMovies, includeTvShows)
                        }.let { candidates ->
                            scoreConnectedVoiceSearchCandidates(query, confidence, candidates)
                        }.also { scored ->
                            if (scored.isNotEmpty()) onCandidates(scored)
                        }
                    }
                }
                val serverJobs = serverRequests.map { (query, confidence, request) ->
                    async {
                        semaphore.withPermit {
                            loadServer(request, query, includeMovies, includeTvShows)
                        }.let { candidates ->
                            scoreConnectedVoiceSearchCandidates(query, confidence, candidates)
                        }.also { scored ->
                            if (scored.isNotEmpty()) onCandidates(scored)
                        }
                    }
                }
                (addonJobs + serverJobs).awaitAll().flatten()
            }
        } ?: emptyList()

        return rankVoiceSearchCandidates(
            sources = listOf(completed),
            maximumResults = CONNECTED_SEARCH_MAX_TOTAL_RESULTS,
            preserveReleaseVariants = queries.any { voiceSearchQueryIncludesYear(it.text) },
        )
    }

    private suspend fun loadAddon(
        request: SearchCatalogRequest,
        query: String,
        includeMovies: Boolean,
        includeTvShows: Boolean,
    ): List<VoiceSearchCandidate> = try {
        val manifest = request.addon.manifest ?: return emptyList()
        val providerKey = manifest.voiceSearchProviderKey()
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
            .map { preview ->
                preview.toVoiceSearchCandidate(
                    sourceLabel = request.addon.displayTitle,
                    sourceIdentity = "addon:$providerKey",
                    preferredMetaProviderKey = providerKey,
                )
            }
            .toList()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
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
            .map { preview ->
                val providerKey = preview.preferredMetaProviderKey
                preview.withServerVoiceSearchIdentity(request.connection.id).toVoiceSearchCandidate(
                    sourceLabel = request.connection.name,
                    sourceIdentity = providerKey?.let { "addon:$it" } ?: "server:${request.connection.id}",
                    preferredMetaProviderKey = providerKey,
                )
            }
            .toList()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }
}

internal fun scoreConnectedVoiceSearchCandidates(
    spokenTitle: String,
    transcriptConfidence: Float?,
    candidates: List<VoiceSearchCandidate>,
): List<VoiceSearchCandidate> {
    val normalizedQuery = LocalTitleMatcher.normalizeForSearch(spokenTitle)
    val preparedQuery = LocalTitleMatcher.prepareQuery(normalizedQuery, transcriptConfidence)
    return candidates.mapNotNull { candidate ->
        var bestScore: Int? = null
        for (index in candidate.normalizedTitleVariants.indices) {
            val score = LocalTitleMatcher.scorePreparedTitle(
                query = preparedQuery,
                normalizedCandidateTitle = candidate.normalizedTitleVariants[index],
                candidateWords = candidate.normalizedTitleVariantWords[index],
                allowPrefixSuggestions = true,
                releaseYear = candidate.releaseYear,
            )
            if (score != null && (bestScore == null || score > bestScore)) {
                bestScore = score
            }
        }
        candidate.copy(score = bestScore ?: return@mapNotNull null)
    }
}

/**
 * Deduplicate and rank all candidate sources together. Relevance takes precedence over source
 * enumeration so one slow or broad provider cannot crowd exact local/remote title matches out.
 */
internal fun rankVoiceSearchCandidates(
    sources: List<List<VoiceSearchCandidate>>,
    maximumResults: Int = CONNECTED_SEARCH_MAX_TOTAL_RESULTS,
    preserveReleaseVariants: Boolean = false,
): List<VoiceSearchCandidate> {
    if (maximumResults <= 0) return emptyList()
    val ranked = sources.asSequence()
        .flatten()
        .sortedWith(
            compareByDescending<VoiceSearchCandidate> { it.score }
                .thenByDescending { voiceSearchMetadataCompleteness(it) }
                .thenByDescending { it.releaseYear ?: Int.MIN_VALUE }
                .thenByDescending {
                    formatVoiceSearchImdbRating(it.imdbRating)?.toDoubleOrNull() ?: -1.0
                }
                .thenBy { LocalTitleMatcher.normalizeForSearch(it.title) }
                .thenBy { it.identity }
                .thenBy { it.sourceLabel.lowercase() },
        )
        .toList()

    // Keep provider-scoped identities for playback/detail routing, then collapse duplicates
    // only in the chooser by canonical display title and media type.
    val providerMerged = mergeVoiceSearchCandidates(
        sources = listOf(ranked),
        maximumResults = Int.MAX_VALUE,
    )
    val uniqueTitles = linkedMapOf<String, VoiceSearchCandidate>()
    for (candidate in providerMerged) {
        val titleKey = buildString {
            append(candidate.mediaType)
            append(':')
            append(LocalTitleMatcher.normalizeForSearch(candidate.title))
            if (preserveReleaseVariants) {
                append(':')
                append(candidate.releaseYear ?: "unknown")
            }
        }
        val existing = uniqueTitles[titleKey]
        uniqueTitles[titleKey] = if (existing == null) {
            candidate
        } else {
            mergeVoiceSearchTitleDuplicate(existing, candidate)
        }
    }
    return uniqueTitles.values.take(maximumResults)
}

private fun voiceSearchMetadataCompleteness(candidate: VoiceSearchCandidate): Int = listOf(
    formatVoiceSearchImdbRating(candidate.imdbRating) != null,
    candidate.releaseYear != null,
    !candidate.logoUrl.isNullOrBlank(),
    !candidate.artworkUrl.isNullOrBlank() || candidate.artworkFallbackUrls.isNotEmpty(),
).count { it }

private fun mergeVoiceSearchTitleDuplicate(
    preferred: VoiceSearchCandidate,
    duplicate: VoiceSearchCandidate,
): VoiceSearchCandidate {
    val artworkUrls = (
        listOfNotNull(preferred.artworkUrl, duplicate.artworkUrl) +
            preferred.artworkFallbackUrls + duplicate.artworkFallbackUrls
        ).map(String::trim).filter(String::isNotBlank).distinct().take(5)
    val aliases = (preferred.alternateTitles + duplicate.alternateTitles)
        .distinctBy(LocalTitleMatcher::normalize)
        .take(8)
    return preferred.copy(
        artworkUrl = artworkUrls.firstOrNull(),
        artworkFallbackUrls = artworkUrls.drop(1),
        alternateTitles = aliases,
        releaseYear = preferred.releaseYear ?: duplicate.releaseYear,
        imdbRating = preferred.imdbRating
            ?.takeIf { formatVoiceSearchImdbRating(it) != null }
            ?: duplicate.imdbRating?.takeIf { formatVoiceSearchImdbRating(it) != null },
        logoUrl = preferred.logoUrl?.takeIf(String::isNotBlank)
            ?: duplicate.logoUrl?.takeIf(String::isNotBlank),
    )
}

internal fun voiceSearchQueryIncludesYear(spokenTitle: String): Boolean =
    LocalTitleMatcher.trailingVoiceSearchYear(
        LocalTitleMatcher.normalizeForSearch(spokenTitle),
    ) != null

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
                else -> {
                    val artworkUrls = (
                        listOfNotNull(existing.artworkUrl, canonical.artworkUrl) +
                            existing.artworkFallbackUrls + canonical.artworkFallbackUrls
                        ).map(String::trim).filter(String::isNotBlank).distinct().take(5)
                    val aliases = (existing.alternateTitles + canonical.alternateTitles)
                        .distinctBy(LocalTitleMatcher::normalize)
                        .take(8)
                    val releaseYear = existing.releaseYear ?: canonical.releaseYear
                    val imdbRating = existing.imdbRating ?: canonical.imdbRating
                    val logoUrl = existing.logoUrl ?: canonical.logoUrl
                    if (
                        artworkUrls.firstOrNull() != existing.artworkUrl ||
                        artworkUrls.drop(1) != existing.artworkFallbackUrls ||
                        aliases != existing.alternateTitles ||
                        releaseYear != existing.releaseYear ||
                        imdbRating != existing.imdbRating ||
                        logoUrl != existing.logoUrl
                    ) {
                        unique[canonical.identity] = existing.copy(
                            artworkUrl = artworkUrls.firstOrNull(),
                            artworkFallbackUrls = artworkUrls.drop(1),
                            alternateTitles = aliases,
                            releaseYear = releaseYear,
                            imdbRating = imdbRating,
                            logoUrl = logoUrl,
                        )
                    }
                }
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

internal fun MetaPreview.toVoiceSearchCandidate(
    sourceLabel: String,
    sourceIdentity: String = sourceLabel.trim().lowercase(),
    preferredMetaProviderKey: String? = this.preferredMetaProviderKey,
): VoiceSearchCandidate {
    val canonicalType = requireNotNull(normalizeVoiceSearchMediaType(type))
    val artworkUrls = voiceSearchArtworkUrls()
    return VoiceSearchCandidate(
        mediaId = id,
        mediaType = canonicalType,
        title = name,
        sourceLabel = sourceLabel,
        score = 0,
        artworkUrl = artworkUrls.firstOrNull(),
        artworkFallbackUrls = artworkUrls.drop(1),
        alternateTitles = alternateTitles,
        sourceIdentity = sourceIdentity,
        preferredMetaProviderKey = preferredMetaProviderKey,
        releaseYear = voiceSearchReleaseYear(),
        imdbRating = voiceSearchImdbRating(),
        logoUrl = logo,
    )
}
