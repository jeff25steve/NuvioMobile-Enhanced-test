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
import com.nuvio.app.features.tmdb.TmdbSettings
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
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

internal fun tmdbEnrichmentFallbackItemId(originalItemId: String, resolvedLookupId: String): String =
    originalItemId.takeIf { it.startsWith("tmdb:", ignoreCase = true) } ?: resolvedLookupId

internal fun isMetaForRequestedItem(meta: MetaDetails, type: String, id: String): Boolean =
    meta.id == id && meta.type.equals(type, ignoreCase = true)

// Watched badges use provider episode IDs, coordinates, release dates and availability.
// Presentation enrichment changes none of them and can load every season of every show.
internal enum class AddonMetaPurpose {
    Display,
    WatchedBadge,
    ;

    inline fun select(base: MetaDetails, enrich: (MetaDetails) -> MetaDetails): MetaDetails = when (this) {
        Display -> enrich(base)
        WatchedBadge -> base
    }
}

object MetaDetailsRepository {
    private data class CachedMetaEntry(
        val baseMeta: MetaDetails,
        val source: MetaDetailsSource,
        val preferredProviderRefresh: PreferredProviderRefreshState? = null,
        val metaScreenMeta: MetaDetails? = null,
        val metaScreenSettingsFingerprint: String? = null,
    )

    private data class FetchedMetaDetails(
        val meta: MetaDetails,
        val source: MetaDetailsSource,
    )

    private val log = Logger.withTag("MetaDetailsRepo")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _uiState = MutableStateFlow(MetaDetailsUiState())
    private val ownerSlot = MetadataOwnerSlot()
    private val _ownerAvailability = MutableStateFlow(MetadataOwnerAvailability())
    private val ownerAvailabilityState = _ownerAvailability.asStateFlow()
    internal val ownerAvailability: StateFlow<MetadataOwnerAvailability>
        get() {
            ownerObservation.start()
            return ownerAvailabilityState
        }
    val uiState = guardedMetadataFlow(_uiState, ::currentUiState)
    // Explicit invalidation (settings/account/cache clear), not memory-pressure trimming.
    private val _metadataRevision = MutableStateFlow(0L)
    internal val metadataRevision: StateFlow<Long> = _metadataRevision.asStateFlow()
    private var activeRequestKey: String? = null
    private var activeSettingsFingerprint: String? = null
    private var activeLoadJob: Job? = null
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

    private val ownerObservation = MetadataOwnerObservation(scope, ::metadataOwnershipChanges) {
        val owner = captureMetadataAccessOwner()
        if (owner == null) revokeStaleOwner() else admitOwner(owner)
    }

    /** Direct reads and observer delivery must use the current ready local owner. */
    fun currentUiState(): MetaDetailsUiState {
        val state = ownerSlot.readCurrent { _uiState.value } ?: return MetaDetailsUiState()
        if (state.meta?.moreLikeThisSource != MoreLikeThisSource.ADDON) return state
        val safe = state.withCurrentAddonRelated()
        return ownerSlot.readCurrent { safe.takeIf { _uiState.value === state } } ?: MetaDetailsUiState()
    }

    private fun currentOwner(): MetadataAccessOwner? {
        ownerSlot.currentIfValid()?.let { return it }
        val owner = captureMetadataAccessOwner()
        if (owner == null) {
            revokeStaleOwner()
            return null
        }
        return admitOwner(owner)?.also { ownerObservation.start() }
    }

    private fun requestOwner(requiredOwner: MetadataAccessOwner?): MetadataAccessOwner? =
        selectMetadataRequestOwner(requiredOwner, ::currentOwner) { requested ->
            admitOwner(requested)?.also { ownerObservation.start() }
        }

    private fun admitOwner(owner: MetadataAccessOwner): MetadataAccessOwner? {
        var oldJob: Job? = null
        val admitted = ownerSlot.admit(owner) { hadOwner ->
            if (hadOwner) oldJob = resetOwnerState()
            _ownerAvailability.update { MetadataOwnerAvailability(it.epoch + 1L, ready = true) }
        }
        oldJob?.cancel()
        return owner.takeIf { admitted }
    }

    private fun revokeStaleOwner() {
        var oldJob: Job? = null
        ownerSlot.revokeIfStale {
            oldJob = resetOwnerState()
            _ownerAvailability.update { MetadataOwnerAvailability(it.epoch + 1L, ready = false) }
        }
        oldJob?.cancel()
    }

    /** Called under the metadata slot lock; cancel the detached job outside all locks. */
    private fun resetOwnerState(): Job? {
        val oldJob = detachActiveLoad()
        activeRequestKey = null
        cachedMetaByRequestKey.clear()
        _uiState.value = MetaDetailsUiState()
        _metadataRevision.update { it + 1L }
        return oldJob
    }

    internal fun prepareMetadataOwner(expectedRevision: Long): Boolean {
        val owner = currentOwner() ?: return false
        return ownerSlot.read(owner) { metadataRevision.value == expectedRevision } == true
    }

    internal fun isCurrentMetadataOwner(expectedRevision: Long): Boolean =
        ownerSlot.readCurrent { metadataRevision.value == expectedRevision } == true

    /** Check the observed UI owner epoch synchronously without admitting a replacement owner. */
    internal fun isCurrentMetadataOwnerEpoch(expectedEpoch: Long): Boolean =
        ownerSlot.readCurrent {
            val availability = ownerAvailabilityState.value
            availability.ready && availability.epoch == expectedEpoch
        } == true

    internal fun withCurrentMetadataOwner(expectedRevision: Long, action: () -> Unit): Boolean =
        ownerSlot.readCurrent {
            if (metadataRevision.value != expectedRevision) false else { action(); true }
        } == true

    private fun captureCacheWriter(owner: MetadataAccessOwner): ((String, CachedMetaEntry) -> Boolean)? {
        val writer = ownerSlot.read(owner) { cachedMetaByRequestKey.captureWriter() } ?: return null
        return { key, entry ->
            val current = entry.metaScreenMeta?.let { hasCurrentAddonRelatedSource(it) } != false
            val safeEntry = if (current) entry else entry.copy(metaScreenMeta = null, metaScreenSettingsFingerprint = null)
            ownerSlot.read(owner) { writer(key, safeEntry) } == true
        }
    }

    private fun publishState(
        owner: MetadataAccessOwner,
        state: MetaDetailsUiState,
        requestKey: String? = null,
        requestJob: Job? = null,
    ) {
        val safe = state.withCurrentAddonRelated()
        ownerSlot.read(owner) {
            if (requestJob == null || requestKey != null &&
                isCurrentMetaDetailsLoad(activeRequestKey, requestKey, activeLoadJob, requestJob)) {
                _uiState.value = safe
            }
        }
    }

    private fun setActiveRequest(
        owner: MetadataAccessOwner,
        requestKey: String?,
        expectedRequestKey: String? = null,
        requestJob: Job? = null,
    ) {
        ownerSlot.read(owner) {
            if (requestJob == null || expectedRequestKey != null &&
                isCurrentMetaDetailsLoad(activeRequestKey, expectedRequestKey, activeLoadJob, requestJob)) {
                activeRequestKey = requestKey
            }
        }
    }

