package com.nuvio.app.features.home

import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.catalog.fetchCatalogPage
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.reapplyCustomPosterUrls
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.collection.CollectionSource
import com.nuvio.app.features.collection.TmdbCollectionSourceResolver
import com.nuvio.app.features.collection.catalogRouteKey
import com.nuvio.app.features.collection.findCollectionCatalog
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.features.details.captureMetadataAccessOwner
import com.nuvio.app.features.search.RecentCatalogCollector
import com.nuvio.app.features.search.RECENT_HOME_CATALOG_SECTION_LIMIT
import com.nuvio.app.features.search.RecentCatalogSearchInput
import com.nuvio.app.features.search.RecentCatalogSourceStore
import com.nuvio.app.features.trakt.TraktPublicListSourceResolver
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlin.math.absoluteValue
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds


/**
 * Reuses the expensive custom-poster transformation while the underlying catalog section
 * and active URL pattern are unchanged. Home publishes progressively as catalog requests
 * complete, so without this cache every publication remaps every previously loaded poster.
 */
internal class HomePosterOverlayCache {
    private data class Entry(
        val source: HomeCatalogSection,
        val pattern: String,
        val transformed: HomeCatalogSection,
    )

    private val lock = SynchronizedObject()
    private val entries = mutableMapOf<String, Entry>()

    fun getOrApply(
        cacheKey: String,
        source: HomeCatalogSection,
        pattern: String,
        transform: (HomeCatalogSection) -> HomeCatalogSection,
    ): HomeCatalogSection {
        val cached = synchronized(lock) {
            entries[cacheKey]
                ?.takeIf { it.source === source && it.pattern == pattern }
                ?.transformed
        }
        if (cached != null) return cached

        val transformed = transform(source)
        return synchronized(lock) {
            val latest = entries[cacheKey]
            if (latest?.source === source && latest.pattern == pattern) {
                latest.transformed
            } else {
                entries[cacheKey] = Entry(source, pattern, transformed)
                transformed
            }
        }
    }

    fun retainKeys(keys: Set<String>) {
        synchronized(lock) {
            entries.keys.retainAll(keys)
        }
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
        }
    }
}

object HomeRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var refreshPreparationJob: Job? = null
    private var activeJob: Job? = null
    private var activeRequestKey: String? = null
    private var currentRequestKey: String? = null
    private var currentDefinitions: List<HomeCatalogDefinition> = emptyList()
    private val cachedSections = HomeSectionStore()
    private val recentCatalogSource = RecentCatalogSourceStore()

    internal fun captureRecentCatalogSearchInput(): RecentCatalogSearchInput? = recentCatalogSource.capture()
    internal fun recentCatalogSourceChanges() = recentCatalogSource.changes
    private val posterOverlayCache = HomePosterOverlayCache()
    private val collectionHeroFallback = HomeCollectionHeroFallback<MetaPreview>(scope)
    private var lastPublishedCatalogHeroEmpty: Boolean = true
    private var lastErrorMessage: String? = null
    private var lastPublishedEntries: List<Pair<String, HomeCatalogSection>> = emptyList()
    private var preloadedSnapshot: HomeSnapshot? = null
    private val refreshPreparationGeneration = atomic(0L)
    private var snapshotSaveJob: Job? = null
    private var lastRefreshAddonSignature: List<String>? = null

    fun preloadSnapshot() {
        val profileKey = HomeSnapshotStore.currentProfileKey() ?: return
        preloadedSnapshot = HomeSnapshotStore.load(profileKey)
    }

    fun refresh(addons: List<ManagedAddon>, force: Boolean = false) {
        lastRefreshAddonSignature = buildAddonCatalogRefreshSignature(addons)
        val generation = refreshPreparationGeneration.incrementAndGet()
        val recentSourceToken = recentCatalogSource.begin()
        refreshPreparationJob?.cancel()
        refreshPreparationJob = scope.launch(Dispatchers.Main) {
            try {
                refreshInternal(addons, force, generation, recentSourceToken)
            } finally {
                if (generation == refreshPreparationGeneration.value) {
                    refreshPreparationJob = null
                }
            }
        }
    }

    private suspend fun refreshInternal(
        addons: List<ManagedAddon>,
        force: Boolean,
        generation: Long,
        recentSourceToken: Any,
    ) {
        if (generation != refreshPreparationGeneration.value) return
        // Capture the exact ready account/profile and current owned provider cohort
        // before any async Home fetch. No restored or retained row is admitted.
        val recentOwner = captureMetadataAccessOwner()
        val recentProviders = recentOwner?.let { AddonRepository.captureRecentCatalogProviders() }
        val activeAddons = addons.enabledAddons()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        val requests = try {
            withContext(Dispatchers.IO) {
                buildHomeCatalogDefinitions(activeAddons)
            }
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (generation == refreshPreparationGeneration.value) {
                val message = error.message?.takeIf(String::isNotBlank)
                    ?: "Unable to prepare Home catalogs"
                lastErrorMessage = message
                _uiState.update { it.copy(isLoading = false, errorMessage = message) }
            }
            return
        }
        if (generation != refreshPreparationGeneration.value) return
        val requestCacheKeys = requests.map(HomeCatalogDefinition::cacheKey)
        val requestKey = requestCacheKeys.joinToString(separator = "|")
        val loadedSections = cachedSections.beginRefresh(requestCacheKeys) {
            if (generation != refreshPreparationGeneration.value) return@beginRefresh false
            currentDefinitions = requests
            currentRequestKey = requestKey
            if (!force && activeRequestKey == requestKey && _uiState.value.isLoading) return@beginRefresh false
            activeRequestKey = requestKey
            true
        } ?: return
        posterOverlayCache.retainKeys(loadedSections.cacheKeys)

        if (requests.isEmpty()) {
            activeJob?.cancel()
            activeJob = null
            activeRequestKey = null
            posterOverlayCache.clear()
            lastErrorMessage = null
            publishCurrentState(
                isLoading = false,
                requestKey = requestKey,
                owner = loadedSections,
            )
            ensureCollectionHeroFallback(
                addons = activeAddons,
                forceRefresh = force,
                refreshSources = true,
                requestKey = requestKey,
            )
            return
        }

        activeJob?.cancel()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        activeJob = scope.launch {
            val settingsSnapshot = HomeCatalogSettingsRepository.snapshot()
            val prioritizedRequests = prioritizeDefinitions(
                definitions = requests,
                snapshot = settingsSnapshot,
            )
            val recentDefinitions = if (recentOwner?.isCurrent() == true && recentProviders?.isCurrent() == true) {
                prioritizedRequests.asSequence().filter { request ->
                    request.serverConnectionId == null && recentProviders.allowsCatalog(
                        request.manifestUrl, request.type, request.catalogId, request.key,
                    ) && settingsSnapshot.preferences[request.key]?.enabled != false
                }.take(RECENT_HOME_CATALOG_SECTION_LIMIT).toList()
            } else emptyList()
            val recentDefinitionsByKey = recentDefinitions.associateBy { it.cacheKey }
            val recentVisibleKeys = recentDefinitions.mapTo(mutableSetOf()) { it.key }
            fun ownsRecentSource(): Boolean = recentCatalogSource.isCurrent(recentSourceToken) &&
                generation == refreshPreparationGeneration.value &&
                recentOwner?.isCurrent() == true && recentProviders?.isCurrent() == true &&
                HomeCatalogSettingsRepository.uiState.value.items.none { item -> !item.enabled && item.key in recentVisibleKeys }
            val recentCollector = recentProviders?.takeIf { recentDefinitions.isNotEmpty() }?.let { providers ->
                RecentCatalogCollector(recentDefinitions.map { it.cacheKey }, providers.manifestUrls, ::ownsRecentSource)
            }
            fun ownsRefresh(): Boolean = cachedSections.current === loadedSections
            val pendingHeroKeys = prioritizedRequests
                .filter { definition ->
                    settingsSnapshot.heroEnabled &&
                        settingsSnapshot.preferences[definition.key]?.heroSourceEnabled != false
                }
                .mapTo(mutableSetOf(), HomeCatalogDefinition::cacheKey)
            var firstErrorMessage: String? = null
            homeCatalogFetchResults(
                requests = prioritizedRequests,
                maxConcurrent = HOME_CATALOG_MAX_CONCURRENT_FETCHES,
            ) { request ->
                withTimeoutOrNull(HOME_CATALOG_FETCH_TIMEOUT_MS) {
                    request.toSection(forceRefresh = force)
                } ?: throw IllegalStateException("Catalog request timed out: ${request.defaultTitle}")
            }.collectHomeCatalogUpdates(
                interval = HOME_CATALOG_PUBLISH_THROTTLE_MS.milliseconds,
                record = { (request, result) ->
                    if (!ownsRefresh()) return@collectHomeCatalogUpdates false
                    val key = request.cacheKey
                    val section = result.getOrNull()
                    if (section != null) {
                        loadedSections.record(key, section)
                        // Only the freshly completed successful request, never a row retained
                        // from the previous Home buffer or an unowned/disabled provider.
                        if (recentDefinitionsByKey[key] === request) {
                            recentCollector?.recordSuccess(key, request.manifestUrl, request.type, request.catalogId, section)
                        }
                    }
                    if (firstErrorMessage == null) {
                        firstErrorMessage = result.exceptionOrNull()?.message
                    }
                    cachedSections.commit(loadedSections) { lastErrorMessage = firstErrorMessage }
                    val heroReady = pendingHeroKeys.remove(key) && pendingHeroKeys.isEmpty()
                    // An empty or failed provider must not spend the first useful row's turn.
                    heroReady || (_uiState.value.sections.isEmpty() &&
                        !section?.items.isNullOrEmpty() &&
                        settingsSnapshot.preferences[request.key]?.enabled != false)
                },
                publish = {
                    if (ownsRefresh()) {
                        publishCurrentState(
                            isLoading = true,
                            requestKey = requestKey,
                            heroSourcesResolved = pendingHeroKeys.isEmpty(),
                            owner = loadedSections,
                        )
                    }
                },
            )

            val completed = cachedSections.commit(loadedSections) {
                lastErrorMessage = firstErrorMessage
                activeRequestKey = null
            }
            if (!completed) return@launch
            publishCurrentState(
                isLoading = false,
                requestKey = requestKey,
                owner = loadedSections,
            )
            if (!cachedSections.commit(loadedSections, publish = ::scheduleSnapshotSave)) return@launch
            // No owner locks while holding the Home buffer or source-slot lock.
            val recentSections = recentCollector?.finish().orEmpty()
            if (recentSections.isNotEmpty() && recentProviders != null && ownsRefresh() && ownsRecentSource()) {
                recentCatalogSource.publish(recentSourceToken, RecentCatalogSearchInput(
                    recentSections, recentProviders.manifestUrls, ::ownsRecentSource,
                ))
            }
            ensureCollectionHeroFallback(
                addons = activeAddons,
                forceRefresh = force,
                refreshSources = true,
                requestKey = requestKey,
            )
        }
    }

    fun applyCurrentSettings(heroSourcesChanged: Boolean = false) {
        publishCurrentState(
            isLoading = _uiState.value.isLoading,
            requestKey = currentRequestKey,
            keepVisibleHeroWhilePending = !heroSourcesChanged,
        )
        ensureCollectionHeroFallback(
            addons = AddonRepository.uiState.value.addons.enabledAddons(),
            forceRefresh = false,
            refreshSources = false,
            requestKey = currentRequestKey,
        )
    }

    fun clear() {
        refreshPreparationGeneration.incrementAndGet()
        recentCatalogSource.begin()
        val empty = HomeSectionBuffer()
        cachedSections.replace(empty)
        refreshPreparationJob?.cancel()
        refreshPreparationJob = null
        activeJob?.cancel()
        activeJob = null
        activeRequestKey = null
        currentRequestKey = null
        currentDefinitions = emptyList()
        posterOverlayCache.clear()
        collectionHeroFallback.clear()
        lastPublishedCatalogHeroEmpty = true
        lastErrorMessage = null
        lastPublishedEntries = emptyList()
        snapshotSaveJob?.cancel()
        snapshotSaveJob = null
        lastRefreshAddonSignature = null
        _uiState.value = HomeUiState()
        restoreSnapshot(empty)
    }

    private fun restoreSnapshot(empty: HomeSectionBuffer) {
        val profileKey = HomeSnapshotStore.currentProfileKey() ?: return
        val preloaded = preloadedSnapshot?.takeIf { it.profileKey == profileKey }
        preloadedSnapshot = null
        if (preloaded != null) {
            applySnapshot(empty, preloaded)
            return
        }
        scope.launch {
            val loaded = HomeSnapshotStore.load(profileKey) ?: return@launch
            if (cachedSections.current === empty) applySnapshot(empty, loaded)
        }
    }

    private fun applySnapshot(empty: HomeSectionBuffer, snapshot: HomeSnapshot) {
        if (snapshot.sections.isEmpty()) return
        val restored = HomeSectionBuffer.restore(snapshot.sections)
        val state = HomeUiState(
            isLoading = true,
            heroItems = snapshot.heroItems,
            sections = snapshot.sections.map { (_, section) -> section },
        )
        if (snapshot.profileKey != HomeSnapshotStore.currentProfileKey()) return
        cachedSections.commit(empty, restored) { _uiState.value = state }
    }

    private fun scheduleSnapshotSave() {
        val profileKey = HomeSnapshotStore.currentProfileKey() ?: return
        val entries = lastPublishedEntries
        if (entries.isEmpty()) return
        val heroItems = _uiState.value.heroItems
        snapshotSaveJob?.cancel()
        snapshotSaveJob = scope.launch {
            delay(HOME_SNAPSHOT_SAVE_DELAY_MS)
            HomeSnapshotStore.save(
                profileKey = profileKey,
                savedAtMillis = Clock.System.now().toEpochMilliseconds(),
                sections = entries,
                heroItems = heroItems,
            )
        }
    }

    private fun publishCurrentState(
        isLoading: Boolean,
        requestKey: String?,
        keepVisibleHeroWhilePending: Boolean = true,
        heroSourcesResolved: Boolean = !isLoading,
        owner: HomeSectionBuffer = cachedSections.current,
    ) {
        val definitions = currentDefinitions
        val sectionsByCacheKey = owner.snapshot()
        if (definitions.isEmpty() && sectionsByCacheKey.isNotEmpty()) return
        val snapshot = HomeCatalogSettingsRepository.snapshot()
        val preferences = snapshot.preferences
        val todayIsoDate = if (snapshot.hideUnreleasedContent) CurrentDateProvider.todayIsoDate() else null
        CustomPosterUrlRepository.ensureLoaded()
        val posterPattern = CustomPosterUrlRepository.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.HOME)
        fun HomeCatalogSection.withReleaseFilter(): HomeCatalogSection =
            if (todayIsoDate == null) this else filterReleasedItems(todayIsoDate)
        // Reuse the mapped section across progressive publications. The source section is
        // immutable; identity changes when a fresh catalog result replaces it, while a changed
        // poster pattern invalidates the cached overlay.
        fun HomeCatalogDefinition.sectionWithPosterOverlay(): HomeCatalogSection? =
            sectionsByCacheKey[cacheKey]?.let { source ->
                posterOverlayCache.getOrApply(cacheKey, source, posterPattern) { section ->
                    section.copy(items = section.items.reapplyCustomPosterUrls(posterPattern))
                }
            }

        val entries = definitions
            .let { orderHomeCatalogDefinitions(it, snapshot) }
            .mapNotNull { definition ->
                val preference = preferences[definition.key]
                if (preference?.enabled == false) return@mapNotNull null

                val section = definition.sectionWithPosterOverlay()
                    ?.withReleaseFilter()
                    ?: return@mapNotNull null
                if (section.items.isEmpty()) return@mapNotNull null
                val customTitle = preference?.customTitle.orEmpty()
                definition.cacheKey to section.copy(
                    title = customTitle.ifBlank { definition.titleFor(snapshot.showCatalogType) },
                    titleStyle = preference?.titleStyle ?: HomeCatalogTitleStyle.DEFAULT,
                )
            }
        val sections = entries.map { (_, section) -> section }

        fun publish(heroItems: List<MetaPreview>, catalogHeroEmpty: Boolean? = null) {
            val state = HomeUiState(
                isLoading = isLoading,
                heroItems = heroItems,
                sections = sections,
                errorMessage = if (sections.isEmpty()) lastErrorMessage else null,
            )
            cachedSections.commit(owner) {
                if (entries.isNotEmpty() || definitions.isNotEmpty()) lastPublishedEntries = entries
                if (catalogHeroEmpty != null) lastPublishedCatalogHeroEmpty = catalogHeroEmpty
                _uiState.value = state
            }
        }

        if (snapshot.heroEnabled && !heroSourcesResolved) {
            publish(if (keepVisibleHeroWhilePending) _uiState.value.heroItems else emptyList())
            return
        }

        val heroSourceItems = if (snapshot.heroEnabled) {
            collectDistinctHomeHeroItems(
                definitions = definitions,
                preferences = preferences,
                sectionForDefinition = { definition ->
                    definition.sectionWithPosterOverlay()?.withReleaseFilter()
                },
            ).shuffled(Random((requestKey?.hashCode() ?: 0).absoluteValue + 1))
                .take(HOME_HERO_ITEM_LIMIT)
        } else {
            emptyList()
        }
        val catalogHeroItems = heroSourceItems
            .shuffled(Random((requestKey?.hashCode() ?: 0).absoluteValue + 1))
            .take(HOME_HERO_ITEM_LIMIT)
        val visibleHeroItems = _uiState.value.heroItems
        val collectionHero = collectionHeroFallback.snapshot
        val heroItems = if (snapshot.heroEnabled) {
            if (
                keepVisibleHeroWhilePending &&
                visibleHeroItems.isNotEmpty() &&
                isHeroResolutionPending(isLoading, collectionHero.resolving) &&
                (catalogHeroItems.isEmpty() || visibleHeroItems.allComeFrom(heroSourceItems))
            ) {
                visibleHeroItems
            } else {
                catalogHeroItems.ifEmpty { collectionHero.items }
            }
        } else {
            emptyList()
        }

        publish(heroItems, catalogHeroEmpty = snapshot.heroEnabled && catalogHeroItems.isEmpty())
    }

    private fun isHeroResolutionPending(isLoading: Boolean, collectionHeroResolving: Boolean): Boolean {
        if (isLoading || collectionHeroResolving) return true
        val refreshSignature = lastRefreshAddonSignature ?: return false
        val addons = AddonRepository.uiState.value.addons
        if (addons.enabledAddons().any { addon -> addon.manifest == null && addon.isRefreshing }) return true
        return refreshSignature != buildAddonCatalogRefreshSignature(addons)
    }

    private suspend fun HomeCatalogDefinition.toSection(forceRefresh: Boolean): HomeCatalogSection {
        serverConnectionId?.let { connectionId -> return toServerSection(connectionId) }
        CustomPosterUrlRepository.ensureLoaded()
        val pattern = CustomPosterUrlRepository.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.HOME)
        val page = fetchCatalogPage(
            manifestUrl = manifestUrl,
            type = type,
            catalogId = catalogId,
            maxItems = HOME_CATALOG_PREVIEW_FETCH_LIMIT,
            forceRefresh = forceRefresh,
        )
        val items = if (pattern.isNotBlank()) {
            page.items.withCustomPosterUrls(pattern)
        } else {
            page.items
        }
        if (items.isEmpty()) {
            return HomeCatalogSection(
                key = key,
                title = defaultTitle,
                subtitle = addonName,
                addonName = addonName,
                target = CatalogTarget.Addon(
                    manifestUrl = manifestUrl,
                    contentType = type,
                    catalogId = catalogId,
                    supportsPagination = supportsPagination,
                ),
                items = emptyList(),
                availableItemCount = 0,
                hasMore = false,
            )
        }

        return HomeCatalogSection(
            key = key,
            title = defaultTitle,
            subtitle = addonName,
            addonName = addonName,
            target = CatalogTarget.Addon(
                manifestUrl = manifestUrl,
                contentType = type,
                catalogId = catalogId,
                supportsPagination = supportsPagination,
            ),
            items = items,
            availableItemCount = page.rawItemCount,
            hasMore = supportsPagination && page.nextSkip != null,
        )
    }

    private suspend fun HomeCatalogDefinition.toServerSection(connectionId: String): HomeCatalogSection {
        val target = CatalogTarget.Server(connectionId, catalogId, type)
        val page = ServerCatalog.page(target, skip = 0, limit = HOME_CATALOG_PREVIEW_FETCH_LIMIT)
        return HomeCatalogSection(
            key = key,
            title = defaultTitle,
            subtitle = addonName,
            addonName = addonName,
            target = target,
            items = page.items,
            availableItemCount = page.rawItemCount,
            hasMore = page.nextSkip != null,
        )
    }

    private fun ensureCollectionHeroFallback(
        addons: List<ManagedAddon>,
        forceRefresh: Boolean,
        refreshSources: Boolean,
        requestKey: String?,
    ) {
        if (requestKey != currentRequestKey) return
        val snapshot = HomeCatalogSettingsRepository.snapshot()
        if (!snapshot.heroEnabled) {
            collectionHeroFallback.clear()
            return
        }
        if (!lastPublishedCatalogHeroEmpty) return
        val collections = enabledCollectionsForHero(snapshot)
        if (collections.isEmpty()) {
            collectionHeroFallback.clear {
                publishCurrentState(
                    isLoading = _uiState.value.isLoading,
                    requestKey = requestKey,
                    keepVisibleHeroWhilePending = false,
                )
            }
            return
        }

        val nextRequestKey = collectionHeroRequestKey(
            collections = collections,
            addons = addons,
            snapshot = snapshot,
            requestKey = requestKey,
        )
        collectionHeroFallback.refresh(
            key = nextRequestKey,
            refreshSources = refreshSources,
            load = {
                val sources = collectionHeroSources(collections)
                val sourceResults = coroutineScope {
                    sources.map { source ->
                        async {
                            runCatching {
                                source.resolveCollectionHeroItems(
                                    addons = addons,
                                    forceRefresh = forceRefresh,
                                )
                            }.getOrDefault(emptyList())
                        }
                    }.awaitAll()
                }
                val random = Random((nextRequestKey.hashCode()).absoluteValue + 7)
                roundRobinCollectionHeroItems(sourceResults)
                    .distinctBy { item -> item.stableKey() }
                    .shuffled(random)
                    .take(HOME_HERO_ITEM_LIMIT)
            },
            onChanged = {
                publishCurrentState(
                    isLoading = _uiState.value.isLoading,
                    requestKey = requestKey,
                )
            },
        )
    }

    private fun enabledCollectionsForHero(snapshot: HomeCatalogSettingsSnapshot): List<Collection> {
        val preferences = snapshot.preferences
        return CollectionRepository.collections.value
            .filter { collection ->
                collection.folders.isNotEmpty() &&
                    preferences["collection_${collection.id}"]?.enabled != false
            }
            .sortedBy { collection ->
                preferences["collection_${collection.id}"]?.order ?: Int.MAX_VALUE
            }
    }

    private fun collectionHeroSources(collections: List<Collection>): List<CollectionSource> =
        firstCollectionHeroSources(collections, HOME_COLLECTION_HERO_SOURCE_LIMIT)

    private suspend fun CollectionSource.resolveCollectionHeroItems(
        addons: List<ManagedAddon>,
        forceRefresh: Boolean,
    ): List<MetaPreview> {
        val page = when {
            isTmdb -> TmdbCollectionSourceResolver.resolve(source = this, page = 1)
            isTrakt -> TraktPublicListSourceResolver.resolve(source = this, page = 1)
            else -> {
                val catalogSource = addonCatalogSource() ?: return emptyList()
                val resolvedCatalog = addons.findCollectionCatalog(catalogSource) ?: return emptyList()
                fetchCatalogPage(
                    manifestUrl = resolvedCatalog.addon.manifestUrl,
                    type = catalogSource.type,
                    catalogId = catalogSource.catalogId,
                    genre = catalogSource.genre,
                    maxItems = HOME_COLLECTION_HERO_SOURCE_ITEM_LIMIT,
                    forceRefresh = forceRefresh,
                )
            }
        }
        val items = page.items
        return if (HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent) {
            items.filterReleasedItems(CurrentDateProvider.todayIsoDate())
        } else {
            items
        }
    }

    private fun roundRobinCollectionHeroItems(sourceResults: List<List<MetaPreview>>): List<MetaPreview> {
        val iterators = sourceResults.filter { it.isNotEmpty() }.map { it.iterator() }
        if (iterators.isEmpty()) return emptyList()
        val merged = mutableListOf<MetaPreview>()
        var hasMore = true
        while (hasMore && merged.size < HOME_COLLECTION_HERO_SOURCE_LIMIT * HOME_COLLECTION_HERO_SOURCE_ITEM_LIMIT) {
            hasMore = false
            iterators.forEach { iterator ->
                if (iterator.hasNext()) {
                    merged.add(iterator.next())
                    hasMore = true
                }
            }
        }
        return merged
    }

    private fun collectionHeroRequestKey(
        collections: List<Collection>,
        addons: List<ManagedAddon>,
        snapshot: HomeCatalogSettingsSnapshot,
        requestKey: String?,
    ): String = buildString {
        append(requestKey.orEmpty())
        append("|hideUnreleased=")
        append(snapshot.hideUnreleasedContent)
        append("|collections=")
        collections.forEach { collection ->
            val preference = snapshot.preferences["collection_${collection.id}"]
            append(collection.id)
            append(":")
            append(preference?.order ?: Int.MAX_VALUE)
            append(":")
            collection.folders.forEach { folder ->
                append(folder.id)
                append("[")
                folder.resolvedSources.forEach { source ->
                    append(collectionSourceKey(source))
                    append(",")
                }
                append("]")
            }
            append(";")
        }
        append("|addons=")
        addons.forEach { addon ->
            append(addon.manifest?.id.orEmpty())
            append(":")
            append(addon.manifestUrl)
            append(":")
            append(addon.manifest?.catalogs?.size ?: 0)
            append(";")
        }
    }

    private fun collectionSourceKey(source: CollectionSource): String =
        source.catalogRouteKey()
}

