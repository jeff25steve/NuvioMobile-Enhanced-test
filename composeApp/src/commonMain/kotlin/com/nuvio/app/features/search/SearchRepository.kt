package com.nuvio.app.features.search

import co.touchlab.kermit.Logger
import com.nuvio.app.core.i18n.localizedMediaTypeLabel
import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonExtraProperty
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.firstEnabledManifestError
import com.nuvio.app.features.addons.hasPendingEnabledManifests
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.features.servers.ServerMediaKind
import com.nuvio.app.features.servers.serverMessage
import com.nuvio.app.features.servers.ServerRepository
import com.nuvio.app.features.servers.ServersUiState
import com.nuvio.app.features.catalog.CATALOG_PAGE_SIZE
import com.nuvio.app.features.catalog.CatalogPage
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.catalog.buildCatalogUrl
import com.nuvio.app.features.catalog.fetchCatalogPage
import com.nuvio.app.features.catalog.mergeCatalogItems
import com.nuvio.app.features.catalog.nextCatalogPaginationState
import com.nuvio.app.features.catalog.supportsPagination
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.profiles.ProfilePinCrypto
import com.nuvio.app.features.home.filterReleasedItems
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

internal fun <T> canReuseRequestState(
    forceRefresh: Boolean,
    requestKey: T,
    cachedRequestKey: T?,
): Boolean = !forceRefresh && requestKey == cachedRequestKey

internal fun serverConfigurationRevisionFlow(
    serverUiState: StateFlow<ServersUiState>,
): Flow<Int> = serverUiState
    .map { it.revision }
    .distinctUntilChanged()

internal fun resolveDiscoverCatalog(
    sources: List<DiscoverCatalogOption>,
    preferredCatalogKey: String?,
    currentCatalogKey: String?,
): DiscoverCatalogOption? {
    val current = sources.firstOrNull { it.key == currentCatalogKey }
    sources.firstOrNull { it.key == preferredCatalogKey }?.let { return it }
    // Old saved selections did not distinguish independently configured instances.
    // Preserve a current matching instance across reordering; on first restore pick
    // the same first matching catalog as before. Explicit selections save the new key.
    if (preferredCatalogKey != null) {
        current?.takeIf { it.legacySelectionKey == preferredCatalogKey }?.let { return it }
        sources.firstOrNull { it.legacySelectionKey == preferredCatalogKey }?.let { return it }
    }
    return current
        ?: currentCatalogKey?.let { key -> sources.firstOrNull { it.legacySelectionKey == key } }
        ?: sources.firstOrNull()
}

internal data class DiscoverRequestKey(
    val sources: List<DiscoverCatalogOption>,
    val hideUnreleasedContent: Boolean,
    val hasPendingAddonManifests: Boolean,
    val serverConfigurationRevision: Int?,
)

object SearchRepository {
    private val log = Logger.withTag("SearchRepository")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()
    private val _discoverUiState = MutableStateFlow(DiscoverUiState())
    val discoverUiState: StateFlow<DiscoverUiState> = _discoverUiState.asStateFlow()

    private var activeJob: Job? = null
    private var activeDiscoverJob: Job? = null
    private val searchGeneration = SearchRequestGeneration()
    private val discoverGeneration = SearchRequestGeneration()
    private var lastRequestKey: SearchRequestSignature? = null
    private var discoverSources: List<DiscoverCatalogOption> = emptyList()
    private var lastDiscoverRequestKey: DiscoverRequestKey? = null

    fun search(
        query: String,
        addons: List<ManagedAddon>,
        forceRefresh: Boolean = false,
    ) {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) {
            clear()
            return
        }

        val enabledAddons = addons.enabledAddons()
        val hasPendingAddonManifests = enabledAddons.hasPendingEnabledManifests()
        val addonManifestErrorMessage = enabledAddons.firstEnabledManifestError()
        val activeAddons = enabledAddons.filter { it.manifest != null }
        val serverSearches = ServerCatalog.searchTargets()
        if (activeAddons.isEmpty() && serverSearches.isEmpty()) {
            searchGeneration.begin()
            activeJob?.cancel()
            activeJob = null
            lastRequestKey = null
            _uiState.value = SearchUiState(
                isLoading = hasPendingAddonManifests,
                emptyStateReason = when {
                    hasPendingAddonManifests -> null
                    addonManifestErrorMessage != null -> SearchEmptyStateReason.RequestFailed
                    else -> SearchEmptyStateReason.NoActiveAddons
                },
                errorMessage = addonManifestErrorMessage,
            )
            return
        }