    fun load(
        type: String,
        id: String,
        preferredMetaProviderKey: String? = null,
        catalogMetaProviderKey: String? = null,
    ) {
        val owner = currentOwner() ?: return
        log.d { "load() called — type=$type id=$id" }
        InAppLogger.info("Metadata/MetaDetailsRepository", "Loading meta type=$type id=$id")
        val requestKey = metaDetailsRequestKey(type, id, preferredMetaProviderKey, catalogMetaProviderKey)
        // The visible request may finish after an explicit cache clear, but its
        // old metadata must never become shared data in the new cache lifetime.
        val cacheWrite = captureCacheWriter(owner) ?: return
        ServerItemRef.parse(id)?.let { ref ->
            loadServerMeta(owner, requestKey, ref, cacheWrite)
            return
        }
        val currentState = ownerSlot.read(owner) { _uiState.value } ?: return
        val mdbListSettings = MdbListSettingsRepository.snapshot()
        val metaScreenSettingsFingerprint = buildMetaScreenSettingsFingerprint(mdbListSettings)
        val sameRequestAndSettings = activeRequestKey == requestKey &&
            activeSettingsFingerprint == metaScreenSettingsFingerprint
        val cachedEntryForRequest = ownerSlot.read(owner) { cachedMetaByRequestKey[requestKey] }
        val shouldEnrichCachedMetaForScreen = cachedEntryForRequest?.let { cachedEntry ->
            val hasCurrentEnrichment = cachedEntry.metaScreenMeta != null &&
                cachedEntry.metaScreenSettingsFingerprint == metaScreenSettingsFingerprint &&
                hasCurrentAddonRelatedSource(cachedEntry.metaScreenMeta)
            !hasCurrentEnrichment &&
                shouldEnrichForMetaScreen(cachedEntry.baseMeta, id, mdbListSettings)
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
                    (currentState.isLoading && sameRequestAndSettings) ||
                    (sameRequestAndSettings && isSameActiveMetaDetailsLoad(activeRequestKey, requestKey, activeLoadJob))
                ) return

                val cachedDisplayMeta = cachedEntry.metaScreenMeta
                    ?.takeIf { cachedEntry.metaScreenSettingsFingerprint == metaScreenSettingsFingerprint && hasCurrentAddonRelatedSource(it) }
                    ?: cachedEntry.baseMeta
                publishState(owner, MetaDetailsUiState(meta = cachedDisplayMeta.withUnreleasedFilter()))

                launchActiveLoad(owner, requestKey, metaScreenSettingsFingerprint) { requestJob ->
                    val metaLookupId = resolveMetaLookupId(itemId = id, itemType = type)
                    if (!isCurrentLoad(owner, requestKey, requestJob)) return@launchActiveLoad
                    val manifests = findReadyMetaManifestCandidates(
                        type = type,
                        originalId = id,
                        resolvedId = metaLookupId,
                        preferredProviderKey = pinnedProviderKey,
                        catalogMetaProviderKey = catalogMetaProviderKey,
                    )
                    if (!isCurrentLoad(owner, requestKey, requestJob)) return@launchActiveLoad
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

                    publishState(owner, MetaDetailsUiState(
                        isLoading = true,
                        meta = cachedDisplayMeta.withUnreleasedFilter(),
                    ), requestKey, requestJob)
                    val refreshedMeta = withContext(Dispatchers.Default) {
                        runCatchingUnlessCancelled {
                            fetchFirstAvailableMeta(
                                manifests,
                                type,
                                tmdbEnrichmentFallbackItemId(id, metaLookupId),
                                isCurrent = { isCurrentLoad(owner, requestKey, requestJob) },
                            )
                        }.getOrNull()
                    }
                    if (!isCurrentLoad(owner, requestKey, requestJob)) return@launchActiveLoad

                    if (refreshedMeta == null) {
                        val attemptState = PreferredProviderRefreshState(
                            providerKey = pinnedProviderKey,
                            attemptedAtEpochMs = WatchedClock.nowEpochMs(),
                        )
                        cacheWrite(requestKey, cachedEntry.copy(
                            preferredProviderRefresh = attemptState,
                        ))
                        InAppLogger.warn(
                            "Metadata/MetaDetailsRepository",
                            "Preferred metadata refresh failed provider=$pinnedProviderKey type=$type id=$id; retaining cached source=${cachedEntry.source}",
                        )
                        publishState(owner, MetaDetailsUiState(meta = cachedDisplayMeta.withUnreleasedFilter()), requestKey, requestJob)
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
                        owner = owner,
                        requestKey = requestKey,
                        meta = refreshedMetaWithEpisodes.meta,
                        source = refreshedMetaWithEpisodes.source,
                        preferredProviderRefresh = preferredRefreshState,
                        fallbackItemId = metaLookupId,
                        fallbackItemType = type,
                        mdbListSettings = mdbListSettings,
                        metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                        requestJob = requestJob,
                        cacheWrite = cacheWrite,
                    )
                }
                return
            }
        }

        cachedEntryForRequest?.let { cachedEntry ->
            cachedEntry.metaScreenMeta
                ?.takeIf { cachedEntry.metaScreenSettingsFingerprint == metaScreenSettingsFingerprint && hasCurrentAddonRelatedSource(it) }
                ?.let { cachedMeta ->
                    InAppLogger.debug("Metadata/MetaDetailsRepository", "Using cached enriched meta type=$type id=$id")
                    cancelActiveLoad(owner)
                    setActiveRequest(owner, requestKey)
                    publishState(owner, MetaDetailsUiState(meta = cachedMeta.withUnreleasedFilter()))
                    return
                }

            val cachedBaseMeta = cachedEntry.baseMeta
            if (!shouldEnrichCachedMetaForScreen) {
                InAppLogger.debug("Metadata/MetaDetailsRepository", "Using cached base meta type=$type id=$id")
                cancelActiveLoad(owner)
                setActiveRequest(owner, requestKey)
                publishState(owner, MetaDetailsUiState(meta = cachedBaseMeta.withUnreleasedFilter()))
                return
            }

            if (currentState.isLoading && sameRequestAndSettings) {
                log.d { "Meta screen enrichment already in flight — type=$type id=$id" }
                InAppLogger.debug("Metadata/MetaDetailsRepository", "Meta enrichment already in flight type=$type id=$id")
                return
            }

            publishState(owner, MetaDetailsUiState(
                isLoading = true,
                meta = cachedBaseMeta.withUnreleasedFilter(),
            ))

            launchActiveLoad(owner, requestKey, metaScreenSettingsFingerprint) { requestJob ->
                val enrichedMeta = withContext(Dispatchers.Default) {
                    enrichForMetaScreen(
                        owner = owner,
                        meta = cachedBaseMeta,
                        fallbackItemId = id,
                        fallbackItemType = type,
                        settings = mdbListSettings,
                        requestKey = requestKey,
                        requestJob = requestJob,
                    )
                }
                if (!isCurrentLoad(owner, requestKey, requestJob)) return@launchActiveLoad
                cacheWrite(
                    requestKey,
                    (ownerSlot.read(owner) { cachedMetaByRequestKey[requestKey] } ?: cachedEntry).copy(
                        metaScreenMeta = enrichedMeta,
                        metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                    ),
                )
                val displayMeta = enrichedMeta.withUnreleasedFilter()
                if (!isCurrentLoad(owner, requestKey, requestJob)) return@launchActiveLoad
                publishState(owner, MetaDetailsUiState(meta = displayMeta), requestKey, requestJob)
            }
            return
        }

        val savedOfflineMeta = ownerSlot.read(owner) { OfflineMetadataRepository.getSavedMetaDetails(id) }
            ?.takeIf { isMetaForRequestedItem(it, type, id) }
        val isOffline = NetworkStatusRepository.uiState.value.isOfflineLike

        if (isOffline && publishSavedOfflineMeta(owner, savedOfflineMeta, type, id, requestKey, "Offline", cacheWrite)) return
        if (savedOfflineMeta != null) {
            if (currentState.meta?.type != type || currentState.meta.id != id) {
                log.d { "Using saved download metadata while refreshing for type=$type id=$id" }
                publishState(owner, MetaDetailsUiState(
                    isLoading = true,
                    meta = savedOfflineMeta.withUnreleasedFilter(),
                ))
            }
        }

        if (activeRequestKey == requestKey && currentState.meta?.type == type && currentState.meta.id == id && !currentState.isLoading) {
            log.d { "Skipping reload for cached meta — type=$type id=$id" }
            InAppLogger.debug("Metadata/MetaDetailsRepository", "Skipping reload for current meta type=$type id=$id")
            cancelActiveLoad(owner)
            setActiveRequest(owner, requestKey)
            return
        }

        if (currentState.isLoading && sameRequestAndSettings) {
            log.d { "Request already in flight — type=$type id=$id" }
            InAppLogger.debug("Metadata/MetaDetailsRepository", "Request already in flight type=$type id=$id")
            return
        }

        if (savedOfflineMeta == null) {
            publishState(owner, MetaDetailsUiState(isLoading = true))
        }

        launchActiveLoad(owner, requestKey, metaScreenSettingsFingerprint) { requestJob ->
            var metaLookupId = resolveMetaLookupId(itemId = id, itemType = type)
            if (!isCurrentLoad(owner, requestKey, requestJob)) return@launchActiveLoad
            var manifests = findReadyMetaManifestCandidates(
                type = type,
                originalId = id,
                resolvedId = metaLookupId,
                preferredProviderKey = preferredMetaProviderKey,
                catalogMetaProviderKey = catalogMetaProviderKey,
            )
            if (!isCurrentLoad(owner, requestKey, requestJob)) return@launchActiveLoad
            // Keep direct providers on the fast path. Only bridge a TMDB-only catalogue
            // when no installed metadata provider can handle its native identifier.
            if (manifests.isEmpty() && metaLookupId == id && savedOfflineMeta == null) {
                val mapped = OpenMetadata.resolveTitle(type, id, owner) {
                    isCurrentLoad(owner, requestKey, requestJob)
                }
                if (!isCurrentLoad(owner, requestKey, requestJob)) return@launchActiveLoad
                if (mapped != null) {
                    metaLookupId = mapped
                    manifests = findReadyMetaManifestCandidates(
                        type, id, mapped, preferredMetaProviderKey, catalogMetaProviderKey,
                    )
                    if (!isCurrentLoad(owner, requestKey, requestJob)) return@launchActiveLoad
                }
            }
            InAppLogger.info("Metadata/MetaDetailsRepository", "Resolved meta lookup id=$metaLookupId manifests=${manifests.size} originalId=$id")
            var attemptedPreferredProviderKey = preferredMetaProviderKey
                ?.trim()
                ?.takeIf { preferredKey -> manifests.any { it.manifest.voiceSearchProviderKey() == preferredKey } }

            if (manifests.isEmpty()) {
                val tmdbMeta = tryFetchTmdbFallbackMeta(type = type, id = id)
                if (!isCurrentLoad(owner, requestKey, requestJob)) return@launchActiveLoad
                if (tmdbMeta != null) {
                    publishLoadedMeta(
                        owner = owner,
                        requestKey = requestKey,
                        meta = tmdbMeta,
                        source = MetaDetailsSource.Tmdb,
                        fallbackItemId = id,
                        fallbackItemType = type,
                        mdbListSettings = mdbListSettings,
                        metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                        requestJob = requestJob,
                        cacheWrite = cacheWrite,
                    )
                    return@launchActiveLoad
                }

                if (publishSavedOfflineMeta(owner, savedOfflineMeta, type, id, requestKey, "No addon or TMDB meta", cacheWrite, requestJob = requestJob)) return@launchActiveLoad

                log.w { "No addon provides meta for type=$type id=$id" }
                InAppLogger.warn("Metadata/MetaDetailsRepository", "No addon provides meta type=$type id=$id lookup=$metaLookupId")
                val message = getString(Res.string.details_no_addon_meta)
                if (!isCurrentLoad(owner, requestKey, requestJob)) return@launchActiveLoad
                publishState(owner, MetaDetailsUiState(errorMessage = message), requestKey, requestJob)
                setActiveRequest(owner, null, requestKey, requestJob)
                return@launchActiveLoad
            }

            suspend fun fetchCandidates(
                candidates: List<MetaDetailsManifestCandidate>,
                resolvedId: String,
            ): FetchedMetaDetails? = withContext(Dispatchers.Default) {
                if (!isCurrentLoad(owner, requestKey, requestJob)) return@withContext null
                fetchFirstAvailableMeta(
                    candidates,
                    type,
                    tmdbEnrichmentFallbackItemId(id, resolvedId),
                    isCurrent = { isCurrentLoad(owner, requestKey, requestJob) },
                ) { provisionalMeta ->
                    withContext(Dispatchers.Main) {
                        if (isCurrentLoad(owner, requestKey, requestJob)) {
                            publishState(owner, MetaDetailsUiState(
                                isLoading = true,
                                meta = provisionalMeta.withUnreleasedFilter(),
                            ), requestKey, requestJob)
                        }
                    }
                }
            }
            var result = fetchCandidates(manifests, metaLookupId)
            if (!isCurrentLoad(owner, requestKey, requestJob)) return@launchActiveLoad
            if (result == null) {
                val recovered = recoverFailedNativeMeta(
                    originalId = id,
                    lookupId = metaLookupId,
                    savedOffline = savedOfflineMeta != null,
                    attempted = manifests,
                    isCurrent = { isCurrentLoad(owner, requestKey, requestJob) },
                    resolve = {
                        OpenMetadata.resolveTitle(type, id, owner) {
                            isCurrentLoad(owner, requestKey, requestJob)
                        }
                    },
                    find = { mapped ->
                        findReadyMetaManifestCandidates(
                            type, id, mapped, preferredMetaProviderKey, catalogMetaProviderKey,
                        )
                    },
                    fetch = { candidates, mapped -> fetchCandidates(candidates, mapped) },
                )
                if (!isCurrentLoad(owner, requestKey, requestJob)) return@launchActiveLoad
                if (recovered != null) {
                    metaLookupId = recovered.resolvedId
                    result = recovered.result
                    if (attemptedPreferredProviderKey == null) {
                        attemptedPreferredProviderKey = preferredMetaProviderKey
                            ?.trim()
                            ?.takeIf { key -> recovered.candidates.any { it.manifest.voiceSearchProviderKey() == key } }
                    }
                }
            }
            if (result != null) {
                val preferredRefreshState = attemptedPreferredProviderKey
                    ?.takeIf { it != (result.source as? MetaDetailsSource.Addon)?.providerKey }
                    ?.let { PreferredProviderRefreshState(it, WatchedClock.nowEpochMs()) }
                publishLoadedMeta(
                    owner = owner,
                    requestKey = requestKey,
                    meta = result.meta,
                    source = result.source,
                    preferredProviderRefresh = preferredRefreshState,
                    fallbackItemId = metaLookupId,
                    fallbackItemType = type,
                    mdbListSettings = mdbListSettings,
                    metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                    requestJob = requestJob,
                    cacheWrite = cacheWrite,
                )
                return@launchActiveLoad
            }

            val tmdbMeta = tryFetchTmdbFallbackMeta(type = type, id = id)
            if (!isCurrentLoad(owner, requestKey, requestJob)) return@launchActiveLoad
            if (tmdbMeta != null) {
                val preferredRefreshState = attemptedPreferredProviderKey?.let {
                    PreferredProviderRefreshState(it, WatchedClock.nowEpochMs())
                }
                publishLoadedMeta(
                    owner = owner,
                    requestKey = requestKey,
                    meta = tmdbMeta,
                    source = MetaDetailsSource.Tmdb,
                    preferredProviderRefresh = preferredRefreshState,
                    fallbackItemId = id,
                    fallbackItemType = type,
                    mdbListSettings = mdbListSettings,
                    metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                    requestJob = requestJob,
                    cacheWrite = cacheWrite,
                )
                return@launchActiveLoad
            }

            val preferredRefreshState = attemptedPreferredProviderKey?.let {
                PreferredProviderRefreshState(it, WatchedClock.nowEpochMs())
            }
            if (
                publishSavedOfflineMeta(
                    owner = owner,
                    savedMeta = savedOfflineMeta,
                    type = type,
                    id = id,
                    requestKey = requestKey,
                    reason = "Failed to load meta from all providers",
                    cacheWrite = cacheWrite,
                    preferredProviderRefresh = preferredRefreshState,
                    requestJob = requestJob,
                )
            ) return@launchActiveLoad

            InAppLogger.error("Metadata/MetaDetailsRepository", "Failed to load meta from all providers type=$type id=$id lookup=$metaLookupId")
            val message = getString(Res.string.details_load_failed_all_addons)
            if (!isCurrentLoad(owner, requestKey, requestJob)) return@launchActiveLoad
            publishState(owner, MetaDetailsUiState(errorMessage = message), requestKey, requestJob)
            setActiveRequest(owner, null, requestKey, requestJob)
        }
    }

    /** Publishes saved offline details as the final metadata fallback. */
    private fun publishSavedOfflineMeta(
        owner: MetadataAccessOwner,
        savedMeta: MetaDetails?,
        type: String,
        id: String,
        requestKey: String,
        reason: String,
        cacheWrite: (String, CachedMetaEntry) -> Boolean,
        preferredProviderRefresh: PreferredProviderRefreshState? = null,
        requestJob: Job? = null,
    ): Boolean {
        val matchingSavedMeta = savedMeta?.takeIf { isMetaForRequestedItem(it, type, id) } ?: return false
        log.i { "$reason, using saved download metadata type=$type id=$id" }
        cacheWrite(requestKey, CachedMetaEntry(
            baseMeta = matchingSavedMeta,
            source = MetaDetailsSource.Offline,
            preferredProviderRefresh = preferredProviderRefresh,
        ))
        publishState(owner, MetaDetailsUiState(meta = matchingSavedMeta.withUnreleasedFilter()), requestKey, requestJob)
        setActiveRequest(owner, requestKey, requestKey, requestJob)
        return true
    }

    fun peek(
        type: String,
        id: String,
        preferredMetaProviderKey: String? = null,
        catalogMetaProviderKey: String? = null,
    ): MetaDetails? = peekMetadata(type, id, preferredMetaProviderKey, catalogMetaProviderKey, requiredOwner = null)

    internal fun peekForOwner(type: String, id: String, requiredOwner: MetadataAccessOwner): MetaDetails? =
        peekMetadata(type, id, preferredMetaProviderKey = null, catalogMetaProviderKey = null, requiredOwner = requiredOwner)

    private fun peekMetadata(
        type: String,
        id: String,
        preferredMetaProviderKey: String?,
        catalogMetaProviderKey: String?,
        requiredOwner: MetadataAccessOwner?,
    ): MetaDetails? {
        val owner = requestOwner(requiredOwner) ?: return null
        val requestKey = metaDetailsRequestKey(type, id, preferredMetaProviderKey, catalogMetaProviderKey)
        ownerSlot.read(owner) {
            _uiState.value.meta?.takeIf {
                activeRequestKey == requestKey && it.type == type && it.id == id
            }
        }?.let {
            val safe = it.withCurrentAddonRelated()
            return ownerSlot.read(owner) { safe }
        }
        val result = peekCachedMetadata(owner, requestKey) ?: peekSavedMetadata(owner, type, id)
        return ownerSlot.read(owner) { result }
    }

    /** This cannot admit or refresh a provider; only validate the current installed snapshot. */
    private fun hasCurrentAddonRelatedSource(meta: MetaDetails): Boolean {
        if (meta.moreLikeThisSource != MoreLikeThisSource.ADDON) return true
        if (!AddonRelatedMetadata.allowed()) return false
        val source = meta.moreLikeThis.firstOrNull()?.catalogMetaProviderKey ?: return false
        val seed = meta.addonRelatedSeed ?: return false
        val lease = AddonRepository.captureSimilarCatalogLease(meta.type, seed) ?: return false
        return lease.manifest.voiceSearchProviderKey() == source && lease.isCurrent() && AddonRelatedMetadata.allowed()
    }

    private fun MetaDetails.withCurrentAddonRelated(): MetaDetails =
        withAddonRelatedPermission(hasCurrentAddonRelatedSource(this))

    private fun MetaDetailsUiState.withCurrentAddonRelated(): MetaDetailsUiState {
        val current = meta ?: return this
        val safe = current.withCurrentAddonRelated()
        return if (safe === current) this else copy(meta = safe)
    }

    /** A related-card action must still belong to the exact visible route and installed source. */
    internal fun isCurrentAddonRecommendation(
        meta: MetaDetails,
        type: String,
        id: String,
        preferredMetaProviderKey: String?,
        catalogMetaProviderKey: String?,
    ): Boolean {
        if (meta.moreLikeThisSource != MoreLikeThisSource.ADDON) return false
        val owner = ownerSlot.currentIfValid() ?: return false
        val requestKey = metaDetailsRequestKey(type, id, preferredMetaProviderKey, catalogMetaProviderKey)
        fun visible(): Boolean = ownerSlot.read(owner) {
            activeRequestKey == requestKey && _uiState.value.meta?.let { current ->
                current.id == meta.id && current.type == meta.type &&
                    current.moreLikeThisSource == MoreLikeThisSource.ADDON && current.addonRelatedSeed == meta.addonRelatedSeed &&
                    current.moreLikeThis == meta.moreLikeThis
            } == true
        } == true
        return visible() && hasCurrentAddonRelatedSource(meta) && visible()
    }

    /** Home's cross-surface cache must not treat a still-visible detail UI as fresh shared metadata. */
    internal fun peekForHomeHero(type: String, id: String, expectedRevision: Long): MetaDetails? {
        val owner = currentOwner() ?: return null
        if (ownerSlot.read(owner) { expectedRevision == metadataRevision.value } != true) return null
        val result = peekCachedMetadata(owner, metaDetailsRequestKey(type, id, null), allowOfflineCached = false)
        return ownerSlot.read(owner) { result.takeIf { expectedRevision == metadataRevision.value } }
    }

    /** Saved offline metadata can be basic download info, not completed provider hydration. */
    internal fun peekOfflineForHomeHero(type: String, id: String, expectedRevision: Long): MetaDetails? {
        val owner = currentOwner() ?: return null
        if (ownerSlot.read(owner) { expectedRevision == metadataRevision.value } != true) return null
        val cachedOffline = ownerSlot.read(owner) {
            cachedMetaByRequestKey[metaDetailsRequestKey(type, id, null)]
                ?.takeIf { it.source == MetaDetailsSource.Offline }
                ?.baseMeta
                ?.takeIf { isMetaForRequestedItem(it, type, id) }
        }?.withUnreleasedFilter()
        val result = cachedOffline ?: peekSavedMetadata(owner, type, id)
        return ownerSlot.read(owner) { result.takeIf { expectedRevision == metadataRevision.value } }
    }

    private fun peekCachedMetadata(
        owner: MetadataAccessOwner,
        requestKey: String,
        allowOfflineCached: Boolean = true,
    ): MetaDetails? {
        val cachedEntry = ownerSlot.read(owner) {
            cachedMetaByRequestKey[requestKey]
                ?.takeIf { allowOfflineCached || it.source != MetaDetailsSource.Offline }
        } ?: return null
        // Settings loading/fingerprint and presentation filtering must run outside
        // the owner locks. Revalidate before returning to the caller.
        val cachedMeta = cachedEntry.metaScreenMeta
            ?.takeIf {
                cachedEntry.metaScreenSettingsFingerprint ==
                    buildMetaScreenSettingsFingerprint(MdbListSettingsRepository.snapshot()) &&
                    hasCurrentAddonRelatedSource(it)
            }
            ?: cachedEntry.baseMeta
        return cachedMeta.withUnreleasedFilter()
    }

    private fun peekSavedMetadata(owner: MetadataAccessOwner, type: String, id: String): MetaDetails? =
        ownerSlot.read(owner) { OfflineMetadataRepository.getSavedMetaDetails(id) }
            ?.takeIf { isMetaForRequestedItem(it, type, id) }
            ?.withUnreleasedFilter()

    suspend fun withPreferredMoreLikeThis(
        meta: MetaDetails,
        fallbackItemId: String,
        fallbackItemType: String,
    ): MetaDetails {
        val owner = currentOwner() ?: throw CancellationException("Metadata owner changed")
        val safeMeta = meta.withCurrentAddonRelated()
        val result = if (safeMeta.moreLikeThisSource == MoreLikeThisSource.SIMKL || safeMeta.moreLikeThisSource == MoreLikeThisSource.TRAKT ||
            safeMeta.moreLikeThisSource == MoreLikeThisSource.ADDON) {
            safeMeta
        } else {
            withContext(Dispatchers.Default) {
                applyMoreLikeThisSource(
                    meta = safeMeta,
                    fallbackItemId = fallbackItemId,
                    fallbackItemType = fallbackItemType,
                )
            }.withUnreleasedFilter()
        }
        currentCoroutineContext().ensureActive()
        val safeResult = result.withCurrentAddonRelated()
        return ownerSlot.read(owner) { safeResult } ?: throw CancellationException("Metadata owner changed")
    }

    fun clearCachedMetadata() {
        OpenMetadata.clearResponses()
        ownerSlot.synchronizedState {
            cachedMetaByRequestKey.clear()
            _metadataRevision.update { it + 1L }
        }
    }

    /** Retains only the metadata associated with the currently displayed detail request. */
    fun trimCachedMetadata() {
        OpenMetadata.clearResponses()
        ownerSlot.synchronizedState { cachedMetaByRequestKey.retainOnly(activeRequestKey) }
    }

    fun clear() {
        OpenMetadata.clearResponses()
        // An explicit metadata/settings clear does not revoke a still-ready profile.
        // The account/profile lease independently rejects old-owner work during reset.
        val oldJob = ownerSlot.synchronizedState { resetOwnerState() }
        oldJob?.cancel()
    }

    suspend fun fetch(
        type: String,
        id: String,
        cacheResult: Boolean = true,
        useCache: Boolean = true,
    ): MetaDetails? = fetchMetadata(type, id, cacheResult, useCache, AddonMetaPurpose.Display)

    internal suspend fun fetchForOwner(type: String, id: String, requiredOwner: MetadataAccessOwner): MetaDetails? {
        val owner = requestOwner(requiredOwner) ?: return null
        return fetchMetadata(type, id, cacheResult = true, useCache = true,
            purpose = AddonMetaPurpose.Display, requiredOwner = owner)
    }

    /** Existing trailer lookup, bound to the exact already-admitted UI owner; no replacement capture. */
    internal suspend fun fetchForHomeTrailerSession(type: String, id: String, expectedEpoch: Long): MetaDetails? {
        val captured = ownerSlot.currentIfValidWhen {
            val availability = ownerAvailabilityState.value
            availability.ready && availability.epoch == expectedEpoch
        } ?: return null
        return fetchMetadata(type, id, cacheResult = true, useCache = true,
            purpose = AddonMetaPurpose.Display, requiredOwner = captured)
    }

    /** Hero hydration must use its already-admitted revision, never a replacement owner. */
    internal suspend fun fetchForHomeHero(type: String, id: String, expectedRevision: Long): MetaDetails? {
        val captured = ownerSlot.currentIfValidWhen { metadataRevision.value == expectedRevision } ?: return null
        // Still reuse online details, never a basic cached offline fallback.
        return fetchMetadata(type, id, cacheResult = true, useCache = true,
            purpose = AddonMetaPurpose.Display, allowOfflineCached = false, requiredOwner = captured)
    }

    // Use a full cached result when present. A badge lookup must never populate the
    // display cache with a response that has skipped presentation enrichment.
    internal suspend fun fetchForWatchedBadge(id: String): MetaDetails? = fetchMetadata(
        type = "series",
        id = id,
        cacheResult = false,
        useCache = true,
        purpose = AddonMetaPurpose.WatchedBadge,
    )

    private suspend fun fetchMetadata(
        type: String,
        id: String,
        cacheResult: Boolean,
        useCache: Boolean,
        purpose: AddonMetaPurpose,
        allowOfflineCached: Boolean = true,
        requiredOwner: MetadataAccessOwner? = null,
    ): MetaDetails? {
        val owner = requiredOwner ?: currentOwner() ?: return null
        if (requiredOwner != null && ownerSlot.read(requiredOwner) { true } != true) return null
        val requestKey = "$type:$id"
        // Explicit cache clears may preserve a visible same-owner request, but
        // a revoked owner's result must never return or repopulate shared data.
        val cacheWrite = if (cacheResult) captureCacheWriter(owner) else null
        if (cacheResult && cacheWrite == null) return null
        if (useCache) {
            ownerSlot.read(owner) {
                cachedMetaByRequestKey[requestKey]
                    ?.takeIf { allowOfflineCached || it.source != MetaDetailsSource.Offline }
                    ?.baseMeta
            }?.let { return it }
        }
        if (!owner.isCurrent()) return null
        ServerItemRef.parse(id)?.let { ref ->
            val meta = runCatching { ServerCatalog.details(ref).meta }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull() ?: return null
            cacheWrite?.invoke(requestKey, CachedMetaEntry(baseMeta = meta, source = MetaDetailsSource.Server))
            currentCoroutineContext().ensureActive()
            return ownerSlot.read(owner) { meta }
        }

        val metaLookupId = resolveMetaLookupId(itemId = id, itemType = type)
        if (!owner.isCurrent()) return null
        val manifests = findReadyMetaManifestCandidates(
            type = type,
            originalId = id,
            resolvedId = metaLookupId,
            preferredProviderKey = null,
        )
        if (!owner.isCurrent()) return null

        val resolved = resolveMetaFromManifests(type, manifests) { candidate ->
            if (!owner.isCurrent()) return@resolveMetaFromManifests null
            withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                val base = fetchAddonMeta(candidate.manifest, type, candidate.requestedId)
                    ?: return@withTimeoutOrNull null
                if (!owner.isCurrent()) return@withTimeoutOrNull null
                purpose.select(base) { meta ->
                    enrichFetchedMeta(candidate.manifest, meta, metaLookupId, includeMdbList = false)
                }
            }
        }
        if (resolved != null) {
            cacheWrite?.invoke(
                requestKey,
                CachedMetaEntry(
                    baseMeta = resolved.meta,
                    source = MetaDetailsSource.Addon(resolved.manifest.manifest.voiceSearchProviderKey()),
                ),
            )
            currentCoroutineContext().ensureActive()
            return ownerSlot.read(owner) { resolved.meta }
        }
        if (!owner.isCurrent()) return null

        val result = tryFetchTmdbFallbackMeta(type = type, id = id) ?: return null
        cacheWrite?.invoke(requestKey, CachedMetaEntry(baseMeta = result, source = MetaDetailsSource.Tmdb))
        currentCoroutineContext().ensureActive()
        return ownerSlot.read(owner) { result }
    }

    private val backgroundBackoffUntilByHost = mutableMapOf<String, Long>()

    internal suspend fun fetchLightweight(type: String, id: String): MetaLookupOutcome =
        fetchLightweightMetadata(type, id, requiredOwner = null)

    internal suspend fun fetchLightweightForOwner(type: String, id: String, requiredOwner: MetadataAccessOwner): MetaLookupOutcome =
        fetchLightweightMetadata(type, id, requiredOwner)

    private suspend fun fetchLightweightMetadata(type: String, id: String, requiredOwner: MetadataAccessOwner?): MetaLookupOutcome {
        val owner = requestOwner(requiredOwner) ?: return MetaLookupOutcome.Unavailable
        if (!owner.isCurrent()) return MetaLookupOutcome.Unavailable
        val metaLookupId = resolveMetaLookupId(itemId = id, itemType = type)
        if (!owner.isCurrent()) return MetaLookupOutcome.Unavailable
        val manifests = findReadyMetaManifestCandidates(
            type = type,
            originalId = id,
            resolvedId = metaLookupId,
            preferredProviderKey = null,
        )
        if (!owner.isCurrent()) return MetaLookupOutcome.Unavailable
        if (manifests.isEmpty()) {
            val result = tryFetchTmdbFallbackMeta(type = type, id = id)
                ?.let { meta -> MetaLookupOutcome.Loaded(meta) }
                ?: MetaLookupOutcome.Unavailable
            currentCoroutineContext().ensureActive()
            return ownerSlot.read(owner) { result } ?: MetaLookupOutcome.Unavailable
        }

        var throttledUntil: Long? = null
        for (candidate in manifests) {
            if (!owner.isCurrent()) return MetaLookupOutcome.Unavailable
            val manifest = candidate.manifest
            val requestId = candidate.requestedId
            val host = manifest.transportUrl.addonHost()
            val now = WatchedClock.nowEpochMs()
            val blockedUntil = ownerSlot.read(owner) { backgroundBackoffUntilByHost[host] }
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
                log.w { lightweightMetaFailureDiagnostic(LightweightMetaFailure.Request, type, error) }
                null
            }
            if (!owner.isCurrent()) return MetaLookupOutcome.Unavailable
            if (response == null) continue

            if (response.status == 429 || response.status == 503) {
                val until = now + response.retryAfterMs()
                ownerSlot.read(owner) { backgroundBackoffUntilByHost[host] = until }
                InAppLogger.warn(
                    "Metadata/AddonFetch",
                    lightweightMetaThrottleDiagnostic(response.status, until - now),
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
                log.w { lightweightMetaFailureDiagnostic(LightweightMetaFailure.Parse, type, error) }
                null
            }
            if (meta != null) {
                if (isMetaForRequestedItem(meta, type, requestId)) {
                    currentCoroutineContext().ensureActive()
                    return ownerSlot.read(owner) { MetaLookupOutcome.Loaded(meta) } ?: MetaLookupOutcome.Unavailable
                }
                val mismatch = lightweightMetaMismatchDiagnostic(type, meta.type)
                log.w { mismatch }
                InAppLogger.warn("Metadata/AddonFetch", mismatch)
            }
        }

        return ownerSlot.read(owner) {
            throttledUntil?.let { until -> MetaLookupOutcome.Throttled(until) } ?: MetaLookupOutcome.Failed
        } ?: MetaLookupOutcome.Unavailable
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

    private fun loadServerMeta(
        owner: MetadataAccessOwner,
        requestKey: String, ref: ServerItemRef, cacheWrite: (String, CachedMetaEntry) -> Boolean,
    ) {
        if (_uiState.value.isLoading && activeRequestKey == requestKey) return
        publishState(owner, MetaDetailsUiState(
            isLoading = true,
            meta = ownerSlot.read(owner) { cachedMetaByRequestKey[requestKey]?.baseMeta },
        ))
        launchActiveLoad(owner, requestKey) { requestJob ->
            val result = runCatching { ServerCatalog.details(ref) }
            if (!isCurrentLoad(owner, requestKey, requestJob)) return@launchActiveLoad
            result.fold(
                onSuccess = { details ->
                    if (!isCurrentLoad(owner, requestKey, requestJob)) return@fold
                    val meta = details.meta
                    if (!commitActiveLoad(owner, requestKey, requestJob) { ServerUserStateProjection.apply(details) }) return@fold
                    cacheWrite(requestKey, CachedMetaEntry(
                        baseMeta = meta,
                        source = MetaDetailsSource.Server,
                    ))
                    if (!commitActiveLoad(owner, requestKey, requestJob) { OfflineMetadataRepository.onMetaLoaded(meta) }) return@fold
                    publishState(owner, MetaDetailsUiState(meta = meta), requestKey, requestJob)
                },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    if (!isCurrentLoad(owner, requestKey, requestJob)) return@fold
                    log.w { "Server details failed: ${error.serverFailure()}" }
                    val cached = ownerSlot.read(owner) { cachedMetaByRequestKey[requestKey]?.baseMeta }
                    val errorMessage = if (cached == null) getString(error.serverFailure().message()) else null
                    if (!isCurrentLoad(owner, requestKey, requestJob)) return@fold
                    publishState(owner, MetaDetailsUiState(
                        meta = cached,
                        errorMessage = errorMessage,
                    ), requestKey, requestJob)
                    if (cached == null) setActiveRequest(owner, null, requestKey, requestJob)
                },
            )
        }
    }

    private fun launchActiveLoad(
        owner: MetadataAccessOwner,
        requestKey: String,
        settingsFingerprint: String? = null,
        block: suspend (Job) -> Unit,
    ) {
        var oldJob: Job? = null
        val job = ownerSlot.read(owner) {
            oldJob = detachActiveLoad()
            activeRequestKey = requestKey
            activeSettingsFingerprint = settingsFingerprint
            scope.launch(start = CoroutineStart.LAZY) {
                val requestJob = currentCoroutineContext()[Job] ?: return@launch
                if (isCurrentLoad(owner, requestKey, requestJob)) block(requestJob)
            }.also { activeLoadJob = it }
        }
        oldJob?.cancel()
        job?.start()
    }

    private fun detachActiveLoad(): Job? {
        val previousJob = activeLoadJob
        activeLoadJob = null
        activeSettingsFingerprint = null
        return previousJob
    }

    private fun cancelActiveLoad(owner: MetadataAccessOwner) {
        ownerSlot.read(owner) { detachActiveLoad() }?.cancel()
    }

    private fun commitActiveLoad(
        owner: MetadataAccessOwner,
        requestKey: String,
        requestJob: Job,
        action: () -> Unit,
    ): Boolean = ownerSlot.readLease(
        owner = owner,
        check = { isCurrentMetaDetailsLoad(activeRequestKey, requestKey, activeLoadJob, requestJob) },
    ) { action(); true } == true

    private fun isCurrentLoad(owner: MetadataAccessOwner, requestKey: String, requestJob: Job): Boolean =
        ownerSlot.read(owner) { isCurrentMetaDetailsLoad(activeRequestKey, requestKey, activeLoadJob, requestJob) } == true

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
        isCurrent: () -> Boolean,
        onProvisionalMeta: suspend (MetaDetails) -> Unit = {},
    ): FetchedMetaDetails? = coroutineScope {
        if (!isCurrent()) return@coroutineScope null
        TmdbSettingsRepository.ensureLoaded()
        val tmdbWarmup = async {
            if (!isCurrent()) return@async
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
                    if (!isCurrent()) return@withTimeoutOrNull null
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
        val selected = resolved?.takeIf { isCurrent() } ?: run {
            tmdbWarmup.cancel()
            return@coroutineScope null
        }
        val manifest = manifests[selected.manifest].manifest
        val enriched = enrichFetchedMeta(
            manifest,
            selected.meta,
            enrichmentItemId,
            includeMdbList = false,
            tmdbWarmup = tmdbWarmup,
            isCurrent = isCurrent,
        )
        tmdbWarmup.cancel()
        if (!isCurrent()) return@coroutineScope null
        FetchedMetaDetails(
            meta = enriched,
            source = MetaDetailsSource.Addon(manifest.voiceSearchProviderKey()),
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
        val diagnosticType = addonMetaDiagnosticType(type)

        return try {
            val requestMessage = "Fetching addon meta type=$diagnosticType"
            log.d { requestMessage }
            InAppLogger.info("Metadata/AddonFetch", requestMessage)
            val payload = fetchAddonResponseText(url)
            val responseMessage = "Addon meta response type=$diagnosticType length=${payload.length}"
            log.d { responseMessage }
            InAppLogger.debug("Metadata/AddonFetch", responseMessage)
            val parsedMeta = withContext(Dispatchers.Default) { MetaDetailsParser.parse(payload) }
            if (!isMetaForRequestedItem(parsedMeta, type, id)) {
                val mismatchMessage = "Rejected mismatched addon meta type=$diagnosticType " +
                    "received=${addonMetaDiagnosticType(parsedMeta.type)}"
                log.w { mismatchMessage }
                InAppLogger.warn("Metadata/AddonFetch", mismatchMessage)
                null
            } else {
                parsedMeta
            }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            val errorMessage = "Addon meta request failed type=$diagnosticType category=${addonMetaDiagnosticError(e)}"
            log.e { errorMessage }
            InAppLogger.warn("Metadata/AddonFetch", errorMessage)
            null
        }
    }

    private suspend fun enrichFetchedMeta(
        manifest: AddonManifest,
        result: MetaDetails,
        id: String,
        includeMdbList: Boolean,
        tmdbWarmup: Deferred<*>? = null,
        isCurrent: () -> Boolean = { true },
    ): MetaDetails {
        if (!isCurrent()) return result
        TmdbSettingsRepository.ensureLoaded()
        val tmdbEnriched = runCatching {
            withTimeoutOrNull(TMDB_ENRICH_TIMEOUT_MS) {
                tmdbWarmup?.await()
                if (!isCurrent()) return@withTimeoutOrNull result
                TmdbMetadataService.enrichMeta(
                    meta = result,
                    fallbackItemId = id,
                    settings = TmdbSettingsRepository.snapshot(),
                )
            }
        }.onFailure { if (it is CancellationException) throw it }.getOrNull() ?: result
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
        owner: MetadataAccessOwner,
        requestKey: String,
        meta: MetaDetails,
        source: MetaDetailsSource,
        preferredProviderRefresh: PreferredProviderRefreshState? = null,
        fallbackItemId: String,
        fallbackItemType: String,
        mdbListSettings: com.nuvio.app.features.mdblist.MdbListSettings,
        metaScreenSettingsFingerprint: String,
        requestJob: Job,
        cacheWrite: (String, CachedMetaEntry) -> Boolean,
    ) {
        if (!isCurrentLoad(owner, requestKey, requestJob)) return
        val cachedEntry = CachedMetaEntry(
            baseMeta = meta,
            source = source,
            preferredProviderRefresh = preferredProviderRefresh,
        )
        cacheWrite(requestKey, cachedEntry)
        if (!commitActiveLoad(owner, requestKey, requestJob) { OfflineMetadataRepository.onMetaLoaded(meta) }) return

        if (!shouldEnrichForMetaScreen(meta, fallbackItemId, mdbListSettings)) {
            val displayMeta = meta.withUnreleasedFilter()
            if (!isCurrentLoad(owner, requestKey, requestJob)) return
            publishState(owner, MetaDetailsUiState(meta = displayMeta), requestKey, requestJob)
            return
        }

        publishState(owner, MetaDetailsUiState(
            isLoading = true,
            meta = meta.withUnreleasedFilter(),
        ), requestKey, requestJob)
        val enrichedMeta = withContext(Dispatchers.Default) {
            enrichForMetaScreen(
                owner = owner,
                meta = meta,
                fallbackItemId = fallbackItemId,
                fallbackItemType = fallbackItemType,
                settings = mdbListSettings,
                requestKey = requestKey,
                requestJob = requestJob,
            )
        }
        if (!isCurrentLoad(owner, requestKey, requestJob)) return
        cacheWrite(requestKey, cachedEntry.copy(
            metaScreenMeta = enrichedMeta,
            metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
        ))
        val displayMeta = enrichedMeta.withUnreleasedFilter()
        if (!isCurrentLoad(owner, requestKey, requestJob)) return
        publishState(owner, MetaDetailsUiState(meta = displayMeta), requestKey, requestJob)
    }

    private suspend fun enrichForMetaScreen(
        owner: MetadataAccessOwner,
        meta: MetaDetails,
        fallbackItemId: String,
        fallbackItemType: String,
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
        requestKey: String,
        requestJob: Job,
    ): MetaDetails = OpenMetadata.enrich(
        meta = meta,
        requestId = fallbackItemId,
        s = TmdbSettingsRepository.snapshot(),
        owner = owner,
        isCurrentOwner = { isCurrentLoad(owner, requestKey, requestJob) },
        preferred = { enrichPreferredSources(meta, fallbackItemId, fallbackItemType, settings) },
    ) { partial ->
        withContext(Dispatchers.Main) {
            if (isCurrentLoad(owner, requestKey, requestJob)) {
                publishState(owner, MetaDetailsUiState(isLoading = true, meta = partial.withUnreleasedFilter()), requestKey, requestJob)
            }
        }
    }

    private suspend fun enrichPreferredSources(
        meta: MetaDetails,
        fallbackItemId: String,
        fallbackItemType: String,
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
    ): MetaDetails {
        val mdbListEnrichedMeta = withTimeoutOrNull(MDBLIST_ENRICH_TIMEOUT_MS) {
            MdbListMetadataService.enrichMeta(
                meta = meta,
                fallbackItemId = fallbackItemId,
                settings = settings,
            )
        } ?: meta
        val imdbRatedMeta = OmdbEpisodeRatingsService.applyTo(
            meta = mdbListEnrichedMeta,
            fallbackItemId = fallbackItemId,
            settings = TmdbSettingsRepository.snapshot(),
        )
        val enrichedMeta = applyMoreLikeThisSource(
            meta = imdbRatedMeta,
            fallbackItemId = fallbackItemId,
            fallbackItemType = fallbackItemType,
        )

        return enrichedMeta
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
                    moreLikeThisHasMore = false, addonRelatedSeed = null,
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
                    moreLikeThisHasMore = page.hasMore, addonRelatedSeed = null,
                )
            }
        }

        val fallback = meta.withFallbackRelatedSource(
            enabled = tmdbSettings.enabled && tmdbSettings.useMoreLikeThis,
            tmdbPagingAvailable = TmdbSettingsRepository.effectiveApiKey().isNotBlank(),
            traktPagingAvailable = shouldUseTrakt,
        )
        if (fallback.moreLikeThisSource == MoreLikeThisSource.TMDB) {
            InAppLogger.info(
                "Metadata/TMDB",
                "More Like This fallback id=${meta.id} count=${fallback.moreLikeThis.size}",
            )
        }
        return fallback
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
        return shouldApplyMoreLikeThisSource(meta) ||
            OpenMetadata.supports(meta, fallbackItemId, TmdbSettingsRepository.snapshot()) ||
            (meta.moreLikeThis.isEmpty() &&
                AddonRelatedMetadata.hasEligibleSource(meta.type, meta.exactAddonRelatedSeeds(fallbackItemId)))
    }

    private fun shouldApplyMoreLikeThisSource(meta: MetaDetails): Boolean {
        TrackingSettingsRepository.ensureLoaded()
        TraktAuthRepository.ensureLoaded()
        TmdbSettingsRepository.ensureLoaded()

        val trackingSettings = TrackingSettingsRepository.uiState.value
        val isTraktAuthenticated = TraktAuthRepository.uiState.value.mode == TraktConnectionMode.CONNECTED
        val tmdbSettings = TmdbSettingsRepository.snapshot()
        val shouldUseTrakt = shouldUseTraktMoreLikeThis(
            isAuthenticated = isTraktAuthenticated,
            source = trackingSettings.moreLikeThisSource,
        )
        val fallbackEnabled = tmdbSettings.enabled && tmdbSettings.useMoreLikeThis
        return shouldUseSimklMoreLikeThis(trackingSettings.moreLikeThisSource) || shouldUseTrakt ||
            !fallbackEnabled || meta.withFallbackRelatedSource(
                enabled = true,
                tmdbPagingAvailable = TmdbSettingsRepository.effectiveApiKey().isNotBlank(),
                traktPagingAvailable = shouldUseTrakt,
            ) !== meta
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
            append("|tmdb=${tmdbSettings.detailPreferencesKey()}")
            append("|open=${OpenMetadata.enabled(tmdbSettings)}")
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
            moreLikeThisHasMore = base.moreLikeThisHasMore && releasedMoreLikeThis.isNotEmpty(),
            addonRelatedSeed = base.addonRelatedSeed.takeIf { releasedMoreLikeThis.isNotEmpty() },
            collectionItems = base.collectionItems.filterReleasedItems(todayIsoDate),
        )
    }

   
    fun findEmbeddedStreams(videoId: String): List<com.nuvio.app.features.streams.StreamItem> {
        return ownerSlot.readEmbeddedStreams(videoId) { _uiState.value.meta }
    }
}

internal fun MetadataOwnerSlot.readEmbeddedStreams(
    videoId: String,
    meta: () -> MetaDetails?,
): List<com.nuvio.app.features.streams.StreamItem> =
    readCurrent { meta()?.let { findEmbeddedStreamsForMeta(it, videoId) }.orEmpty() }.orEmpty()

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

internal fun TmdbSettings.detailPreferencesKey(): String =
    "$enabled:$language:$titleLanguage:$useMoreLikeThis:$useTrailers:$useArtwork:$useBasicInfo:" +
        "$useDetails:$useCredits:$useProductions:$useNetworks:$useEpisodes:$useSeasonPosters:$useCollections"

