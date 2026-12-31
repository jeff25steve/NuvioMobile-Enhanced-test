package com.nuvio.app.features.catalog

import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.CustomPosterScreen
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.details.MoreLikeThisSource
import com.nuvio.app.features.simkl.SimklRelatedRepository
import com.nuvio.app.features.details.MoreLikeThisPage
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.metadataOwnershipChanges
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.trakt.TraktRelatedRepository
import com.nuvio.app.features.collection.TmdbCollectionSourceResolver
import com.nuvio.app.features.collection.catalogRouteKey
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.features.servers.serverMessage
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.filterReleasedItems
import com.nuvio.app.features.trakt.TraktPublicListSourceResolver
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

internal fun <T> isCurrentCatalogRequest(
    activeRequest: T?,
    request: T,
    activeJob: Job?,
    requestJob: Job,
): Boolean = activeRequest == request && activeJob === requestJob

object CatalogRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(CatalogUiState())
    val uiState: StateFlow<CatalogUiState> = _uiState.asStateFlow()

    private val admissionLock = SynchronizedObject()
    private var activeJob: Job? = null
    private var activeRequest: CatalogRequest? = null
    private var nextPublicationGeneration = 0L
    private var loadEpoch = 0L
    private var pendingLaunchId: Long? = null
    private var activeRetentionLease: CatalogRetentionLease? = null
    private var acceptedPosterPattern: String? = null
    private val retainedPages = CatalogRetainedPages()
    private val retentionObserver by lazy {
        scope.launch(start = CoroutineStart.LAZY) {
            combine(metadataOwnershipChanges(), AddonRepository.uiState) { _, _ -> Unit }.collect {
                revokeStaleRetainedRoutes()
            }
        }
    }
    // Mutable key index is confined to admissionLock; published rows are immutable.
    private var pageProjection: CatalogPageProjection? = null
    private val scrollPositions = linkedMapOf<CatalogStateOwner, CatalogScrollPosition>()

    fun load(
        target: CatalogTarget,
        force: Boolean = false,
        launchId: Long? = null,
        retainInstalledAddon: Boolean = false,
        routeOwnerKey: Any? = null,
        routeLifetime: CatalogRouteLifetime? = null,
        expectedCurrentOwner: CatalogStateOwner? = null,
    ) {
        // Settings, provider/profile gates and any initialization stay outside admissionLock.
        val epoch = synchronized(admissionLock) {
            if (routeLifetime?.isOpen() == false ||
                expectedCurrentOwner != null && activeRequest?.owner != expectedCurrentOwner
            ) return
            pendingLaunchId = launchId
            ++loadEpoch
        }
        val request = catalogRequest(target, launchId, retainInstalledAddon, routeOwnerKey, routeLifetime)
        val lease = if (retainInstalledAddon && launchId != null && target is CatalogTarget.Addon && routeOwnerKey != null && routeLifetime?.isOpen() == true) {
            AddonRepository.captureCatalogRetentionLease(target.manifestUrl, target.contentType, target.catalogId, routeOwnerKey)
        } else null
        if (lease != null) {
            CustomPosterUrlRepository.ensureLoaded()
            retentionObserver.start()
        }
        // Snapshot the replaced route only under its existing exact provider/owner fence.
        val previous = synchronized(admissionLock) {
            activeRequest?.takeIf { it != request }?.let { old ->
                activeRetentionLease?.let { old to it }
            }
        }
        val retiredJob = previous?.second?.readIfCurrent {
            synchronized(admissionLock) {
                if (epoch != loadEpoch || routeLifetime?.isOpen() == false || activeRequest !== previous.first ||
                    activeRetentionLease !== previous.second
                ) return@synchronized null
                // Move the accepted state and retire its writer in one admission
                // section. A superseding load can restore it, never share a mutable
                // page index with a still-active request.
                retainActiveRouteLocked(previous.first, previous.second)
                scrollPositions.remove(previous.first.owner)
                val oldJob = activeJob
                activeJob = null
                activeRequest = null
                activeRetentionLease = null
                acceptedPosterPattern = null
                pageProjection = null
                _uiState.value = CatalogUiState()
                oldJob
            }
        }
        retiredJob?.cancel()
        if (!force && lease != null) {
            val restored = lease.readIfCurrent {
                synchronized(admissionLock) {
                    if (epoch != loadEpoch || routeLifetime?.isOpen() == false) return@synchronized null
                    val pattern = currentHomePosterPattern()
                    val current = _uiState.value
                    if (activeRequest == request && current.owner == request.owner &&
                        activeRetentionLease?.sameSource(lease) == true &&
                        (acceptedPosterPattern == pattern || current.isLoading && acceptedPosterPattern == null) &&
                        (current.items.isNotEmpty() || current.isLoading)
                    ) {
                        pendingLaunchId = null
                        return@synchronized Admission(null, null)
                    }
                    val page = retainedPages.take(request.owner, lease, pattern) ?: return@synchronized null
                    // A settings change racing the initial capture cannot admit an old filter.
                    if (HomeCatalogSettingsRepository.uiState.value.hideUnreleasedContent != request.hideUnreleasedContent) {
                        return@synchronized null
                    }
                    val previousJob = activeJob
                    activeJob = null
                    activeRequest = request
                    activeRetentionLease = lease
                    acceptedPosterPattern = pattern
                    pageProjection = page.projection
                    pendingLaunchId = null
                    scrollPositions[request.owner] = page.scroll
                    _uiState.value = page.state.copy(
                        publicationGeneration = ++nextPublicationGeneration,
                        restoredScrollPosition = page.scroll,
                    )
                    Admission(previousJob, null)
                }
            }
            if (restored != null) {
                restored.start()
                return
            }
        }

        fun prepareFresh(): Admission? = synchronized(admissionLock) {
            if (epoch != loadEpoch || routeLifetime?.isOpen() == false) return@synchronized null
            pendingLaunchId = null
            val current = _uiState.value
            if (!retainInstalledAddon && !force && activeRequest == request && current.owner == request.owner &&
                (current.items.isNotEmpty() || current.isLoading)
            ) {
                return@synchronized null
            }
            launchId?.let(retainedPages::retireLaunch)
            if (retainInstalledAddon) scrollPositions.remove(request.owner)
            activeRequest = request
            activeRetentionLease = lease
            acceptedPosterPattern = null
            if (target is CatalogTarget.Library) {
                prepareLibraryLocked(request)
            } else {
                preparePageLocked(request, reset = true, forceRefresh = force)
            }
        }

        val admission = if (retainInstalledAddon) {
            // Gate a fresh request exactly as a restored page; a revoked source never
            // gets a new fetch merely because an old route is being resumed.
            lease?.readIfCurrent { prepareFresh() } ?: synchronized(admissionLock) {
                if (epoch != loadEpoch || routeLifetime?.isOpen() == false) return@synchronized null
                pendingLaunchId = null
                launchId?.let(retainedPages::retireLaunch)
                scrollPositions.remove(request.owner)
                val previousJob = activeJob
                activeJob = null
                activeRequest = request
                activeRetentionLease = null
                acceptedPosterPattern = null
                pageProjection = null
                _uiState.value = CatalogUiState(
                    owner = request.owner,
                    publicationGeneration = ++nextPublicationGeneration,
                )
                Admission(previousJob, null)
            }
        } else prepareFresh()
        admission?.start()
    }

    /** Only while admissionLock is held and the exact installed lease is current. */
    private fun retainActiveRouteLocked(request: CatalogRequest, lease: CatalogRetentionLease) {
        val projection = pageProjection ?: return
        val pattern = acceptedPosterPattern ?: return
        if (pattern != currentHomePosterPattern()) return
        val state = _uiState.value
        if (request.routeLifetime?.isOpen() != true || state.owner != request.owner || state.items.isEmpty()) return
        val scroll = scrollPositions.remove(request.owner) ?: CatalogScrollPosition()
        retainedPages.retain(RetainedCatalogPage(
            owner = request.owner,
            lease = lease,
            posterPattern = pattern,
            state = state.copy(isLoading = false, restoredScrollPosition = null),
            projection = projection,
            scroll = scroll,
        ))
    }

    // Already-loaded setting snapshots only; do not perform I/O in owner or admission gates.
    private fun currentHomePosterPattern(): String =
        CustomPosterUrlRepository.pattern.value.takeIf {
            CustomPosterScreen.HOME in CustomPosterUrlRepository.enabledScreens.value
        }.orEmpty()

    /** Snapshot authority outside the catalogue lock; discard only the exact stale lease. */
    private fun revokeStaleRetainedRoutes() {
        val (retained, active) = synchronized(admissionLock) {
            retainedPages.leases() to activeRetentionLease
        }
        retained.forEach { (owner, lease) ->
            if (lease.readIfCurrent { true } != true) {
                synchronized(admissionLock) { retainedPages.discardIfLease(owner, lease) }
            }
        }
        if (active == null || active.readIfCurrent { true } == true) return
        val previousJob = synchronized(admissionLock) {
            if (activeRetentionLease !== active) return@synchronized null
            val request = activeRequest ?: return@synchronized null
            val previous = activeJob
            activeJob = null
            activeRetentionLease = null
            acceptedPosterPattern = null
            pageProjection = null
            scrollPositions.remove(request.owner)
            _uiState.value = CatalogUiState(
                owner = request.owner,
                publicationGeneration = ++nextPublicationGeneration,
            )
            previous
        }
        previousJob?.cancel()
    }

    /** Pause an invisible eligible route without letting its old request publish. */
    internal fun pauseRoute(launchId: Long) {
        val previousJob = synchronized(admissionLock) {
            if (pendingLaunchId == launchId) {
                pendingLaunchId = null
                loadEpoch++
            }
            if (activeRequest?.launchId != launchId || activeRetentionLease == null) return@synchronized null
            val previous = activeJob
            activeJob = null
            if (_uiState.value.isLoading) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    publicationGeneration = ++nextPublicationGeneration,
                )
            }
            previous
        }
        previousJob?.cancel()
    }

    /** Nav3 pop retires only that launch, never an ancestor route's saved pages. */
    internal fun retireRoute(launchId: Long) {
        val previousJob = synchronized(admissionLock) {
            retainedPages.retireLaunch(launchId)
            scrollPositions.keys.filter { it.launchId == launchId }.forEach(scrollPositions::remove)
            if (pendingLaunchId == launchId) {
                pendingLaunchId = null
                loadEpoch++
            }
            if (activeRequest?.launchId != launchId) return@synchronized null
            val previous = activeJob
            activeJob = null
            activeRequest = null
            activeRetentionLease = null
            acceptedPosterPattern = null
            pageProjection = null
            _uiState.value = CatalogUiState()
            previous
        }
        previousJob?.cancel()
    }

    internal fun initialRouteScrollPosition(owner: CatalogStateOwner): CatalogScrollPosition =
        synchronized(admissionLock) {
            val current = _uiState.value
            if (activeRequest?.owner == owner && current.owner == owner && current.items.isNotEmpty()) {
                scrollPositions[owner]?.takeIf { it.firstVisibleItemIndex in current.items.indices }
                    ?: CatalogScrollPosition()
            } else CatalogScrollPosition()
        }

    fun loadMore(owner: CatalogStateOwner, generation: Long) {
        val admission = synchronized(admissionLock) {
            val request = activeRequest ?: return@synchronized null
            val current = _uiState.value
            if (request.owner != owner || request.routeLifetime?.isOpen() == false || !current.acceptsPublication(owner, generation) ||
                current.isLoading || !current.canLoadMore
            ) return@synchronized null
            preparePageLocked(request, reset = false, forceRefresh = false)
        }
        admission?.start()
    }

    fun retryPage(owner: CatalogStateOwner, generation: Long, skip: Int?) {
        val admission = synchronized(admissionLock) {
            val request = activeRequest ?: return@synchronized null
            val current = _uiState.value
            if (request.owner != owner || request.routeLifetime?.isOpen() == false || !current.canRetryPage(owner, generation, skip)) {
                return@synchronized null
            }
            preparePageLocked(request, reset = false, forceRefresh = true)
        }
        admission?.start()
    }

    /** Decide against the latest admitted request, not a possibly older Compose snapshot. */
    fun reconnect(owner: CatalogStateOwner) {
        val retainedRoute = synchronized(admissionLock) {
            activeRequest?.takeIf { it.owner == owner && it.retainInstalledAddon && it.routeLifetime?.isOpen() == true }?.let {
                it to activeRetentionLease
            }
        }
        if (retainedRoute != null && retainedRoute.second?.readIfCurrent { true } != true) {
            // Provider authority may have been replaced while offline. A new ordinary
            // fetch is admitted only by a newly captured exact lease, never old art.
            load(
                target = retainedRoute.first.target,
                force = true,
                launchId = retainedRoute.first.launchId,
                retainInstalledAddon = true,
                routeOwnerKey = retainedRoute.first.routeOwnerKey,
                routeLifetime = retainedRoute.first.routeLifetime,
                expectedCurrentOwner = owner,
            )
            return
        }
        val admission = synchronized(admissionLock) {
            val request = activeRequest ?: return@synchronized null
            val current = _uiState.value
            if (request.owner != owner || current.owner != owner || request.routeLifetime?.isOpen() == false ||
                request.retainInstalledAddon && activeRetentionLease == null
            ) return@synchronized null
            when (current.reconnectAction()) {
                CatalogReconnectAction.RetryFailedPage -> preparePageLocked(request, reset = false, forceRefresh = true)
                CatalogReconnectAction.KeepLoadingPage -> null
                CatalogReconnectAction.RefreshCatalog -> if (request.target is CatalogTarget.Library) {
                    prepareLibraryLocked(request)
                } else {
                    preparePageLocked(request, reset = true, forceRefresh = true)
                }
            }
        }
        admission?.start()
    }

    fun clear() {
        val previousJob = synchronized(admissionLock) {
            loadEpoch++
            val previous = activeJob
            activeJob = null
            activeRequest = null
            pendingLaunchId = null
            activeRetentionLease = null
            acceptedPosterPattern = null
            pageProjection = null
            retainedPages.clear()
            scrollPositions.clear()
            _uiState.value = CatalogUiState()
            previous
        }
        previousJob?.cancel()
    }

    fun scrollPosition(owner: CatalogStateOwner): CatalogScrollPosition =
        synchronized(admissionLock) { scrollPositions[owner] ?: CatalogScrollPosition() }

    fun saveScrollPosition(
        owner: CatalogStateOwner,
        generation: Long,
        firstVisibleItemIndex: Int,
        firstVisibleItemScrollOffset: Int,
    ) {
        synchronized(admissionLock) {
            if (activeRequest?.owner != owner || !_uiState.value.acceptsPublication(owner, generation)) {
                return@synchronized
            }
            scrollPositions[owner] = CatalogScrollPosition(
                firstVisibleItemIndex = firstVisibleItemIndex,
                firstVisibleItemScrollOffset = firstVisibleItemScrollOffset,
            )
        }
    }

    /** Cancellation and coroutine start must occur outside the bounded admission section. */
    private class Admission(private val previousJob: Job?, private val nextJob: Job?) {
        fun start() {
            previousJob?.cancel()
            nextJob?.start()
        }
    }

    private fun isCurrentRequest(request: CatalogRequest, requestJob: Job): Boolean {
        val lease = synchronized(admissionLock) {
            if (request.routeLifetime?.isOpen() == false || !isCurrentCatalogRequest(activeRequest, request, activeJob, requestJob)) return false
            activeRetentionLease
        }
        // Never acquire account/profile/provider locks while holding admissionLock.
        return if (lease == null) !request.retainInstalledAddon else lease.readIfCurrent {
            synchronized(admissionLock) {
                request.routeLifetime?.isOpen() != false && activeRetentionLease === lease && isCurrentCatalogRequest(activeRequest, request, activeJob, requestJob)
            }
        } == true
    }

    // Called only while admissionLock is held. Lazy jobs do not execute here.
    private fun prepareLibraryLocked(request: CatalogRequest): Admission {
        pageProjection = null
        val previousJob = activeJob
        val generation = ++nextPublicationGeneration
        val loading = _uiState.value.forOwner(request.owner).copy(
            isLoading = true,
            nextSkip = null,
            consecutiveDuplicatePages = 0,
            errorMessage = null,
            publicationGeneration = generation,
            restoredScrollPosition = null,
        )

        val job = scope.launch(start = CoroutineStart.LAZY) {
            val requestJob = currentCoroutineContext()[Job] ?: return@launch
            if (!isCurrentRequest(request, requestJob)) return@launch
            try {
                val target = request.target as CatalogTarget.Library
                LibraryRepository.ensureLoaded()
                if (!isCurrentRequest(request, requestJob)) return@launch
                LibraryRepository.uiState.libraryCatalogStates(
                    target, LibraryRepository.uiState.libraryCatalogOrders(target),
                ).collect { state ->
                    if (!isCurrentRequest(request, requestJob)) return@collect
                    CustomPosterUrlRepository.ensureLoaded()
                    if (!isCurrentRequest(request, requestJob)) return@collect
                    val posterPattern = CustomPosterUrlRepository.patternForScreen(
                        com.nuvio.app.core.poster.CustomPosterScreen.LIBRARY
                    )
                    publishIfCurrent(request, requestJob, generation, state.copy(
                        items = state.items.withCustomPosterUrls(posterPattern),
                    ))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (!isCurrentRequest(request, requestJob)) return@launch
                publishIfCurrent(request, requestJob, generation, CatalogUiState(
                    errorMessage = error.serverMessage() ?: error.message ?: getString(Res.string.catalog_load_failed),
                ))
            }
        }
        activeJob = job
        _uiState.value = loading
        return Admission(previousJob, job)
    }

    private fun preparePageLocked(
        request: CatalogRequest,
        reset: Boolean,
        forceRefresh: Boolean,
    ): Admission? {
        val current = _uiState.value.forOwner(request.owner)
        val requestedSkip = if (reset) 0 else current.nextSkip ?: return null
        val projection = if (reset) {
            CatalogPageProjection().also { pageProjection = it }
        } else {
            pageProjection ?: return null
        }
        val previousJob = activeJob
        val generation = ++nextPublicationGeneration

        val loading = current.copy(
            items = if (reset) emptyList() else current.items,
            isLoading = true,
            nextSkip = if (reset) null else current.nextSkip,
            consecutiveDuplicatePages = if (reset) 0 else current.consecutiveDuplicatePages,
            errorMessage = null,
            publicationGeneration = generation,
            restoredScrollPosition = null,
        )

        val job = scope.launch(start = CoroutineStart.LAZY) {
            val requestJob = currentCoroutineContext()[Job] ?: return@launch
            if (!isCurrentRequest(request, requestJob)) return@launch
            runCatching {
                when (val target = request.target) {
                    is CatalogTarget.Addon -> fetchCatalogPage(
                        manifestUrl = target.manifestUrl,
                        type = target.contentType,
                        catalogId = target.catalogId,
                        genre = target.genre,
                        skip = requestedSkip.takeIf { it > 0 },
                        forceRefresh = forceRefresh,
                    )

                    is CatalogTarget.CollectionSource -> fetchCollectionSourcePage(
                        target = target,
                        page = requestedSkip.takeIf { it > 0 } ?: 1,
                    )

                    is CatalogTarget.MoreLikeThis -> fetchMoreLikeThisCatalogPage(
                        target = target,
                        page = requestedSkip.takeIf { it > 0 } ?: 1,
                    )

                    is CatalogTarget.Server -> ServerCatalog.page(target, skip = requestedSkip)

                    is CatalogTarget.Library -> error(getString(Res.string.catalog_load_failed))
                }.withUnreleasedFilter(request.hideUnreleasedContent)
            }.fold(
                onSuccess = { page ->
                    if (!isCurrentRequest(request, requestJob)) return@fold

                    val incoming = page.items.withCatalogStableKeys()
                    val selection = synchronized(admissionLock) {
                        if (pageProjection !== projection ||
                            !isCurrentCatalogRequest(activeRequest, request, activeJob, requestJob)
                        ) return@synchronized null
                        projection.select(incoming)
                    } ?: return@fold
                    val supportsPagination = request.target.supportsPagination || page.rawItemCount >= CATALOG_PAGE_SIZE
                    val loadedNewItems = reset || selection.additions.isNotEmpty()
                    val paginationState = nextCatalogPaginationState(
                        supportsPagination = supportsPagination,
                        requestedSkip = requestedSkip,
                        page = page,
                        loadedNewItems = loadedNewItems,
                        consecutiveDuplicatePages = if (reset) 0 else current.consecutiveDuplicatePages,
                    )
                    CustomPosterUrlRepository.ensureLoaded()
                    val posterScreen = when (request.target) {
                        is CatalogTarget.Library -> com.nuvio.app.core.poster.CustomPosterScreen.LIBRARY
                        is CatalogTarget.CollectionSource -> com.nuvio.app.core.poster.CustomPosterScreen.COLLECTIONS
                        else -> com.nuvio.app.core.poster.CustomPosterScreen.HOME
                    }
                    val posterPattern = CustomPosterUrlRepository.patternForScreen(posterScreen)
                    if (!isCurrentRequest(request, requestJob)) return@fold
                    val projectedItems = selection.project(posterPattern)
                    publishPageIfCurrent(
                        request, requestJob, generation, projection, selection, posterPattern, projectedItems,
                        CatalogUiState(
                            items = projectedItems,
                            isLoading = false,
                            nextSkip = paginationState.nextSkip,
                            consecutiveDuplicatePages = paginationState.consecutiveDuplicatePages,
                            errorMessage = null,
                        ),
                    )
                },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    if (!isCurrentRequest(request, requestJob)) return@fold

                    // A continuation did not consume this page. Keep the exact cursor
                    // and loaded rows, but expose a safe localized retry message: provider
                    // error strings can carry configured URLs or request details.
                    val message = if (reset) {
                        error.serverMessage() ?: error.message ?: getString(Res.string.catalog_load_failed)
                    } else {
                        getString(Res.string.catalog_load_failed)
                    }
                    publishIfCurrent(request, requestJob, generation, current.copy(
                        items = if (reset) emptyList() else current.items,
                        isLoading = false,
                        nextSkip = if (reset) null else requestedSkip,
                        errorMessage = message,
                        restoredScrollPosition = null,
                    ))
                },
            )
        }
        activeJob = job
        _uiState.value = loading
        return Admission(previousJob, job)
    }

    // Index and UI snapshot advance together only for the admitted exact page.
    // Poster resolution and constructing immutable chunks happen outside the lock.
    private fun publishPageIfCurrent(
        request: CatalogRequest,
        requestJob: Job,
        generation: Long,
        projection: CatalogPageProjection,
        selection: CatalogPageSelection,
        pattern: String,
        items: CatalogProjectedItems,
        state: CatalogUiState,
    ) {
        val ownedState = state.copy(owner = request.owner, publicationGeneration = generation)
        val lease = synchronized(admissionLock) {
            if (request.routeLifetime?.isOpen() == false || !isCurrentCatalogRequest(activeRequest, request, activeJob, requestJob)) return
            activeRetentionLease
        }
        fun commit() = synchronized(admissionLock) {
            if (request.routeLifetime?.isOpen() != false && activeRetentionLease === lease && pageProjection === projection &&
                _uiState.value.acceptsPublication(request.owner, generation) &&
                isCurrentCatalogRequest(activeRequest, request, activeJob, requestJob) &&
                projection.commit(selection, items, pattern)
            ) {
                acceptedPosterPattern = pattern
                _uiState.value = ownedState
            }
        }
        if (lease == null) commit() else lease.readIfCurrent { commit() }
    }

    private fun publishIfCurrent(
        request: CatalogRequest,
        requestJob: Job,
        generation: Long,
        state: CatalogUiState,
    ) {
        val ownedState = state.copy(owner = request.owner, publicationGeneration = generation)
        val lease = synchronized(admissionLock) {
            if (request.routeLifetime?.isOpen() == false || !isCurrentCatalogRequest(activeRequest, request, activeJob, requestJob)) return
            activeRetentionLease
        }
        fun commit() = synchronized(admissionLock) {
            if (request.routeLifetime?.isOpen() != false && activeRetentionLease === lease && _uiState.value.acceptsPublication(request.owner, generation) &&
                isCurrentCatalogRequest(activeRequest, request, activeJob, requestJob)
            ) {
                _uiState.value = ownedState
            }
        }
        if (lease == null) commit() else lease.readIfCurrent { commit() }
    }

    private fun catalogRequest(target: CatalogTarget, launchId: Long? = null, retainInstalledAddon: Boolean = false, routeOwnerKey: Any? = null, routeLifetime: CatalogRouteLifetime? = null): CatalogRequest =
        CatalogRequest(
            target = target,
            hideUnreleasedContent = HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent,
            launchId = launchId,
            retainInstalledAddon = retainInstalledAddon,
            routeOwnerKey = routeOwnerKey,
            routeLifetime = routeLifetime,
        )
}