        val requests = buildSearchRequests(
            addons = activeAddons,
            query = normalizedQuery,
        )
        if (requests.isEmpty() && serverSearches.isEmpty()) {
            searchGeneration.begin()
            activeJob?.cancel()
            activeJob = null
            lastRequestKey = null
            _uiState.value = SearchUiState(
                isLoading = hasPendingAddonManifests,
                emptyStateReason = if (hasPendingAddonManifests) null else SearchEmptyStateReason.NoSearchCatalogs,
            )
            return
        }

        val requestKey = buildSearchRequestSignature(
            query = normalizedQuery,
            hideUnreleasedContent = HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent,
            hasPendingAddonManifests = hasPendingAddonManifests,
            addonRequests = requests.map { it.toRequestSignature() },
            serverRequests = serverSearches.map { ServerCatalog.searchRequestSignature(it) },
        )
        val loaders: List<suspend () -> HomeCatalogSection> =
            requests.map { request -> suspend { request.toSection(forceRefresh = forceRefresh) } } +
                serverSearches.map { ref ->
                    suspend { ServerCatalog.searchSection(ref, normalizedQuery) }
                }
        if (canReuseRequestState(forceRefresh, requestKey, lastRequestKey)) return
        val requestGeneration = searchGeneration.begin()
        lastRequestKey = requestKey

        activeJob?.cancel()
        _uiState.value = SearchUiState(isLoading = true)