/**
 * Collects only the requested prefix of collection sources, preserving collection,
 * folder, and per-folder source order without flattening every folder first.
 */
internal fun firstCollectionHeroSources(
    collections: List<Collection>,
    limit: Int,
): List<CollectionSource> {
    require(limit >= 0)
    if (limit == 0) return emptyList()

    return buildList(limit) {
        for (collection in collections) {
            for (folder in collection.folders) {
                for (source in folder.resolvedSources) {
                    add(source)
                    if (size == limit) return@buildList
                }
            }
        }
    }
}

private const val HOME_HERO_ITEM_LIMIT = 8
private const val HOME_COLLECTION_HERO_SOURCE_LIMIT = 6
private const val HOME_COLLECTION_HERO_SOURCE_ITEM_LIMIT = 8
private const val HOME_CATALOG_MAX_CONCURRENT_FETCHES = 6
private const val HOME_CATALOG_FETCH_TIMEOUT_MS = 30_000L
private const val HOME_CATALOG_PREVIEW_FETCH_LIMIT = 18
private const val HOME_CATALOG_PUBLISH_THROTTLE_MS = 200L
private const val HOME_SNAPSHOT_SAVE_DELAY_MS = 1_500L

private fun prioritizeDefinitions(
    definitions: List<HomeCatalogDefinition>,
    snapshot: HomeCatalogSettingsSnapshot,
): List<HomeCatalogDefinition> {
    val orderedDefinitions = definitions.sortedBy { definition ->
        snapshot.preferences[definition.key]?.order ?: Int.MAX_VALUE
    }
    val (priority, remainder) = orderedDefinitions.partition { definition ->
        val preference = snapshot.preferences[definition.key]
        if (preference == null) {
            true
        } else {
            preference.enabled || (snapshot.heroEnabled && preference.heroSourceEnabled)
        }
    }
    return priority + remainder
}

/**
 * Collects the first occurrence of each media item in definition order without
 * materializing intermediate filtered, mapped, flattened, and distinct lists.
 */
internal fun collectDistinctHomeHeroItems(
    definitions: List<HomeCatalogDefinition>,
    preferences: Map<String, HomeCatalogPreference>,
    sectionForDefinition: (HomeCatalogDefinition) -> HomeCatalogSection?,
): List<MetaPreview> = buildList {
    val seenKeys = HashSet<String>()
    for (definition in definitions) {
        if (preferences[definition.key]?.heroSourceEnabled == false) continue
        val section = sectionForDefinition(definition) ?: continue
        for (item in section.items) {
            if (seenKeys.add(item.stableKey())) add(item)
        }
    }
}

internal fun List<MetaPreview>.allComeFrom(sourceItems: List<MetaPreview>): Boolean {
    val sourceKeys = sourceItems.mapTo(HashSet()) { it.stableKey() }
    return all { item -> item.stableKey() in sourceKeys }
}
