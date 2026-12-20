package com.nuvio.app.features.details

import co.touchlab.kermit.Logger
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.concurrency.runCatchingUnlessCancelled
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.downloads.OfflineMetadataRepository
import com.nuvio.app.features.addons.buildAddonResourceUrl
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.fetchAddonResponseText
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.addons.supportsResource
import com.nuvio.app.features.addons.prioritizeMetaManifestsForVoiceSearchProvider
import com.nuvio.app.features.addons.voiceSearchProviderKey
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.filterReleasedItems
import com.nuvio.app.features.mdblist.MdbListMetadataService
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.features.servers.ServerItemRef
import com.nuvio.app.features.servers.ServerUserStateProjection
import com.nuvio.app.features.servers.message
import com.nuvio.app.features.servers.serverFailure
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.TmdbService
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tmdb.TMDB_RECOMMENDATIONS_PAGE_SIZE
import com.nuvio.app.features.trakt.TraktAuthRepository
import com.nuvio.app.features.trakt.TraktConnectionMode
import com.nuvio.app.features.trakt.TraktRelatedRepository
import com.nuvio.app.features.trakt.MoreLikeThisSourcePreference
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.trakt.shouldUseTraktMoreLikeThis
import com.nuvio.app.features.watched.WatchedClock
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

internal fun isSameActiveMetaDetailsLoad(
    activeRequestKey: String?,
    requestKey: String,
    activeJob: Job?,
): Boolean = activeRequestKey == requestKey && activeJob?.isActive == true

internal fun isCurrentMetaDetailsLoad(
    activeRequestKey: String?,
    requestKey: String,
    activeJob: Job?,
    requestJob: Job,
): Boolean = activeRequestKey == requestKey && activeJob === requestJob

internal fun metaDetailsRequestKey(
    type: String,
    id: String,
    preferredMetaProviderKey: String?,
    catalogMetaProviderKey: String? = null,
): String = buildString {
    append("$type:$id")
    preferredMetaProviderKey?.trim()?.takeIf(String::isNotEmpty)?.let { append(":provider:$it") }
    catalogMetaProviderKey?.trim()?.takeIf(String::isNotEmpty)?.let { append(":catalog-provider:$it") }
}


internal fun resolveTmdbEnrichmentItemId(originalItemId: String, resolvedLookupId: String): String =
    originalItemId.takeIf { it.startsWith("tmdb:", ignoreCase = true) } ?: resolvedLookupId

internal fun isMetaForRequestedItem(meta: MetaDetails, type: String, id: String): Boolean =
    meta.id == id && meta.type.equals(type, ignoreCase = true)

/**
 * Limits the provider network/parse stage without also consuming the later enrichment budget.
 * The enrichment stage owns its own timeout and remains cancellable by the caller.
 */
internal suspend fun <T : Any> fetchMetaWithTimeoutThenEnrich(
    fetchTimeoutMs: Long,
    fetch: suspend () -> T?,
    enrich: suspend (T) -> T,
): T? {
    val fetchedMeta = withTimeoutOrNull(fetchTimeoutMs) { fetch() } ?: return null
    return enrich(fetchedMeta)
}

/**
 * Canonicalizes a provider response that uses a catalogue ID even though the
 * request was made with an IMDb ID. The alias is trusted only when the payload
 * explicitly declares the same IMDb ID and media type.
 */
internal fun canonicalizeAddonMetaIdentity(
    meta: MetaDetails,
    type: String,
    requestedId: String,
): MetaDetails? {
    if (!meta.type.equals(type, ignoreCase = true)) return null
    if (meta.id == requestedId) return meta

    val requestedImdbId = requestedId.trim().takeIf(::isValidImdbId) ?: return null
    val returnedImdbId = meta.imdbId?.trim() ?: return null
    if (!returnedImdbId.equals(requestedImdbId, ignoreCase = true)) return null

    return meta.copy(id = requestedId)
}

private fun isValidImdbId(value: String): Boolean =
    value.length > 2 &&
        value.startsWith("tt", ignoreCase = true) &&
        value.substring(2).all(Char::isDigit)

object MetaDetailsRepository {
    private data class CachedMetaEntry(
        val baseMeta: MetaDetails,
        val source: MetaDetailsSource,
        val preferredProviderRefresh: PreferredProviderRefreshState? = null,
        val metaScreenMeta: MetaDetails? = null,
        val metaScreenSettingsFingerprint: String? = null,
        val tmdbEnrichmentComplete: Boolean = false,
    )

    private data class MetaScreenEnrichmentResult(
        val meta: MetaDetails,
        val tmdbEnrichmentComplete: Boolean,
    )

    private data class FetchedMetaDetails(
        val meta: MetaDetails,
        val source: MetaDetailsSource,
        val tmdbEnrichmentComplete: Boolean,
    )

    private val log = Logger.withTag("MetaDetailsRepo")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _uiState = MutableStateFlow(MetaDetailsUiState())
    val uiState: StateFlow<MetaDetailsUiState> = _uiState.asStateFlow()
    private var activeRequestKey: String? = null
    private var activeLoadJob: Job? = null
    private val catalogDetailPrefetchMutex = Mutex()
    private val cachedMetaByRequestKey = MetaCacheLru<CachedMetaEntry>(
        maxEntries = MAX_CACHED_META_ENTRIES,
        maxWeight = MAX_CACHED_META_VIDEOS,
        weigh = { entry ->
            val baseVideos = entry.baseMeta.videos
            val enrichedVideos = entry.metaScreenMeta?.videos
            val retainedEpisodeLists = if (enrichedVideos == null || enrichedVideos === baseVideos) {
                baseVideos.size
            } else {
                baseVideos.size + enrichedVideos.size
            }
            1 + retainedEpisodeLists
        },
    )