        activeJob = scope.launch {
            val progress = SearchProgressAccumulator(loaders.size)

            searchCatalogFetchResults(loaders).collect { (index, result) ->
                val indexedResult = IndexedSearchResult(
                    index = index,
                    section = result.getOrNull(),
                    error = result.exceptionOrNull(),
                )
                val sections = progress.record(indexedResult) ?: return@collect
                searchGeneration.ifCurrent(requestGeneration) {
                    _uiState.value = SearchUiState(
                        isLoading = true,
                        sections = sections,
                    )
                }
            }

            if (!searchGeneration.isCurrent(requestGeneration)) return@launch

            val completedState = progress.completedState(hasPendingAddonManifests)
            searchGeneration.ifCurrent(requestGeneration) {
                _uiState.value = completedState
            }
        }
    }

    fun cancelPendingSearch() {
        searchGeneration.invalidate()
        activeJob?.cancel()
        activeJob = null
        lastRequestKey = null
        _uiState.value = _uiState.value.forPendingQuery()
    }

    fun clear() {
        cancelPendingSearch()
        _uiState.value = SearchUiState()
    }

    fun reset() {
        searchGeneration.invalidate()
        discoverGeneration.invalidate()
        activeJob?.cancel()
        activeJob = null
        activeDiscoverJob?.cancel()
        activeDiscoverJob = null
        lastRequestKey = null
        discoverSources = emptyList()
        lastDiscoverRequestKey = null
        _uiState.value = SearchUiState()
        _discoverUiState.value = DiscoverUiState()
    }

    fun refreshDiscover(
        addons: List<ManagedAddon>,
        forceRefresh: Boolean = false,
    ) {
        val enabledAddons = addons.enabledAddons()
        val hasPendingAddonManifests = enabledAddons.hasPendingEnabledManifests()
        val addonManifestErrorMessage = enabledAddons.firstEnabledManifestError()
        val activeAddons = enabledAddons.filter { it.manifest != null }
        val serverLibraries = ServerCatalog.titleLibraries()
        if (activeAddons.isEmpty() && serverLibraries.isEmpty()) {
            discoverGeneration.invalidate()
            activeDiscoverJob?.cancel()
            activeDiscoverJob = null
            discoverSources = emptyList()
            lastDiscoverRequestKey = null
            log.d { "Discover refresh aborted: no active addons" }
            _discoverUiState.value = DiscoverUiState(
                isLoading = hasPendingAddonManifests,
                emptyStateReason = when {
                    hasPendingAddonManifests -> null
                    addonManifestErrorMessage != null -> DiscoverEmptyStateReason.RequestFailed
                    else -> DiscoverEmptyStateReason.NoActiveAddons
                },
                errorMessage = addonManifestErrorMessage,
            )
            return
        }

        val sources = buildDiscoverSources(activeAddons) + serverLibraries.filter { it.library.kind != ServerMediaKind.MIXED }.map { ref ->
            DiscoverCatalogOption(
                key = ref.target.let { "server:${it.connectionId}:${it.libraryId}" },
                addonName = ServerRepository.sourceLabel(ref.connection),
                manifestUrl = "",
                type = ref.library.kind.contentType,
                catalogId = ref.library.id,
                catalogName = ref.title,
                supportsPagination = true,
                server = ref.target,
            )
        }
        val current = _discoverUiState.value
        val hideUnreleasedContent = HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent
        val requestKey = DiscoverRequestKey(
            sources = sources,
            hideUnreleasedContent = hideUnreleasedContent,
            hasPendingAddonManifests = hasPendingAddonManifests,
            serverConfigurationRevision = ServerRepository.uiState.value.revision.takeIf {
                sources.any { source -> source.server != null }
            },
        )
        if (canReuseRequestState(forceRefresh, requestKey, lastDiscoverRequestKey)) {
            log.d {
                "Reusing discover state type=${current.selectedType} catalog=${current.selectedCatalogKey} " +
                    "genre=${current.selectedGenre ?: "<all>"} items=${current.items.size} nextSkip=${current.nextSkip}"
            }
            return
        }

        discoverGeneration.invalidate()
        discoverSources = sources
        lastDiscoverRequestKey = requestKey
        if (sources.isEmpty()) {
            // No discover source can satisfy the current selection; stop any previous
            // feed request instead of letting an obsolete network load run to completion.
            activeDiscoverJob?.cancel()
            activeDiscoverJob = null
            log.d { "Discover refresh found no compatible discover catalogs" }
            _discoverUiState.value = DiscoverUiState(
                isLoading = hasPendingAddonManifests,
                emptyStateReason = if (hasPendingAddonManifests) null else DiscoverEmptyStateReason.NoDiscoverCatalogs,
            )
            return
        }

        val preferredCatalogKey = DiscoverSelectionStorage.loadCatalogKey()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val selectedCatalog = requireNotNull(
            resolveDiscoverCatalog(
                sources = sources,
                preferredCatalogKey = preferredCatalogKey,
                currentCatalogKey = current.selectedCatalogKey,
            ),
        )
        val selectedType = selectedCatalog.type
        val choices = buildDiscoverCatalogChoices(sources, selectedType)
        val typeOptions = choices.typeOptions
        val catalogOptions = choices.catalogOptions
        val selectedGenre = selectedCatalog.resolveGenreSelection(current.selectedGenre)

        _discoverUiState.value = DiscoverUiState(
            typeOptions = typeOptions,
            selectedType = selectedType,
            catalogOptions = catalogOptions,
            selectedCatalogKey = selectedCatalog.key,
            selectedGenre = selectedGenre,
            items = emptyList(),
            isLoading = false,
            nextSkip = null,
            emptyStateReason = null,
            errorMessage = null,
        )

        log.d {
            "Discover refresh prepared type=$selectedType catalog=${selectedCatalog.key} " +
                "genre=${selectedGenre ?: "<all>"} sources=${sources.size}"
        }

        loadDiscoverFeed(
            reset = true,
            forceRefresh = forceRefresh,
        )
    }

    fun selectDiscoverType(type: String) {
        val current = _discoverUiState.value
        if (current.selectedType == type) return
        discoverGeneration.invalidate()

        val catalogOptions = discoverSources.filter { it.type == type }
        val selectedCatalog = catalogOptions.firstOrNull() ?: run {
            activeDiscoverJob?.cancel()
            activeDiscoverJob = null
            _discoverUiState.value = current.copy(
                selectedType = type,
                catalogOptions = emptyList(),
                selectedCatalogKey = null,
                selectedGenre = null,
                items = emptyList(),
                isLoading = false,
                nextSkip = null,
                emptyStateReason = DiscoverEmptyStateReason.NoDiscoverCatalogs,
                errorMessage = null,
            )
            return
        }

        _discoverUiState.value = current.copy(
            selectedType = type,
            catalogOptions = catalogOptions,
            selectedCatalogKey = selectedCatalog.key,
            selectedGenre = selectedCatalog.resolveGenreSelection(null),
            items = emptyList(),
            isLoading = false,
            nextSkip = null,
            emptyStateReason = null,
            errorMessage = null,
        )
        DiscoverSelectionStorage.saveCatalogKey(selectedCatalog.key)
        loadDiscoverFeed(
            reset = true,
            forceRefresh = false,
        )
    }

    fun selectDiscoverCatalog(catalogKey: String) {
        val current = _discoverUiState.value
        if (current.selectedCatalogKey == catalogKey) return

        val selectedCatalog = current.catalogOptions.firstOrNull { it.key == catalogKey } ?: return
        discoverGeneration.invalidate()
        _discoverUiState.value = current.copy(
            selectedCatalogKey = selectedCatalog.key,
            selectedGenre = selectedCatalog.resolveGenreSelection(null),
            items = emptyList(),
            isLoading = false,
            nextSkip = null,
            emptyStateReason = null,
            errorMessage = null,
        )
        DiscoverSelectionStorage.saveCatalogKey(selectedCatalog.key)
        loadDiscoverFeed(
            reset = true,
            forceRefresh = false,
        )
    }

    fun selectDiscoverGenre(genre: String?) {
        val current = _discoverUiState.value
        val selectedCatalog = current.selectedCatalog ?: return
        val normalizedGenre = selectedCatalog.resolveGenreSelection(genre)
        if (current.selectedGenre == normalizedGenre) return
        discoverGeneration.invalidate()

        _discoverUiState.value = current.copy(
            selectedGenre = normalizedGenre,
            items = emptyList(),
            isLoading = false,
            nextSkip = null,
            emptyStateReason = null,
            errorMessage = null,
        )
        loadDiscoverFeed(
            reset = true,
            forceRefresh = false,
        )
    }

    fun loadMoreDiscover() {
        val current = _discoverUiState.value
        if (current.isLoading || !current.canLoadMore) return
        loadDiscoverFeed(
            reset = false,
            forceRefresh = false,
        )
    }

    fun retryDiscoverPage(catalogKey: String?, genre: String?, skip: Int?) {
        if (!_discoverUiState.value.canRetryPage(catalogKey, genre, skip)) return
        loadDiscoverFeed(
            reset = false,
            forceRefresh = true,
        )
    }

    fun refreshDiscoverAfterReconnect(addons: List<ManagedAddon>) {
        val current = _discoverUiState.value
        when (current.reconnectAction()) {
            DiscoverReconnectAction.RetryFailedPage -> retryDiscoverPage(
                current.selectedCatalogKey, current.selectedGenre, current.nextSkip,
            )
            DiscoverReconnectAction.KeepLoadingPage -> Unit
            DiscoverReconnectAction.RefreshFeed -> refreshDiscover(addons, forceRefresh = true)
        }
    }

    internal fun buildSearchRequests(
        addons: List<ManagedAddon>,
        query: String,
    ): List<SearchCatalogRequest> = buildList {
        for (addon in addons) {
            val manifest = addon.manifest ?: continue
            for (catalog in manifest.catalogs) {
                if (!catalog.supportsSearch()) continue
                add(
                    SearchCatalogRequest(
                        addon = addon,
                        catalogId = catalog.id,
                        catalogName = catalog.name,
                        type = catalog.type,
                        query = query,
                        supportsPagination = catalog.supportsPagination(),
                    ),
                )
            }
        }
    }

    internal fun buildDiscoverSources(addons: List<ManagedAddon>): List<DiscoverCatalogOption> = buildList {
        for (addon in addons) {
            val manifest = addon.manifest ?: continue
            val configuredUrl = addon.manifestUrl
            val identityPrefix = "${configuredUrl.length}:$configuredUrl:${manifest.id.length}:${manifest.id}:"
            for (catalog in manifest.catalogs) {
                if (!catalog.supportsDiscover()) continue
                val genreExtra = catalog.genreExtra()
                val legacyKey = "${manifest.id}:${catalog.type}:${catalog.id}"
                // Length prefixes distinguish provider-defined fields containing delimiters.
                val identity = identityPrefix + "${catalog.type.length}:${catalog.type}:${catalog.id.length}:${catalog.id}"
                val key = "addon:${ProfilePinCrypto.sha256Hex(identity)}"
                add(
                    DiscoverCatalogOption(
                        key = key,
                        addonName = addon.displayTitle,
                        manifestUrl = addon.manifestUrl,
                        type = catalog.type,
                        catalogId = catalog.id,
                        catalogName = catalog.name,
                        genreOptions = genreExtra?.options.orEmpty(),
                        genreRequired = genreExtra?.isRequired == true,
                        supportsPagination = catalog.supportsPagination(),
                        legacySelectionKey = legacyKey,
                    ),
                )
            }
        }
    }

    private suspend fun SearchCatalogRequest.toSection(forceRefresh: Boolean): HomeCatalogSection {
        val manifest = requireNotNull(addon.manifest)
        val page = fetchCatalogPage(
            manifestUrl = manifest.transportUrl,
            type = type,
            catalogId = catalogId,
            search = query,
            forceRefresh = forceRefresh,
        ).withUnreleasedFilter()
        val posterPattern = com.nuvio.app.core.poster.CustomPosterUrlRepository.let {
            it.ensureLoaded()
            it.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.SEARCH)
        }
        val items = page.items.withCustomPosterUrls(posterPattern)
        return HomeCatalogSection(
            key = "${manifest.id}:search:$type:$catalogId:${query.lowercase()}",
            title = getString(Res.string.discover_catalog_context, catalogName, type.displayLabel()),
            subtitle = addon.displayTitle,
            addonName = addon.displayTitle,
            target = CatalogTarget.Addon(
                manifestUrl = manifest.transportUrl,
                contentType = type,
                catalogId = catalogId,
                supportsPagination = supportsPagination,
            ),
            items = items,
            availableItemCount = page.rawItemCount,
            hasMore = supportsPagination && page.nextSkip != null,
        )
    }

    private fun loadDiscoverFeed(
        reset: Boolean,
        forceRefresh: Boolean,
    ) {
        activeDiscoverJob?.cancel()
        val current = _discoverUiState.value
        val selectedCatalog = current.selectedCatalog ?: return
        val requestedSkip = if (reset) 0 else current.nextSkip ?: return
        val requestGeneration = discoverGeneration.begin()
        val requestUrl = if (selectedCatalog.server != null) {
            selectedCatalog.key
        } else {
            buildCatalogUrl(
                manifestUrl = selectedCatalog.manifestUrl,
                type = selectedCatalog.type,
                catalogId = selectedCatalog.catalogId,
                genre = current.selectedGenre,
                search = null,
                skip = requestedSkip.takeIf { it > 0 },
            )
        }

        log.d {
            "Discover request reset=$reset addon=${selectedCatalog.addonName} type=${selectedCatalog.type} " +
                "catalogId=${selectedCatalog.catalogId} catalogKey=${selectedCatalog.key} " +
                "genre=${current.selectedGenre ?: "<all>"} skip=$requestedSkip url=$requestUrl"
        }

        _discoverUiState.value = current.copy(
            isLoading = true,
            items = if (reset) emptyList() else current.items,
            nextSkip = if (reset) null else current.nextSkip,
            consecutiveDuplicatePages = if (reset) 0 else current.consecutiveDuplicatePages,
            emptyStateReason = null,
            errorMessage = null,
        )

        activeDiscoverJob = scope.launch {
            val discoverLoadFailureFallback = getString(Res.string.discover_empty_load_failed_message)
            runCatching {
                val server = selectedCatalog.server
                if (server != null) {
                    ServerCatalog.page(server, skip = requestedSkip)
                } else {
                    fetchCatalogPage(
                        manifestUrl = selectedCatalog.manifestUrl,
                        type = selectedCatalog.type,
                        catalogId = selectedCatalog.catalogId,
                        genre = current.selectedGenre,
                        skip = requestedSkip.takeIf { it > 0 },
                        forceRefresh = forceRefresh,
                    )
                }.withUnreleasedFilter()
            }.fold(
                onSuccess = { page ->
                    val latest = _discoverUiState.value
                    if (latest.selectedCatalogKey != selectedCatalog.key || latest.selectedGenre != current.selectedGenre) {
                        return@fold
                    }
                    val mergedItems = if (reset) {
                        page.items
                    } else {
                        mergeCatalogItems(latest.items, page.items)
                    }.let { items ->
                        val pattern = com.nuvio.app.core.poster.CustomPosterUrlRepository.let { repo ->
                            repo.ensureLoaded()
                            repo.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.SEARCH)
                        }
                        items.withCustomPosterUrls(pattern)
                    }
                    val supportsPagination = selectedCatalog.supportsPagination || page.rawItemCount >= CATALOG_PAGE_SIZE
                    val loadedNewItems = reset || mergedItems.size > latest.items.size
                    val paginationState = nextCatalogPaginationState(
                        supportsPagination = supportsPagination,
                        requestedSkip = requestedSkip,
                        page = page,
                        loadedNewItems = loadedNewItems,
                        consecutiveDuplicatePages = if (reset) 0 else latest.consecutiveDuplicatePages,
                    )
                    log.d {
                        "Discover response catalogKey=${selectedCatalog.key} returned=${page.items.size} " +
                            "merged=${mergedItems.size} rawItemCount=${page.rawItemCount} nextSkip=${page.nextSkip} " +
                            "sample=${page.items.previewNames()}"
                    }
                    discoverGeneration.ifCurrent(requestGeneration) {
                        _discoverUiState.value = latest.copy(
                            items = mergedItems,
                            isLoading = false,
                            nextSkip = paginationState.nextSkip,
                            consecutiveDuplicatePages = paginationState.consecutiveDuplicatePages,
                            emptyStateReason = if (mergedItems.isEmpty()) DiscoverEmptyStateReason.NoResults else null,
                            errorMessage = null,
                        )
                    }
                },
                onFailure = { error ->
                    if (error is CancellationException) {
                        log.d {
                            "Discover request cancelled catalogKey=${selectedCatalog.key} addon=${selectedCatalog.addonName} " +
                                "type=${selectedCatalog.type} catalogId=${selectedCatalog.catalogId} " +
                                "genre=${current.selectedGenre ?: "<all>"} skip=$requestedSkip"
                        }
                        return@fold
                    }

                    val latest = _discoverUiState.value
                    if (latest.selectedCatalogKey != selectedCatalog.key || latest.selectedGenre != current.selectedGenre) {
                        return@fold
                    }
                    log.e(error) {
                        "Discover request failed catalogKey=${selectedCatalog.key} addon=${selectedCatalog.addonName} " +
                            "type=${selectedCatalog.type} catalogId=${selectedCatalog.catalogId} " +
                            "genre=${current.selectedGenre ?: "<all>"} skip=$requestedSkip url=$requestUrl"
                    }
                    discoverGeneration.ifCurrent(requestGeneration) {
                        _discoverUiState.value = latest.withPageFailure(
                            reset = reset,
                            requestedSkip = requestedSkip,
                            message = error.message ?: discoverLoadFailureFallback,
                        )
                    }
                },
            )
        }
    }
}