private fun CatalogPage.withUnreleasedFilter(hideUnreleasedContent: Boolean): CatalogPage {
    if (!hideUnreleasedContent) return this
    val filteredItems = items.filterReleasedItems(CurrentDateProvider.todayIsoDate())
    return if (filteredItems.size == items.size) this else copy(items = filteredItems)
}

private suspend fun fetchCollectionSourcePage(
    target: CatalogTarget.CollectionSource,
    page: Int,
): CatalogPage {
    CollectionRepository.initialize()
    val source = CollectionRepository.getCollection(target.collectionId)
        ?.folders
        ?.firstOrNull { it.id == target.folderId }
        ?.resolvedSources
        ?.firstOrNull { it.catalogRouteKey() == target.sourceKey }
        ?: error(getString(Res.string.catalog_load_failed))

    return when {
        source.isTmdb -> TmdbCollectionSourceResolver.resolve(source = source, page = page)
        source.isTrakt -> TraktPublicListSourceResolver.resolve(source = source, page = page)
        else -> error(getString(Res.string.catalog_load_failed))
    }
}

private suspend fun fetchMoreLikeThisCatalogPage(
    target: CatalogTarget.MoreLikeThis,
    page: Int,
): CatalogPage {
    val result = when (target.source) {
        MoreLikeThisSource.TRAKT -> TraktRelatedRepository.getRelated(
            itemId = target.itemId,
            itemType = target.itemType,
            page = page,
        )

        MoreLikeThisSource.TMDB -> {
            TmdbSettingsRepository.ensureLoaded()
            TmdbMetadataService.fetchMoreLikeThisPage(
                itemId = target.itemId,
                itemType = target.itemType,
                page = page,
                settings = TmdbSettingsRepository.snapshot(),
            )
        }

        // Installed similar catalogs declare a single optional result, never a paging route.
        MoreLikeThisSource.ADDON -> MoreLikeThisPage()

        MoreLikeThisSource.SIMKL -> {
            if (page > 1) {
                MoreLikeThisPage()
            } else {
                val meta = MetaDetailsRepository.peek(type = target.itemType, id = target.itemId)
                    ?: MetaDetailsRepository.fetch(type = target.itemType, id = target.itemId)
                MoreLikeThisPage(
                    items = meta?.let { details ->
                        SimklRelatedRepository.getRelated(
                            meta = details,
                            fallbackItemId = target.itemId,
                            fallbackItemType = target.itemType,
                        )
                    }.orEmpty(),
                    hasMore = false,
                )
            }
        }
    }
    return CatalogPage(
        items = result.items,
        rawItemCount = result.items.size,
        nextSkip = if (result.hasMore && result.items.isNotEmpty()) page + 1 else null,
    )
}

private data class CatalogRequest(
    val target: CatalogTarget,
    val hideUnreleasedContent: Boolean,
    val launchId: Long? = null,
    val retainInstalledAddon: Boolean = false,
    val routeOwnerKey: Any? = null,
    val routeLifetime: CatalogRouteLifetime? = null,
) {
    val owner = CatalogStateOwner(target, hideUnreleasedContent, launchId)
}