    fun load(
        type: String,
        id: String,
        preferredMetaProviderKey: String? = null,
        catalogMetaProviderKey: String? = null,
    ) {
        log.d { "load() called — type=$type id=$id" }
        InAppLogger.info("Metadata/MetaDetailsRepository", "Loading meta type=$type id=$id")
        val requestKey = metaDetailsRequestKey(type, id, preferredMetaProviderKey, catalogMetaProviderKey)
        ServerItemRef.parse(id)?.let { ref ->
            loadServerMeta(requestKey, ref)
            return
        }
        val currentState = _uiState.value
        val mdbListSettings = MdbListSettingsRepository.snapshot()
        val metaScreenSettingsFingerprint = buildMetaScreenSettingsFingerprint(mdbListSettings)
        val cachedEntryForRequest = cachedMetaByRequestKey[requestKey]
        val shouldEnrichCachedMetaForScreen = cachedEntryForRequest?.let { cachedEntry ->
            val hasCurrentEnrichment = cachedEntry.metaScreenMeta != null &&
                cachedEntry.metaScreenSettingsFingerprint == metaScreenSettingsFingerprint &&
                cachedEntry.tmdbEnrichmentComplete
            !hasCurrentEnrichment && (
                !cachedEntry.tmdbEnrichmentComplete ||
                    shouldEnrichForMetaScreen(cachedEntry.baseMeta, id, mdbListSettings)
                )
        } ?: false

        cachedEntryForRequest?.let { cachedEntry ->
            val pinnedProviderKey = preferredMetaProviderKey?.trim()?.takeIf(String::isNotEmpty)
            val backoffActive = isPreferredMetaProviderRefreshBackoffActive(
                preferredProviderKey = pinnedProviderKey,
                lastAttempt = cachedEntry.preferredProviderRefresh,
                nowEpochMs = WatchedClock.nowEpochMs(),
                retryBackoffMs = PREFERRED_PROVIDER_RETRY_BACKOFF_MS,
            )
            if (
                pinnedProviderKey != null &&
                !NetworkStatusRepository.uiState.value.isOfflineLike &&
                cachedEntry.source != MetaDetailsSource.Addon(pinnedProviderKey) &&
                !backoffActive &&
                !shouldEnrichCachedMetaForScreen
            ) {
                if (
                    (currentState.isLoading && activeRequestKey == requestKey) ||
                    isSameActiveMetaDetailsLoad(activeRequestKey, requestKey, activeLoadJob)
                ) return

                val cachedDisplayMeta = cachedEntry.metaScreenMeta
                    ?.takeIf { cachedEntry.metaScreenSettingsFingerprint == metaScreenSettingsFingerprint }
                    ?: cachedEntry.baseMeta
                _uiState.value = MetaDetailsUiState(meta = cachedDisplayMeta.withUnreleasedFilter())

                launchActiveLoad(requestKey) { requestJob ->
                    val metaLookupId = resolveMetaLookupId(itemId = id, itemType = type)
                    if (!isCurrentLoad(requestKey, requestJob)) return@launchActiveLoad
                    val manifests = findReadyMetaManifestCandidates(
                        type = type,
                        originalId = id,
                        resolvedId = metaLookupId,
                        preferredProviderKey = pinnedProviderKey,
                        catalogMetaProviderKey = catalogMetaProviderKey,
                    )
                    if (!isCurrentLoad(requestKey, requestJob)) return@launchActiveLoad
                    val availableProviderKeys = manifests.map { it.manifest.voiceSearchProviderKey() }.toSet()
                    if (
                        !shouldRevalidatePreferredMetaProvider(
                            preferredProviderKey = pinnedProviderKey,
                            cachedSource = cachedEntry.source,
                            availableProviderKeys = availableProviderKeys,
                            lastAttempt = cachedEntry.preferredProviderRefresh,
                            nowEpochMs = WatchedClock.nowEpochMs(),
                            retryBackoffMs = PREFERRED_PROVIDER_RETRY_BACKOFF_MS,
                            isOnline = !NetworkStatusRepository.uiState.value.isOfflineLike,
                            requiresMetaScreenEnrichment = shouldEnrichCachedMetaForScreen,
                        )
                    ) {
                        return@launchActiveLoad
                    }

                    if (manifests.none { it.manifest.voiceSearchProviderKey() == pinnedProviderKey }) {
                        return@launchActiveLoad
                    }

                    _uiState.value = MetaDetailsUiState(
                        isLoading = true,
                        meta = cachedDisplayMeta.withUnreleasedFilter(),
                    )
                    val refreshedMeta = withContext(Dispatchers.Default) {
                        runCatchingUnlessCancelled {
                            fetchFirstAvailableMeta(
                                manifests,
                                type,
                                resolveTmdbEnrichmentItemId(id, metaLookupId),
                            )
                        }.getOrNull()
                    }
                    if (!isCurrentLoad(requestKey, requestJob)) return@launchActiveLoad

                    if (refreshedMeta == null) {
                        val attemptState = PreferredProviderRefreshState(
                            providerKey = pinnedProviderKey,
                            attemptedAtEpochMs = WatchedClock.nowEpochMs(),
                        )
                        cachedMetaByRequestKey[requestKey] = cachedEntry.copy(
                            preferredProviderRefresh = attemptState,
                        )
                        InAppLogger.warn(
                            "Metadata/MetaDetailsRepository",
                            "Preferred metadata refresh failed provider=$pinnedProviderKey type=$type id=$id; retaining cached source=${cachedEntry.source}",
                        )
                        _uiState.value = MetaDetailsUiState(meta = cachedDisplayMeta.withUnreleasedFilter())
                        return@launchActiveLoad
                    }

                    val cachedEpisodeSource = cachedEntry.metaScreenMeta ?: cachedEntry.baseMeta
                    val refreshedMetaWithEpisodes = if (
                        normalizeMoreLikeThisType(type) == "series" &&
                        refreshedMeta.meta.groupedEpisodesForDisplay().isEmpty() &&
                        cachedEpisodeSource.groupedEpisodesForDisplay().isNotEmpty()
                    ) {
                        refreshedMeta.copy(
                            meta = mergePreferredSeriesMeta(refreshedMeta.meta, cachedEpisodeSource),
                        )
                    } else {
                        refreshedMeta
                    }
                    val preferredRefreshState = if (
                        refreshedMetaWithEpisodes.source != MetaDetailsSource.Addon(pinnedProviderKey)
                    ) {
                        PreferredProviderRefreshState(
                            providerKey = pinnedProviderKey,
                            attemptedAtEpochMs = WatchedClock.nowEpochMs(),
                        )
                    } else {
                        null
                    }

                    publishLoadedMeta(
                        requestKey = requestKey,
                        meta = refreshedMetaWithEpisodes.meta,
                        source = refreshedMetaWithEpisodes.source,
                        preferredProviderRefresh = preferredRefreshState,
                        fallbackItemId = metaLookupId,
                        tmdbEnrichmentItemId = resolveTmdbEnrichmentItemId(id, metaLookupId),
                        tmdbEnrichmentComplete = refreshedMetaWithEpisodes.tmdbEnrichmentComplete,
                        fallbackItemType = type,
                        mdbListSettings = mdbListSettings,
                        metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                        requestJob = requestJob,
                    )
                }
                return
            }
        }

        cachedEntryForRequest?.let { cachedEntry ->
            cachedEntry.metaScreenMeta
                ?.takeIf {
                    cachedEntry.tmdbEnrichmentComplete &&
                        cachedEntry.metaScreenSettingsFingerprint == metaScreenSettingsFingerprint
                }
                ?.let { cachedMeta ->
                    InAppLogger.debug("Metadata/MetaDetailsRepository", "Using cached enriched meta type=$type id=$id")
                    cancelActiveLoad()
                    activeRequestKey = requestKey
                    _uiState.value = MetaDetailsUiState(meta = cachedMeta.withUnreleasedFilter())
                    return
                }

            val cachedBaseMeta = cachedEntry.baseMeta
            if (!shouldEnrichCachedMetaForScreen) {
                InAppLogger.debug("Metadata/MetaDetailsRepository", "Using cached base meta type=$type id=$id")
                cancelActiveLoad()
                activeRequestKey = requestKey
                _uiState.value = MetaDetailsUiState(meta = cachedBaseMeta.withUnreleasedFilter())
                return
            }

            if (currentState.isLoading && activeRequestKey == requestKey) {
                log.d { "Meta screen enrichment already in flight — type=$type id=$id" }
                InAppLogger.debug("Metadata/MetaDetailsRepository", "Meta enrichment already in flight type=$type id=$id")
                return
            }

            _uiState.value = MetaDetailsUiState(
                isLoading = true,
                meta = cachedBaseMeta.withUnreleasedFilter(),
            )

            launchActiveLoad(requestKey) { requestJob ->
                val enrichedMeta = withContext(Dispatchers.Default) {
                    enrichForMetaScreen(
                        meta = cachedBaseMeta,
                        fallbackItemId = id,
                        fallbackItemType = type,
                        settings = mdbListSettings,
                        settingsFingerprint = metaScreenSettingsFingerprint,
                        tmdbEnrichmentComplete = cachedEntry.tmdbEnrichmentComplete,
                        tmdbEnrichmentItemId = id,
                    )
                }
                if (!isCurrentLoad(requestKey, requestJob)) return@launchActiveLoad
                cachedMetaByRequestKey[requestKey] = cachedMetaByRequestKey[requestKey]
                    ?.copy(
                        metaScreenMeta = enrichedMeta.meta,
                        metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                        tmdbEnrichmentComplete = enrichedMeta.tmdbEnrichmentComplete,
                    )
                    ?: cachedEntry.copy(
                        metaScreenMeta = enrichedMeta.meta,
                        metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                        tmdbEnrichmentComplete = enrichedMeta.tmdbEnrichmentComplete,
                    )
                val displayMeta = enrichedMeta.meta.withUnreleasedFilter()
                if (!isCurrentLoad(requestKey, requestJob)) return@launchActiveLoad
                _uiState.value = MetaDetailsUiState(meta = displayMeta)
            }
            return
        }

        val savedOfflineMeta = OfflineMetadataRepository.getSavedMetaDetails(id)
            ?.takeIf { isMetaForRequestedItem(it, type, id) }
        val isOffline = NetworkStatusRepository.uiState.value.isOfflineLike

        if (isOffline && publishSavedOfflineMeta(savedOfflineMeta, type, id, requestKey, "Offline")) return
        if (savedOfflineMeta != null) {
            if (currentState.meta?.type != type || currentState.meta.id != id) {
                log.d { "Using saved download metadata while refreshing for type=$type id=$id" }
                _uiState.value = MetaDetailsUiState(
                    isLoading = true,
                    meta = savedOfflineMeta.withUnreleasedFilter(),
                )
            }
        }

        if (activeRequestKey == requestKey && currentState.meta?.type == type && currentState.meta.id == id && !currentState.isLoading) {
            log.d { "Skipping reload for cached meta — type=$type id=$id" }
            InAppLogger.debug("Metadata/MetaDetailsRepository", "Skipping reload for current meta type=$type id=$id")
            cancelActiveLoad()
            activeRequestKey = requestKey
            return
        }

        if (currentState.isLoading && activeRequestKey == requestKey) {
            log.d { "Request already in flight — type=$type id=$id" }
            InAppLogger.debug("Metadata/MetaDetailsRepository", "Request already in flight type=$type id=$id")
            return
        }

        if (savedOfflineMeta == null) {
            _uiState.value = MetaDetailsUiState(isLoading = true)
        }

        launchActiveLoad(requestKey) { requestJob ->
            val metaLookupId = resolveMetaLookupId(itemId = id, itemType = type)
            if (!isCurrentLoad(requestKey, requestJob)) return@launchActiveLoad
            val manifests = findReadyMetaManifestCandidates(
                type = type,
                originalId = id,
                resolvedId = metaLookupId,
                preferredProviderKey = preferredMetaProviderKey,
                catalogMetaProviderKey = catalogMetaProviderKey,
            )
            if (!isCurrentLoad(requestKey, requestJob)) return@launchActiveLoad
            InAppLogger.info("Metadata/MetaDetailsRepository", "Resolved meta lookup id=$metaLookupId manifests=${manifests.size} originalId=$id")
            val attemptedPreferredProviderKey = preferredMetaProviderKey
                ?.trim()
                ?.takeIf { preferredKey -> manifests.any { it.manifest.voiceSearchProviderKey() == preferredKey } }

            if (manifests.isEmpty()) {
                val tmdbMeta = tryFetchTmdbFallbackMeta(type = type, id = id)
                if (!isCurrentLoad(requestKey, requestJob)) return@launchActiveLoad
                if (tmdbMeta != null) {
                    publishLoadedMeta(
                        requestKey = requestKey,
                        meta = tmdbMeta,
                        source = MetaDetailsSource.Tmdb,
                        fallbackItemId = id,
                        fallbackItemType = type,
                        mdbListSettings = mdbListSettings,
                        metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                        requestJob = requestJob,
                    )
                    return@launchActiveLoad
                }

                if (publishSavedOfflineMeta(savedOfflineMeta, type, id, requestKey, "No addon or TMDB meta")) return@launchActiveLoad

                log.w { "No addon provides meta for type=$type id=$id" }
                InAppLogger.warn("Metadata/MetaDetailsRepository", "No addon provides meta type=$type id=$id lookup=$metaLookupId")
                val message = getString(Res.string.details_no_addon_meta)
                if (!isCurrentLoad(requestKey, requestJob)) return@launchActiveLoad
                _uiState.value = MetaDetailsUiState(errorMessage = message)
                activeRequestKey = null
                return@launchActiveLoad
            }

            val enrichmentItemId = resolveTmdbEnrichmentItemId(id, metaLookupId)
            val result = withContext(Dispatchers.Default) {
                fetchFirstAvailableMeta(
                    manifests,
                    type,
                    enrichmentItemId,
                ) { provisionalMeta ->
                    withContext(Dispatchers.Main) {
                        if (isCurrentLoad(requestKey, requestJob)) {
                            _uiState.value = MetaDetailsUiState(
                                isLoading = true,
                                meta = provisionalMeta.withUnreleasedFilter(),
                            )
                        }
                    }
                }
            }
            if (!isCurrentLoad(requestKey, requestJob)) return@launchActiveLoad
            if (result != null) {
                val preferredRefreshState = attemptedPreferredProviderKey
                    ?.takeIf { it != (result.source as? MetaDetailsSource.Addon)?.providerKey }
                    ?.let { PreferredProviderRefreshState(it, WatchedClock.nowEpochMs()) }
                publishLoadedMeta(
                    requestKey = requestKey,
                    meta = result.meta,
                    source = result.source,
                    preferredProviderRefresh = preferredRefreshState,
                    fallbackItemId = metaLookupId,
                    tmdbEnrichmentItemId = resolveTmdbEnrichmentItemId(id, metaLookupId),
                    tmdbEnrichmentComplete = result.tmdbEnrichmentComplete,
                    fallbackItemType = type,
                    mdbListSettings = mdbListSettings,
                    metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                    requestJob = requestJob,
                )
                return@launchActiveLoad
            }

            val tmdbMeta = tryFetchTmdbFallbackMeta(type = type, id = id)
            if (!isCurrentLoad(requestKey, requestJob)) return@launchActiveLoad
            if (tmdbMeta != null) {
                val preferredRefreshState = attemptedPreferredProviderKey?.let {
                    PreferredProviderRefreshState(it, WatchedClock.nowEpochMs())
                }
                publishLoadedMeta(
                    requestKey = requestKey,
                    meta = tmdbMeta,
                    source = MetaDetailsSource.Tmdb,
                    preferredProviderRefresh = preferredRefreshState,
                    fallbackItemId = id,
                    fallbackItemType = type,
                    mdbListSettings = mdbListSettings,
                    metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                    requestJob = requestJob,
                )
                return@launchActiveLoad
            }

            val preferredRefreshState = attemptedPreferredProviderKey?.let {
                PreferredProviderRefreshState(it, WatchedClock.nowEpochMs())
            }
            if (
                publishSavedOfflineMeta(
                    savedMeta = savedOfflineMeta,
                    type = type,
                    id = id,
                    requestKey = requestKey,
                    reason = "Failed to load meta from all providers",
                    preferredProviderRefresh = preferredRefreshState,
                )
            ) return@launchActiveLoad

            InAppLogger.error("Metadata/MetaDetailsRepository", "Failed to load meta from all providers type=$type id=$id lookup=$metaLookupId")
            val message = getString(Res.string.details_load_failed_all_addons)
            if (!isCurrentLoad(requestKey, requestJob)) return@launchActiveLoad
            _uiState.value = MetaDetailsUiState(errorMessage = message)
            activeRequestKey = null
        }
    }