internal data class IndexedSearchResult(
    val index: Int,
    val section: HomeCatalogSection? = null,
    val error: Throwable? = null,
)

internal class SearchProgressAccumulator(resultCount: Int) {
    private val results = arrayOfNulls<IndexedSearchResult>(resultCount)

    // Each bit denotes one non-empty provider slot. Provider order is the bit
    // order regardless of arrival order. Only the collecting coroutine writes.
    private val visible = LongArray((resultCount + Long.SIZE_BITS - 1) / Long.SIZE_BITS)
    private var visibleCount = 0
    private var published: List<HomeCatalogSection>? = emptyList()

    fun record(result: IndexedSearchResult): List<HomeCatalogSection>? {
        results[result.index] = result
        val word = result.index / Long.SIZE_BITS
        val bit = 1L shl (result.index % Long.SIZE_BITS)
        val wasVisible = (visible[word] and bit) != 0L
        val isVisible = !result.section?.items.isNullOrEmpty()
        if (!wasVisible && !isVisible) return null

        if (wasVisible != isVisible) {
            visible[word] = visible[word] xor bit
            visibleCount += if (isVisible) 1 else -1
        }
        published = null
        return if (isVisible) orderedSections() else null
    }

    fun completedResults(): List<IndexedSearchResult> = results.filterNotNull()

    fun orderedSections(): List<HomeCatalogSection> {
        published?.let { return it }
        val sections = buildList<HomeCatalogSection>(visibleCount) {
            for (word in visible.indices) {
                var remaining = visible[word]
                while (remaining != 0L) {
                    val offset = remaining.countTrailingZeroBits()
                    add(checkNotNull(results[word * Long.SIZE_BITS + offset]?.section))
                    remaining = remaining xor (1L shl offset)
                }
            }
        }
        published = sections
        return sections
    }

    suspend fun completedState(hasPendingAddonManifests: Boolean): SearchUiState {
        val sections = orderedSections()
        // An empty successful catalog is not an error. When no results can be shown,
        // however, a real provider failure still needs to offer a retry rather than
        // claim the search completed exhaustively.
        val showFailure = sections.isEmpty() && !hasPendingAddonManifests &&
            results.any { it?.error != null }
        val firstFailure = if (showFailure) results.firstNotNullOfOrNull { result ->
            result?.error?.let { it.serverMessage() ?: it.message }
        } else null
        return SearchUiState(
            isLoading = sections.isEmpty() && hasPendingAddonManifests,
            sections = sections,
            emptyStateReason = when {
                sections.isNotEmpty() -> null
                hasPendingAddonManifests -> null
                showFailure -> SearchEmptyStateReason.RequestFailed
                else -> SearchEmptyStateReason.NoResults
            },
            errorMessage = firstFailure,
        )
    }
}