    /** Publishes saved offline details as the final metadata fallback. */
    private fun publishSavedOfflineMeta(
        savedMeta: MetaDetails?,
        type: String,
        id: String,
        requestKey: String,
        reason: String,
        preferredProviderRefresh: PreferredProviderRefreshState? = null,
    ): Boolean {
        val matchingSavedMeta = savedMeta?.takeIf { isMetaForRequestedItem(it, type, id) } ?: return false
        log.i { "$reason, using saved download metadata type=$type id=$id" }
        cachedMetaByRequestKey[requestKey] = CachedMetaEntry(
            baseMeta = matchingSavedMeta,
            source = MetaDetailsSource.Offline,
            preferredProviderRefresh = preferredProviderRefresh,
            tmdbEnrichmentComplete = true,
        )
        _uiState.value = MetaDetailsUiState(meta = matchingSavedMeta.withUnreleasedFilter())
        activeRequestKey = requestKey
        return true
    }

    fun peek(
        type: String,
        id: String,
        preferredMetaProviderKey: String? = null,
        catalogMetaProviderKey: String? = null,
    ): MetaDetails? {
        val requestKey = metaDetailsRequestKey(type, id, preferredMetaProviderKey, catalogMetaProviderKey)
        val currentMeta = _uiState.value.meta?.takeIf {
            activeRequestKey == requestKey && it.type == type && it.id == id
        }
        if (currentMeta != null) return currentMeta

        val cachedEntry = cachedMetaByRequestKey[requestKey]
        if (cachedEntry != null) {
            val cachedMeta = cachedEntry.metaScreenMeta
                ?.takeIf {
                    cachedEntry.metaScreenSettingsFingerprint ==
                        buildMetaScreenSettingsFingerprint(MdbListSettingsRepository.snapshot())
                }
                ?: cachedEntry.baseMeta
            return cachedMeta.withUnreleasedFilter()
        }

        return OfflineMetadataRepository.getSavedMetaDetails(id)
            ?.takeIf { isMetaForRequestedItem(it, type, id) }
            ?.withUnreleasedFilter()
    }