private fun CatalogPage.withUnreleasedFilter(): CatalogPage {
    if (!HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent) return this
    val filteredItems = items.filterReleasedItems(CurrentDateProvider.todayIsoDate())
    return if (filteredItems.size == items.size) this else copy(items = filteredItems)
}

internal data class SearchCatalogRequest(
    val addon: ManagedAddon,
    val catalogId: String,
    val catalogName: String,
    val type: String,
    val query: String,
    val supportsPagination: Boolean,
)

internal fun SearchCatalogRequest.toRequestSignature(): AddonSearchRequestSignature {
    val manifest = requireNotNull(addon.manifest)
    return AddonSearchRequestSignature(
        manifestUrl = addon.manifestUrl,
        manifestId = manifest.id,
        transportUrl = manifest.transportUrl,
        displayTitle = addon.displayTitle,
        catalogId = catalogId,
        catalogName = catalogName,
        type = type,
        supportsPagination = supportsPagination,
    )
}

private fun AddonCatalog.supportsSearch(): Boolean =
    extra.any { property -> property.name == "search" } &&
        extra.none { property -> property.isRequired && property.name != "search" }

private fun AddonCatalog.supportsDiscover(): Boolean {
    if (extra.any { property -> property.name == "search" && property.isRequired }) {
        return false
    }

    return extra.none { property ->
        when (property.name) {
            "genre" -> property.isRequired && property.options.isEmpty()
            "skip" -> false
            "search" -> false
            else -> property.isRequired
        }
    }
}

private fun AddonCatalog.genreExtra(): AddonExtraProperty? =
    extra.firstOrNull { property -> property.name == "genre" }

private fun DiscoverCatalogOption.resolveGenreSelection(requestedGenre: String?): String? =
    when {
        genreOptions.isEmpty() -> null
        requestedGenre != null && genreOptions.contains(requestedGenre) -> requestedGenre
        genreRequired -> genreOptions.firstOrNull()
        else -> null
    }

private fun List<MetaPreview>.previewNames(limit: Int = 5): String {
    if (isEmpty()) return "[]"
    return take(limit).joinToString(prefix = "[", postfix = if (size > limit) ", ...]" else "]") { item ->
        item.name
    }
}

private fun String.displayLabel(): String =
    localizedMediaTypeLabel(this)

private fun String.typeSortKey(): String =
    when (lowercase()) {
        "movie" -> "0_movie"
        "series" -> "1_series"
        "anime" -> "2_anime"
        else -> "9_$this"
    }