    suspend fun withPreferredMoreLikeThis(
        meta: MetaDetails,
        fallbackItemId: String,
        fallbackItemType: String,
    ): MetaDetails {
        if (meta.moreLikeThisSource == MoreLikeThisSource.SIMKL || meta.moreLikeThisSource == MoreLikeThisSource.TRAKT) {
            return meta
        }
        return withContext(Dispatchers.Default) {
            applyMoreLikeThisSource(
                meta = meta,
                fallbackItemId = fallbackItemId,
                fallbackItemType = fallbackItemType,
            )
        }.withUnreleasedFilter()
    }

    /**
     * Warms the exact detail request that a Home catalogue poster will open.
     *
     * This path is intentionally invisible to the current UI: it only populates the
     * existing bounded metadata cache, and it can be cancelled by the caller when
     * the user's scroll/visibility intent changes.
     */
    suspend fun prefetch(
        type: String,
        id: String,
        preferredMetaProviderKey: String? = null,
        catalogMetaProviderKey: String? = null,
    ) {
        if (type.isBlank() || id.isBlank()) return
        if (ServerItemRef.parse(id) != null) return
        if (NetworkStatusRepository.uiState.value.isOfflineLike) return

        val requestKey = metaDetailsRequestKey(
            type = type,
            id = id,
            preferredMetaProviderKey = preferredMetaProviderKey,
            catalogMetaProviderKey = catalogMetaProviderKey,
        )
        if (cachedMetaByRequestKey[requestKey] != null) return
        if (isSameActiveMetaDetailsLoad(activeRequestKey, requestKey, activeLoadJob)) return

        // Never queue speculative work behind another shelf. User-triggered detail
        // loads remain independent and always take priority over this best-effort path.
        if (!catalogDetailPrefetchMutex.tryLock()) return
        try {
            if (NetworkStatusRepository.uiState.value.isOfflineLike) return
            if (cachedMetaByRequestKey[requestKey] != null) return
            if (isSameActiveMetaDetailsLoad(activeRequestKey, requestKey, activeLoadJob)) return

            val metaLookupId = resolveMetaLookupId(itemId = id, itemType = type)
            if (NetworkStatusRepository.uiState.value.isOfflineLike) return
            if (cachedMetaByRequestKey[requestKey] != null) return
            if (isSameActiveMetaDetailsLoad(activeRequestKey, requestKey, activeLoadJob)) return

            val manifests = findReadyMetaManifestCandidates(
                type = type,
                originalId = id,
                resolvedId = metaLookupId,
                preferredProviderKey = preferredMetaProviderKey,
                catalogMetaProviderKey = catalogMetaProviderKey,
            )
            if (NetworkStatusRepository.uiState.value.isOfflineLike) return
            if (cachedMetaByRequestKey[requestKey] != null) return
            if (isSameActiveMetaDetailsLoad(activeRequestKey, requestKey, activeLoadJob)) return

            val enrichmentItemId = resolveTmdbEnrichmentItemId(id, metaLookupId)
            val addonResult = if (manifests.isEmpty()) {
                null
            } else {
                withContext(Dispatchers.Default) {
                    fetchFirstAvailableMeta(
                        manifests = manifests,
                        type = type,
                        enrichmentItemId = enrichmentItemId,
                    )
                }
            }
            val result = addonResult ?: tryFetchTmdbFallbackMeta(type = type, id = id)
                ?.let { meta ->
                    FetchedMetaDetails(
                        meta = meta,
                        source = MetaDetailsSource.Tmdb,
                        tmdbEnrichmentComplete = true,
                    )
                }
                ?: return

            // A real navigation/load may have completed while the speculative fetch
            // was running. Never let the speculative result replace that entry.
            if (NetworkStatusRepository.uiState.value.isOfflineLike) return
            if (cachedMetaByRequestKey[requestKey] != null) return
            if (isSameActiveMetaDetailsLoad(activeRequestKey, requestKey, activeLoadJob)) return

            cachedMetaByRequestKey[requestKey] = CachedMetaEntry(
                baseMeta = result.meta,
                source = result.source,
                tmdbEnrichmentComplete = result.tmdbEnrichmentComplete,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // Speculative work must never turn an otherwise usable Home screen into a failure.
            log.e(error) { "Catalogue metadata prefetch failed for type=$type" }
            InAppLogger.warn(
                "Metadata/MetaDetailsRepository",
                "Catalogue metadata prefetch failed type=$type error=${InAppLogger.throwableSummary(error)}",
            )
        } finally {
            catalogDetailPrefetchMutex.unlock()
        }
    }

    fun clearCachedMetadata() {
        cachedMetaByRequestKey.clear()
    }

    /** Retains only the metadata associated with the currently displayed detail request. */
    fun trimCachedMetadata() {
        cachedMetaByRequestKey.retainOnly(activeRequestKey)
    }

    fun clear() {
        cancelActiveLoad()
        activeRequestKey = null
        cachedMetaByRequestKey.clear()
        _uiState.value = MetaDetailsUiState()
    }

    suspend fun fetch(
        type: String,
        id: String,
        cacheResult: Boolean = true,
        useCache: Boolean = true,
    ): MetaDetails? {
        val requestKey = "$type:$id"
        if (useCache) {
            cachedMetaByRequestKey[requestKey]?.let { return it.baseMeta }
        }
        ServerItemRef.parse(id)?.let { ref ->
            return runCatching { ServerCatalog.details(ref).meta }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
                ?.also {
                    if (cacheResult) {
                        cachedMetaByRequestKey[requestKey] = CachedMetaEntry(
                            baseMeta = it,
                            source = MetaDetailsSource.Server,
                            tmdbEnrichmentComplete = true,
                        )
                    }
                }
        }

        val metaLookupId = resolveMetaLookupId(itemId = id, itemType = type)
        val manifests = findReadyMetaManifestCandidates(
            type = type,
            originalId = id,
            resolvedId = metaLookupId,
            preferredProviderKey = null,
        )

        var tmdbEnrichmentComplete = false
        val resolved = fetchMetaWithTimeoutThenEnrich(
            fetchTimeoutMs = FETCH_TIMEOUT_MS,
            fetch = {
                resolveMetaFromManifests(type, manifests) { candidate ->
                    fetchAddonMeta(candidate.manifest, type, candidate.requestedId)
                }
            },
            enrich = { selected ->
                val enriched = enrichFetchedMeta(
                    manifest = selected.manifest.manifest,
                    result = selected.meta,
                    id = resolveTmdbEnrichmentItemId(id, metaLookupId),
                    includeMdbList = false,
                    onTmdbEnrichmentComplete = { tmdbEnrichmentComplete = it },
                )
                selected.copy(meta = enriched)
            },
        )
        if (resolved != null) {
            if (cacheResult) {
                cachedMetaByRequestKey[requestKey] = CachedMetaEntry(
                    baseMeta = resolved.meta,
                    source = MetaDetailsSource.Addon(resolved.manifest.manifest.voiceSearchProviderKey()),
                    tmdbEnrichmentComplete = tmdbEnrichmentComplete,
                )
            }
            return resolved.meta
        }

        return tryFetchTmdbFallbackMeta(type = type, id = id)?.also { result ->
            if (cacheResult) {
                cachedMetaByRequestKey[requestKey] = CachedMetaEntry(
                    baseMeta = result,
                    source = MetaDetailsSource.Tmdb,
                    tmdbEnrichmentComplete = true,
                )
            }
        }
    }

    private val backgroundBackoffUntilByHost = mutableMapOf<String, Long>()

    internal suspend fun fetchLightweight(type: String, id: String): MetaLookupOutcome {
        val metaLookupId = resolveMetaLookupId(itemId = id, itemType = type)
        val manifests = findReadyMetaManifestCandidates(
            type = type,
            originalId = id,
            resolvedId = metaLookupId,
            preferredProviderKey = null,
        )
        if (manifests.isEmpty()) {
            return tryFetchTmdbFallbackMeta(type = type, id = id)
                ?.let { meta -> MetaLookupOutcome.Loaded(meta) }
                ?: MetaLookupOutcome.Unavailable
        }

        var throttledUntil: Long? = null
        for (candidate in manifests) {
            val manifest = candidate.manifest
            val requestId = candidate.requestedId
            val host = manifest.transportUrl.addonHost()
            val now = WatchedClock.nowEpochMs()
            val blockedUntil = backgroundBackoffUntilByHost[host]
            if (blockedUntil != null && blockedUntil > now) {
                throttledUntil = minOf(throttledUntil ?: blockedUntil, blockedUntil)
                continue
            }
            val url = buildAddonResourceUrl(
                manifestUrl = manifest.transportUrl,
                resource = "meta",
                type = type,
                id = requestId,
            )
            val response = try {
                withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                    httpRequestRaw(
                        method = "GET",
                        url = url,
                        headers = mapOf("Accept" to "application/json"),
                        body = "",
                        maxResponseBodyBytes = LIGHTWEIGHT_META_MAX_BYTES,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                log.w(error) { "Lightweight meta request failed url=$url" }
                null
            }
            if (response == null) continue

            if (response.status == 429 || response.status == 503) {
                val until = now + response.retryAfterMs()
                backgroundBackoffUntilByHost[host] = until
                InAppLogger.warn(
                    "Metadata/AddonFetch",
                    "Background lookups paused host=$host status=${response.status} for ${(until - now) / 1000}s",
                )
                throttledUntil = minOf(throttledUntil ?: until, until)
                continue
            }
            if (response.status !in 200..299 || response.body.isBlank()) continue

            val meta = try {
                withContext(Dispatchers.Default) { MetaDetailsParser.parse(response.body) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                log.w(error) { "Failed to parse lightweight meta url=$url" }
                null
            }
            if (meta != null) {
                val canonicalMeta = canonicalizeAddonMetaIdentity(meta, type, requestId)
                if (canonicalMeta != null) {
                    if (canonicalMeta.id != meta.id) {
                        log.d {
                            "Accepted lightweight metadata identity alias from ${manifest.name}: " +
                                "requested $type/$requestId, received ${meta.type}/${meta.id}"
                        }
                        InAppLogger.info(
                            "Metadata/AddonFetch",
                            "Accepted lightweight metadata identity alias source=${manifest.name} " +
                                "requested=$type/$requestId received=${meta.type}/${meta.id}",
                        )
                    }
                    return MetaLookupOutcome.Loaded(canonicalMeta)
                }
                log.w {
                    "Ignoring mismatched lightweight meta from ${manifest.name}: " +
                        "requested $type/$requestId, received ${meta.type}/${meta.id}"
                }
                InAppLogger.warn(
                    "Metadata/AddonFetch",
                    "Rejected mismatched lightweight meta source=${manifest.name} " +
                        "requested=$type/$requestId received=${meta.type}/${meta.id}",
                )
            }
        }

        return throttledUntil?.let { until -> MetaLookupOutcome.Throttled(until) } ?: MetaLookupOutcome.Failed
    }

    private fun String.addonHost(): String =
        substringAfter("://").substringBefore('/').substringBefore('?').lowercase()

    private fun com.nuvio.app.features.addons.RawHttpResponse.retryAfterMs(): Long {
        val seconds = headers["retry-after"]?.trim()?.toLongOrNull()
        val delayMs = seconds?.times(1_000L) ?: DEFAULT_BACKGROUND_BACKOFF_MS
        return delayMs.coerceIn(MIN_BACKGROUND_BACKOFF_MS, MAX_BACKGROUND_BACKOFF_MS)
    }

    private const val LIGHTWEIGHT_META_MAX_BYTES = 8 * 1024 * 1024
    private const val DEFAULT_BACKGROUND_BACKOFF_MS = 2L * 60_000L
    private const val MIN_BACKGROUND_BACKOFF_MS = 30_000L
    private const val MAX_BACKGROUND_BACKOFF_MS = 15L * 60_000L

    private fun loadServerMeta(requestKey: String, ref: ServerItemRef) {
        if (_uiState.value.isLoading && activeRequestKey == requestKey) return
        _uiState.value = MetaDetailsUiState(
            isLoading = true,
            meta = cachedMetaByRequestKey[requestKey]?.baseMeta,
        )
        launchActiveLoad(requestKey) { requestJob ->
            val result = runCatching { ServerCatalog.details(ref) }
            if (!isCurrentLoad(requestKey, requestJob)) return@launchActiveLoad
            result.fold(
                onSuccess = { details ->
                    if (!isCurrentLoad(requestKey, requestJob)) return@fold
                    val meta = details.meta
                    ServerUserStateProjection.apply(details)
                    cachedMetaByRequestKey[requestKey] = CachedMetaEntry(
                        baseMeta = meta,
                        source = MetaDetailsSource.Server,
                        tmdbEnrichmentComplete = true,
                    )
                    OfflineMetadataRepository.onMetaLoaded(meta)
                    _uiState.value = MetaDetailsUiState(meta = meta)
                },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    if (!isCurrentLoad(requestKey, requestJob)) return@fold
                    log.w { "Server details failed: ${error.serverFailure()}" }
                    val cached = cachedMetaByRequestKey[requestKey]?.baseMeta
                    val errorMessage = if (cached == null) getString(error.serverFailure().message()) else null
                    if (!isCurrentLoad(requestKey, requestJob)) return@fold
                    _uiState.value = MetaDetailsUiState(
                        meta = cached,
                        errorMessage = errorMessage,
                    )
                    if (cached == null) activeRequestKey = null
                },
            )
        }
    }

    private fun launchActiveLoad(
        requestKey: String,
        block: suspend (Job) -> Unit,
    ) {
        cancelActiveLoad()
        activeRequestKey = requestKey
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val requestJob = currentCoroutineContext()[Job] ?: return@launch
            block(requestJob)
        }
        activeLoadJob = job
        job.start()
    }

    private fun cancelActiveLoad() {
        val previousJob = activeLoadJob
        activeLoadJob = null
        previousJob?.cancel()
    }

    private fun isCurrentLoad(requestKey: String, requestJob: Job): Boolean =
        isCurrentMetaDetailsLoad(activeRequestKey, requestKey, activeLoadJob, requestJob)

    private const val MAX_CACHED_META_ENTRIES = 30
    private const val MAX_CACHED_META_VIDEOS = 1_500
    private const val FETCH_TIMEOUT_MS = 5_000L
    private const val ADDON_META_TIMEOUT_MS = 10_000L
    private const val METADATA_PROVIDER_READY_TIMEOUT_MS = 10_000L
    private const val TMDB_ENRICH_TIMEOUT_MS = 5_000L
    private const val MDBLIST_ENRICH_TIMEOUT_MS = 5_000L
    private const val PREFERRED_PROVIDER_RETRY_BACKOFF_MS = 5 * 60_000L

    private suspend fun fetchFirstAvailableMeta(
        manifests: List<MetaDetailsManifestCandidate>,
        type: String,
        enrichmentItemId: String,
        onProvisionalMeta: suspend (MetaDetails) -> Unit = {},
    ): FetchedMetaDetails? = coroutineScope {
        TmdbSettingsRepository.ensureLoaded()
        val tmdbWarmup = async {
            runCatching {
                TmdbMetadataService.prefetchEnrichment(
                    type = type,
                    id = enrichmentItemId,
                    settings = TmdbSettingsRepository.snapshot(),
                )
            }.onFailure { if (it is CancellationException) throw it }
        }
        val attempts = manifests.map { candidate ->
            async {
                withTimeoutOrNull(ADDON_META_TIMEOUT_MS) {
                    fetchAddonMeta(candidate.manifest, type, candidate.requestedId)
                }
            }
        }
        val resolved = try {
            resolveMetaFromManifests(
                requestedType = type,
                manifests = manifests.indices.toList(),
                onSelectedMeta = { selected -> onProvisionalMeta(selected.meta) },
            ) { index ->
                attempts[index].await()
            }
        } finally {
            attempts.forEach { it.cancel() }
        }
        val selected = resolved ?: run {
            tmdbWarmup.cancel()
            return@coroutineScope null
        }
        val manifest = manifests[selected.manifest].manifest
        var tmdbEnrichmentComplete = false
        val enriched = enrichFetchedMeta(
            manifest,
            selected.meta,
            enrichmentItemId,
            includeMdbList = false,
            tmdbWarmup = tmdbWarmup,
            onTmdbEnrichmentComplete = { tmdbEnrichmentComplete = it },
        )
        tmdbWarmup.cancel()
        FetchedMetaDetails(
            meta = enriched,
            source = MetaDetailsSource.Addon(manifest.voiceSearchProviderKey()),
            tmdbEnrichmentComplete = tmdbEnrichmentComplete,
        )
    }

    private suspend fun fetchAddonMeta(
        manifest: AddonManifest,
        type: String,
        id: String,
    ): MetaDetails? {
        val url = buildAddonResourceUrl(
            manifestUrl = manifest.transportUrl,
            resource = "meta",
            type = type,
            id = id,
        )

        return try {
            log.d { "Fetching meta from: $url" }
            InAppLogger.info("Metadata/AddonFetch", "Fetching meta type=$type id=$id url=${InAppLogger.redactUrl(url)}")
            val payload = fetchAddonResponseText(url)
            log.d { "Raw payload length=${payload.length}, first 500 chars: ${payload.take(500)}" }
            InAppLogger.debug("Metadata/AddonFetch", "Meta payload length=${payload.length} type=$type id=$id")
            val parsedMeta = withContext(Dispatchers.Default) { MetaDetailsParser.parse(payload) }
            val canonicalMeta = canonicalizeAddonMetaIdentity(parsedMeta, type, id)
            if (canonicalMeta == null) {
                log.w {
                    "Ignoring mismatched meta from ${manifest.name}: requested $type/$id, " +
                        "received ${parsedMeta.type}/${parsedMeta.id} imdb=${parsedMeta.imdbId}"
                }
                InAppLogger.warn(
                    "Metadata/AddonFetch",
                    "Rejected mismatched meta source=${manifest.name} requested=$type/$id " +
                        "received=${parsedMeta.type}/${parsedMeta.id}",
                )
                null
            } else {
                if (canonicalMeta.id != parsedMeta.id) {
                    InAppLogger.info(
                        "Metadata/AddonFetch",
                        "Accepted metadata identity alias source=${manifest.name} requested=$type/$id " +
                            "returned=${parsedMeta.type}/${parsedMeta.id} matchedImdb=true",
                    )
                }
                canonicalMeta
            }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log.e(e) { "Failed to fetch/parse meta from $url (manifest=${manifest.transportUrl})" }
            InAppLogger.warn("Metadata/AddonFetch", "Failed meta source=${manifest.name} url=${InAppLogger.redactUrl(url)} error=${InAppLogger.throwableSummary(e)}")
            null
        }
    }

    private suspend fun enrichFetchedMeta(
        manifest: AddonManifest,
        result: MetaDetails,
        id: String,
        includeMdbList: Boolean,
        tmdbWarmup: Deferred<*>? = null,
        onTmdbEnrichmentComplete: (Boolean) -> Unit = {},
    ): MetaDetails {
        TmdbSettingsRepository.ensureLoaded()
        val tmdbOutcome = runCatching {
            withTimeoutOrNull(TMDB_ENRICH_TIMEOUT_MS) {
                tmdbWarmup?.await()
                TmdbMetadataService.enrichMetaWithOutcome(
                    meta = result,
                    fallbackItemId = id,
                    settings = TmdbSettingsRepository.snapshot(),
                )
            }
        }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        val tmdbEnriched = tmdbOutcome?.meta ?: result
        onTmdbEnrichmentComplete(tmdbOutcome?.isComplete == true)
        val enriched = if (includeMdbList) {
            MdbListSettingsRepository.ensureLoaded()
            runCatching {
                withTimeoutOrNull(MDBLIST_ENRICH_TIMEOUT_MS) {
                    MdbListMetadataService.enrichMeta(
                        meta = tmdbEnriched,
                        fallbackItemId = id,
                        settings = MdbListSettingsRepository.snapshot(),
                    )
                }
            }.onFailure { if (it is CancellationException) throw it }.getOrNull() ?: tmdbEnriched
        } else {
            tmdbEnriched
        }
        log.d { "Parsed meta: type=${enriched.type}, name=${enriched.name}, videos=${enriched.videos.size}" }
        InAppLogger.info(
            "Metadata/AddonFetch",
            "Parsed meta source=${manifest.name} type=${enriched.type} id=${enriched.id} name=${enriched.name} videos=${enriched.videos.size}",
        )
        if (enriched.videos.isNotEmpty()) {
            val first = enriched.videos.first()
            log.d { "First video: id=${first.id} title=${first.title} s=${first.season} e=${first.episode} embeddedStreams=${first.streams.size}" }
            InAppLogger.debug("Metadata/AddonFetch", "First video id=${first.id} title=${first.title} s=${first.season} e=${first.episode} embeddedStreams=${first.streams.size}")
        }
        return enriched
    }

    private suspend fun findReadyMetaManifestCandidates(
        type: String,
        originalId: String,
        resolvedId: String,
        preferredProviderKey: String?,
        catalogMetaProviderKey: String? = null,
    ): List<MetaDetailsManifestCandidate> {
        AddonRepository.initialize()

        fun find(state: com.nuvio.app.features.addons.AddonsUiState) =
            buildMetaDetailsManifestCandidates(
                manifests = state.addons.enabledAddons().mapNotNull { it.manifest },
                type = type,
                originalId = originalId,
                resolvedId = resolvedId,
                preferredProviderKey = preferredProviderKey,
                catalogProviderKey = catalogMetaProviderKey,
            )

        val preferredKey = preferredProviderKey?.trim()?.takeIf(String::isNotEmpty)
        val catalogKey = catalogMetaProviderKey?.trim()?.takeIf(String::isNotEmpty)
        val currentState = AddonRepository.uiState.value
        val currentCandidates = find(currentState)

        fun hasRequiredProviders(candidates: List<MetaDetailsManifestCandidate>): Boolean {
            val providerKeys = candidates.mapTo(mutableSetOf()) { it.manifest.voiceSearchProviderKey() }
            return (preferredKey == null || preferredKey in providerKeys) &&
                (catalogKey == null || catalogKey in providerKeys)
        }

        if (hasRequiredProviders(currentCandidates) || !currentState.hasPendingEnabledAddonManifests()) {
            return currentCandidates
        }

        val readyState = withTimeoutOrNull(METADATA_PROVIDER_READY_TIMEOUT_MS) {
            AddonRepository.uiState.first { state ->
                hasRequiredProviders(find(state)) || !state.hasPendingEnabledAddonManifests()
            }
        } ?: AddonRepository.uiState.value

        return find(readyState)
    }

    private fun com.nuvio.app.features.addons.AddonsUiState.hasPendingEnabledAddonManifests(): Boolean =
        addons.enabledAddons().any { addon -> addon.manifest == null && addon.isRefreshing }

    private suspend fun resolveMetaLookupId(itemId: String, itemType: String): String {
        val tmdbId = itemId
            .takeIf { it.startsWith("tmdb:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.substringBefore(':')
            ?.toIntOrNull()
            ?: return itemId

        val resolved = withTimeoutOrNull(FETCH_TIMEOUT_MS) {
            TmdbService.tmdbToImdb(tmdbId = tmdbId, mediaType = itemType)
        }
            ?.takeIf { it.isNotBlank() }
            ?: itemId
        InAppLogger.debug("Metadata/MetaDetailsRepository", "TMDB lookup tmdb:$tmdbId mediaType=$itemType resolved=$resolved")
        return resolved
    }

    private suspend fun tryFetchTmdbFallbackMeta(type: String, id: String): MetaDetails? {
        InAppLogger.info("Metadata/TMDB", "Fetching standalone fallback meta type=$type id=$id")
        val result = withTimeoutOrNull(TMDB_ENRICH_TIMEOUT_MS) {
            TmdbMetadataService.fetchStandaloneMeta(
                type = type,
                id = id,
                settings = TmdbSettingsRepository.snapshot(),
            )
        }
        if (result == null) {
            InAppLogger.warn("Metadata/TMDB", "Standalone fallback returned empty type=$type id=$id")
        } else {
            InAppLogger.info("Metadata/TMDB", "Standalone fallback loaded type=${result.type} id=${result.id} name=${result.name}")
        }
        return result
    }

    private suspend fun publishLoadedMeta(
        requestKey: String,
        meta: MetaDetails,
        source: MetaDetailsSource,
        preferredProviderRefresh: PreferredProviderRefreshState? = null,
        fallbackItemId: String,
        tmdbEnrichmentItemId: String = fallbackItemId,
        tmdbEnrichmentComplete: Boolean = source !is MetaDetailsSource.Addon,
        fallbackItemType: String,
        mdbListSettings: com.nuvio.app.features.mdblist.MdbListSettings,
        metaScreenSettingsFingerprint: String,
        requestJob: Job,
    ) {
        if (!isCurrentLoad(requestKey, requestJob)) return
        val cachedEntry = CachedMetaEntry(
            baseMeta = meta,
            source = source,
            preferredProviderRefresh = preferredProviderRefresh,
            tmdbEnrichmentComplete = tmdbEnrichmentComplete,
        )
        cachedMetaByRequestKey[requestKey] = cachedEntry
        OfflineMetadataRepository.onMetaLoaded(meta)

        if (tmdbEnrichmentComplete && !shouldEnrichForMetaScreen(meta, fallbackItemId, mdbListSettings)) {
            val displayMeta = meta.withUnreleasedFilter()
            if (!isCurrentLoad(requestKey, requestJob)) return
            _uiState.value = MetaDetailsUiState(meta = displayMeta)
            return
        }

        _uiState.value = MetaDetailsUiState(
            isLoading = true,
            meta = meta,
        )
        val enrichedMeta = withContext(Dispatchers.Default) {
            enrichForMetaScreen(
                meta = meta,
                fallbackItemId = fallbackItemId,
                fallbackItemType = fallbackItemType,
                settings = mdbListSettings,
                settingsFingerprint = metaScreenSettingsFingerprint,
                tmdbEnrichmentComplete = tmdbEnrichmentComplete,
                tmdbEnrichmentItemId = tmdbEnrichmentItemId,
            )
        }
        if (!isCurrentLoad(requestKey, requestJob)) return
        cachedMetaByRequestKey[requestKey] = cachedEntry.copy(
            metaScreenMeta = enrichedMeta.meta,
            metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
            tmdbEnrichmentComplete = enrichedMeta.tmdbEnrichmentComplete,
        )
        val displayMeta = enrichedMeta.meta.withUnreleasedFilter()
        if (!isCurrentLoad(requestKey, requestJob)) return
        _uiState.value = MetaDetailsUiState(meta = displayMeta)
    }

    private suspend fun enrichForMetaScreen(
        meta: MetaDetails,
        fallbackItemId: String,
        fallbackItemType: String,
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
        settingsFingerprint: String,
        tmdbEnrichmentComplete: Boolean,
        tmdbEnrichmentItemId: String = fallbackItemId,
    ): MetaScreenEnrichmentResult {
        TmdbSettingsRepository.ensureLoaded()
        val tmdbSettings = TmdbSettingsRepository.snapshot()
        val tmdbOutcome = if (tmdbEnrichmentComplete) {
            null
        } else {
            runCatching {
                withTimeoutOrNull(TMDB_ENRICH_TIMEOUT_MS) {
                    TmdbMetadataService.enrichMetaWithOutcome(
                        meta = meta,
                        fallbackItemId = tmdbEnrichmentItemId,
                        settings = tmdbSettings,
                    )
                }
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        }
        val tmdbEnrichedMeta = tmdbOutcome?.meta ?: meta
        val updatedTmdbEnrichmentComplete = tmdbOutcome?.isComplete ?: tmdbEnrichmentComplete
        val mdbListEnrichedMeta = withTimeoutOrNull(MDBLIST_ENRICH_TIMEOUT_MS) {
            MdbListMetadataService.enrichMeta(
                meta = tmdbEnrichedMeta,
                fallbackItemId = fallbackItemId,
                settings = settings,
            )
        } ?: tmdbEnrichedMeta
        val imdbRatedMeta = OmdbEpisodeRatingsService.applyTo(
            meta = mdbListEnrichedMeta,
            fallbackItemId = fallbackItemId,
            settings = tmdbSettings,
        )
        val enrichedMeta = applyMoreLikeThisSource(
            meta = imdbRatedMeta,
            fallbackItemId = fallbackItemId,
            fallbackItemType = fallbackItemType,
        )

        return MetaScreenEnrichmentResult(
            meta = enrichedMeta,
            tmdbEnrichmentComplete = updatedTmdbEnrichmentComplete,
        )
    }

    private suspend fun applyMoreLikeThisSource(
        meta: MetaDetails,
        fallbackItemId: String,
        fallbackItemType: String,
    ): MetaDetails {
        TrackingSettingsRepository.ensureLoaded()
        TraktAuthRepository.ensureLoaded()
        TmdbSettingsRepository.ensureLoaded()

        val trackingSettings = TrackingSettingsRepository.uiState.value
        val isTraktAuthenticated = TraktAuthRepository.uiState.value.mode == TraktConnectionMode.CONNECTED
        val tmdbSettings = TmdbSettingsRepository.snapshot()

        log.d {
            "More like this source=${trackingSettings.moreLikeThisSource} simkl=${shouldUseSimklMoreLikeThis(trackingSettings.moreLikeThisSource)} " +
                "type=${meta.type} fallbackType=$fallbackItemType id=${meta.id}"
        }
        // Simkl source
        if (shouldUseSimklMoreLikeThis(trackingSettings.moreLikeThisSource) &&
            supportsMoreLikeThis(meta, fallbackItemType)
        ) {
            val items = runCatchingUnlessCancelled {
                com.nuvio.app.features.simkl.SimklRelatedRepository.getRelated(
                    meta = meta,
                    fallbackItemId = fallbackItemId,
                    fallbackItemType = fallbackItemType,
                )
            }.onFailure { error ->
                log.w { "Failed to load Simkl related titles for ${meta.id}: ${error.message}" }
            }.getOrDefault(emptyList())
            InAppLogger.info("Metadata/Simkl", "Related titles id=${meta.id} count=${items.size}")

            if (items.isNotEmpty()) {
                return meta.copy(
                    moreLikeThis = items,
                    moreLikeThisSource = MoreLikeThisSource.SIMKL,
                    moreLikeThisHasMore = false,
                )
            }
        }

        // Trakt source
        val shouldUseTrakt = shouldUseTraktMoreLikeThis(
            isAuthenticated = isTraktAuthenticated,
            source = trackingSettings.moreLikeThisSource,
        ) && supportsMoreLikeThis(meta, fallbackItemType)

        if (shouldUseTrakt) {
            val page = runCatchingUnlessCancelled {
                TraktRelatedRepository.getRelated(
                    itemId = meta.id,
                    itemType = meta.type,
                    fallbackItemId = fallbackItemId,
                    fallbackItemType = fallbackItemType,
                )
            }.onFailure { error ->
                log.w { "Failed to load Trakt related titles for ${meta.id}: ${error.message}" }
                InAppLogger.warn("Metadata/Trakt", "Failed related titles id=${meta.id} error=${InAppLogger.throwableSummary(error)}")
            }.getOrDefault(MoreLikeThisPage())
            InAppLogger.info("Metadata/Trakt", "Related titles id=${meta.id} count=${page.items.size} hasMore=${page.hasMore}")

            if (page.items.isNotEmpty()) {
                return meta.copy(
                    moreLikeThis = page.items,
                    moreLikeThisSource = MoreLikeThisSource.TRAKT,
                    moreLikeThisHasMore = page.hasMore,
                )
            }
        }

        if (!tmdbSettings.enabled || !tmdbSettings.useMoreLikeThis) {
            return meta.copy(
                moreLikeThis = emptyList(),
                moreLikeThisSource = null,
                moreLikeThisHasMore = false,
            )
        }

        InAppLogger.info(
            "Metadata/TMDB",
            "More Like This fallback id=${meta.id} count=${meta.moreLikeThis.size}",
        )
        return meta.copy(
            moreLikeThisSource = MoreLikeThisSource.TMDB.takeIf { meta.moreLikeThis.isNotEmpty() },
            moreLikeThisHasMore = meta.moreLikeThis.size >= TMDB_RECOMMENDATIONS_PAGE_SIZE,
        )
    }

    private fun shouldFetchMdbListOnMetaScreen(
        meta: MetaDetails,
        fallbackItemId: String,
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
    ): Boolean = MdbListMetadataService.shouldFetchForMeta(
        meta = meta,
        fallbackItemId = fallbackItemId,
        settings = settings,
    )

    private fun shouldEnrichForMetaScreen(
        meta: MetaDetails,
        fallbackItemId: String,
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
    ): Boolean {
        if (shouldFetchMdbListOnMetaScreen(meta, fallbackItemId, settings)) return true
        TmdbSettingsRepository.ensureLoaded()
        if (OmdbEpisodeRatingsService.shouldApply(meta, TmdbSettingsRepository.snapshot())) return true
        return shouldApplyMoreLikeThisSource(meta)
    }

    private fun shouldApplyMoreLikeThisSource(meta: MetaDetails): Boolean {
        TrackingSettingsRepository.ensureLoaded()
        TraktAuthRepository.ensureLoaded()
        TmdbSettingsRepository.ensureLoaded()

        val trackingSettings = TrackingSettingsRepository.uiState.value
        val isTraktAuthenticated = TraktAuthRepository.uiState.value.mode == TraktConnectionMode.CONNECTED
        val tmdbSettings = TmdbSettingsRepository.snapshot()
        return shouldUseSimklMoreLikeThis(trackingSettings.moreLikeThisSource) || shouldUseTraktMoreLikeThis(
            isAuthenticated = isTraktAuthenticated,
            source = trackingSettings.moreLikeThisSource,
        ) || !tmdbSettings.enabled || !tmdbSettings.useMoreLikeThis || meta.moreLikeThisSource == null && meta.moreLikeThis.isNotEmpty()
    }

    private fun buildMetaScreenSettingsFingerprint(
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
    ): String {
        TrackingSettingsRepository.ensureLoaded()
        TraktAuthRepository.ensureLoaded()
        TmdbSettingsRepository.ensureLoaded()
        val providers = settings.enabledProvidersInPriorityOrder().joinToString(",")
        val trackingSettings = TrackingSettingsRepository.uiState.value
        val traktAuthMode = TraktAuthRepository.uiState.value.mode
        val tmdbSettings = TmdbSettingsRepository.snapshot()
        return buildString {
            append("${settings.enabled}:${settings.apiKey.trim()}:$providers")
            append("|mdblist_account=${settings.accountScope.takeUnless { settings.hasApiKey }}")
            append("|more_like=${trackingSettings.moreLikeThisSource}:$traktAuthMode:${shouldUseSimklMoreLikeThis(trackingSettings.moreLikeThisSource)}")
            append("|tmdb=${tmdbSettings.enabled}:${tmdbSettings.useMoreLikeThis}:${tmdbSettings.language}")
            append("|omdb=${OmdbEpisodeRatingsService.hasApiKey}:${tmdbSettings.useEpisodeRatings}")
        }
    }

    private fun supportsMoreLikeThis(meta: MetaDetails, fallbackItemType: String): Boolean =
        normalizeMoreLikeThisType(meta.type) != null || normalizeMoreLikeThisType(fallbackItemType) != null

    private fun shouldUseSimklMoreLikeThis(source: MoreLikeThisSourcePreference): Boolean {
        if (source != MoreLikeThisSourcePreference.SIMKL) return false
        com.nuvio.app.features.simkl.SimklAuthRepository.ensureLoaded()
        return com.nuvio.app.features.simkl.SimklAuthRepository.isAuthenticated.value
    }

    private fun normalizeMoreLikeThisType(value: String?): String? =
        when (value?.trim()?.lowercase()) {
            "movie", "film" -> "movie"
            "series", "show", "tv", "tvshow" -> "series"
            else -> null
        }

    private fun MetaDetails.withUnreleasedFilter(): MetaDetails {
        val posterPattern = com.nuvio.app.core.poster.CustomPosterUrlRepository.let {
            it.ensureLoaded()
            it.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.DETAILS)
        }
        val base = withCustomPosterUrls(posterPattern)
        if (!HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent) return base
        val todayIsoDate = CurrentDateProvider.todayIsoDate()
        val releasedMoreLikeThis = base.moreLikeThis.filterReleasedItems(todayIsoDate)
        return base.copy(
            moreLikeThis = releasedMoreLikeThis,
            moreLikeThisSource = base.moreLikeThisSource.takeIf { releasedMoreLikeThis.isNotEmpty() },
            collectionItems = base.collectionItems.filterReleasedItems(todayIsoDate),
        )
    }

   
    fun findEmbeddedStreams(videoId: String): List<com.nuvio.app.features.streams.StreamItem> {
        val meta = _uiState.value.meta ?: return emptyList()
        return findEmbeddedStreamsForMeta(meta, videoId)
    }
}

internal fun findEmbeddedStreamsForMeta(
    meta: MetaDetails,
    videoId: String,
): List<com.nuvio.app.features.streams.StreamItem> {
    // Exact video requests must keep their own stream list. A root-meta request instead
    // aggregates all embedded episode streams in the server-provided video order.
    meta.videos.firstOrNull { it.id == videoId }?.let { return it.streams }
    if (videoId == meta.id) {
        if (meta.videos.size == 1) return meta.videos.single().streams
        return meta.videos.flatMap { it.streams }
    }

    val lastSeparator = videoId.lastIndexOf(':')
    val previousSeparator = if (lastSeparator > 0) videoId.lastIndexOf(':', lastSeparator - 1) else -1
    val season = if (previousSeparator >= 0 && lastSeparator > previousSeparator) {
        videoId.substring(previousSeparator + 1, lastSeparator).toIntOrNull()
    } else {
        null
    }
    val episode = if (previousSeparator >= 0) videoId.substring(lastSeparator + 1).toIntOrNull() else null
    val prefix = "$videoId:"

    if (season != null && episode != null) {
        meta.videos.firstOrNull { it.season == season && it.episode == episode }
            ?.let { return it.streams }
    }

    return meta.videos.firstOrNull { it.id.startsWith(prefix) }?.streams.orEmpty()
}

internal sealed interface MetaLookupOutcome {
    class Loaded(val meta: MetaDetails) : MetaLookupOutcome

    class Throttled(val retryAtEpochMs: Long) : MetaLookupOutcome

    object Unavailable : MetaLookupOutcome

    object Failed : MetaLookupOutcome
}
