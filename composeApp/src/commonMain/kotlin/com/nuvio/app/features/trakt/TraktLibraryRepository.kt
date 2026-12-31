package com.nuvio.app.features.trakt

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.RawHttpResponse
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val BASE_URL = "https://api.trakt.tv"
private const val WATCHLIST_KEY = "trakt:watchlist"
private const val PERSONAL_LIST_PREFIX = "trakt:list:"
private const val LIST_FETCH_CONCURRENCY = 3
private const val SNAPSHOT_CACHE_TTL_MS = 60_000L
private const val LIST_TABS_CACHE_TTL_MS = 60_000L
private const val FORCE_REFRESH_DEDUP_MS = 10_000L
private const val MAX_VISIBLE_ERROR_MESSAGE_LENGTH = 240

data class TraktLibraryUiState(
    val listTabs: List<TraktListTab> = emptyList(),
    val entriesByList: Map<String, List<LibraryItem>> = emptyMap(),
    val allItems: List<LibraryItem> = emptyList(),
    val membershipByContent: Map<String, Set<String>> = emptyMap(),
    val isLoading: Boolean = false,
    val hasLoaded: Boolean = false,
    val errorMessage: String? = null,
)

internal fun isCurrentTraktLibraryRequest(
    requestProfileId: Int,
    requestGeneration: Long,
    activeProfileId: Int,
    currentGeneration: Long,
): Boolean =
    requestProfileId == activeProfileId && requestGeneration == currentGeneration

object TraktLibraryRepository {
    private val log = Logger.withTag("TraktLibrary")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _uiState = MutableStateFlow(TraktLibraryUiState())
    val uiState: StateFlow<TraktLibraryUiState> = _uiState.asStateFlow()

    private val stateLock = SynchronizedObject()
    private var profileGeneration = 0L
    private var loadedProfileId: Int? = null
    private var hasLoaded = false
    private val refreshJobMutex = Mutex()
    private val refreshMutex = Mutex()
    private var refreshJob: Job? = null
    private var lastRefreshAtMs: Long = 0L
    private var lastListTabsRefreshAtMs: Long = 0L
    private var lastRefreshAuthStamp: TraktLibraryReadStamp? = null
    private var lastListTabsAuthStamp: TraktLibraryReadStamp? = null
    // In-memory attribution only; legacy on-disk payloads are not account proof.
    private var visibleAuthStamp: TraktLibraryReadStamp? = null

    fun ensureLoaded() {
        val profileId = ProfileRepository.activeProfileId
        val requestGeneration = synchronized(stateLock) {
            if (hasLoaded && loadedProfileId == profileId) null
            else {
                hasLoaded = true
                loadedProfileId = profileId
                profileGeneration
            }
        } ?: return
        loadSnapshotFromDisk(profileId, requestGeneration)
    }

    fun preloadListTabsAsync() {
        if (!TraktAuthRepository.isAuthenticated.value) return
        scope.launch {
            runCatching { preloadListTabs() }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    log.w { "Failed to preload Trakt list tabs: ${error.message}" }
                }
        }
    }

    fun onProfileChanged() {
        synchronized(stateLock) {
            profileGeneration += 1L
            hasLoaded = false
            loadedProfileId = null
            lastRefreshAtMs = 0L
            lastListTabsRefreshAtMs = 0L
            lastRefreshAuthStamp = null
            lastListTabsAuthStamp = null
            visibleAuthStamp = null
            _uiState.value = TraktLibraryUiState()
        }
        ensureLoaded()
    }

    fun clearLocalState() {
        val profileId = ProfileRepository.activeProfileId
        synchronized(stateLock) {
            profileGeneration += 1L
            hasLoaded = false
            loadedProfileId = null
            lastRefreshAtMs = 0L
            lastListTabsRefreshAtMs = 0L
            lastRefreshAuthStamp = null
            lastListTabsAuthStamp = null
            visibleAuthStamp = null
            _uiState.value = TraktLibraryUiState()
            TraktLibraryStorage.savePayload(profileId, "")
        }
    }

    /** Called under the Trakt auth gate only after token installation is decided. */
    internal fun onTraktAuthorizationReplaced(profileId: Int, clearPersistedProjection: Boolean) {
        synchronized(stateLock) {
            if (loadedProfileId == profileId) {
                profileGeneration += 1L
                // The new authorization starts with an empty remote projection;
                // do not reread the previous account's cache in-process.
                hasLoaded = true
                lastRefreshAtMs = 0L
                lastListTabsRefreshAtMs = 0L
                lastRefreshAuthStamp = null
                lastListTabsAuthStamp = null
                visibleAuthStamp = null
                _uiState.value = TraktLibraryUiState()
            }
            if (clearPersistedProjection) {
                try {
                    TraktLibraryStorage.savePayload(profileId, "")
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    log.w { "Unable to clear retired Trakt library projection" }
                }
            }
        }
    }

    private fun currentRequestGeneration(profileId: Int): Long? = synchronized(stateLock) {
        profileGeneration.takeIf { isCurrentRequestLocked(profileId, it) }
    }

    private fun isCurrentRequest(profileId: Int, requestGeneration: Long): Boolean =
        synchronized(stateLock) { isCurrentRequestLocked(profileId, requestGeneration) }

    private fun isCurrentRequestLocked(profileId: Int, requestGeneration: Long): Boolean =
        loadedProfileId == profileId &&
            isCurrentTraktLibraryRequest(
                requestProfileId = profileId,
                requestGeneration = requestGeneration,
                activeProfileId = ProfileRepository.activeProfileId,
                currentGeneration = profileGeneration,
            )

    /** Called under the auth gate then stateLock, before accepting a new read. */
    private fun retireKnownAuthStampLocked(stamp: TraktLibraryReadStamp) {
        if (visibleAuthStamp != null && visibleAuthStamp != stamp) {
            _uiState.value = TraktLibraryUiState()
            lastRefreshAtMs = 0L
            lastListTabsRefreshAtMs = 0L
            lastRefreshAuthStamp = null
            lastListTabsAuthStamp = null
            visibleAuthStamp = null
        }
    }

    private fun updateIfCurrentRequest(
        profileId: Int,
        requestGeneration: Long,
        update: () -> Unit,
    ): Boolean = synchronized(stateLock) {
        if (!isCurrentRequestLocked(profileId, requestGeneration)) false
        else {
            update()
            true
        }
    }

    fun currentListTabs(): List<TraktListTab> = _uiState.value.listTabs

    fun isInAnyList(itemId: String, itemType: String): Boolean {
        val key = contentKey(itemId, itemType)
        return _uiState.value.membershipByContent[key].orEmpty().isNotEmpty()
    }

    suspend fun refreshNow() {
        refresh(force = true)
    }

    suspend fun ensureFresh() {
        refresh(force = false)
    }

    private suspend fun preloadListTabs() {
        ensureLoaded()
        val profileId = ProfileRepository.activeProfileId
        val requestGeneration = currentRequestGeneration(profileId) ?: return
        refreshMutex.withLock {
            if (!isCurrentRequest(profileId, requestGeneration)) return@withLock
            val skip = TraktAuthRepository.readCurrentLibraryStamp(profileId) { stamp ->
                synchronized(stateLock) {
                    if (!isCurrentRequestLocked(profileId, requestGeneration)) false
                    else {
                        retireKnownAuthStampLocked(stamp)
                        traktLibraryTabsMayBeReused(_uiState.value.listTabs.isNotEmpty(), visibleAuthStamp, stamp)
                    }
                }
            } == true
            if (skip) return@withLock

            val authority = TraktAuthRepository.authorizedLibraryRead(profileId) {
                isCurrentRequest(profileId, requestGeneration)
            } ?: return@withLock
            if (!authority.isCurrent() || !isCurrentRequest(profileId, requestGeneration)) return@withLock
            val tabs = fetchListTabs(authority.headers)
            val refreshedAt = TraktPlatformClock.nowEpochMs()
            authority.runIfCurrent {
                updateIfCurrentRequest(profileId, requestGeneration) {
                    retireKnownAuthStampLocked(authority.stamp)
                    visibleAuthStamp = authority.stamp
                    _uiState.value = _uiState.value.copy(listTabs = tabs, errorMessage = null)
                    lastListTabsRefreshAtMs = refreshedAt
                    lastListTabsAuthStamp = authority.stamp
                }
            }
        }
    }

    private suspend fun refresh(force: Boolean) {
        ensureLoaded()
        val profileId = ProfileRepository.activeProfileId
        val requestGeneration = currentRequestGeneration(profileId) ?: return
        refreshMutex.withLock {
            if (!isCurrentRequest(profileId, requestGeneration)) return@withLock
            val now = TraktPlatformClock.nowEpochMs()
            val cacheWindowMs = if (force) FORCE_REFRESH_DEDUP_MS else SNAPSHOT_CACHE_TTL_MS
            val skip = TraktAuthRepository.readCurrentLibraryStamp(profileId) { stamp ->
                synchronized(stateLock) {
                    if (!isCurrentRequestLocked(profileId, requestGeneration)) false else {
                        retireKnownAuthStampLocked(stamp)
                        val current = _uiState.value
                        current.hasLoaded && current.errorMessage == null && lastRefreshAuthStamp == stamp &&
                            now - lastRefreshAtMs <= cacheWindowMs
                    }
                }
            } == true
            if (skip) return@withLock

            val authority = TraktAuthRepository.authorizedLibraryRead(profileId) {
                isCurrentRequest(profileId, requestGeneration)
            }
            if (authority == null) {
                updateIfCurrentRequest(profileId, requestGeneration) {
                    _uiState.value = TraktLibraryUiState()
                    lastRefreshAtMs = 0L
                    lastListTabsRefreshAtMs = 0L
                    lastRefreshAuthStamp = null
                    lastListTabsAuthStamp = null
                    visibleAuthStamp = null
                }
                return@withLock
            }

            var started = false
            authority.runIfCurrent {
                started = updateIfCurrentRequest(profileId, requestGeneration) {
                    retireKnownAuthStampLocked(authority.stamp)
                    visibleAuthStamp = authority.stamp
                    _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
                }
            }
            if (!started) return@withLock

            val result = runCatching {
                fetchSnapshot(authority, profileId, requestGeneration) { partialState, refreshedTabsAt ->
                    authority.runIfCurrent {
                        updateIfCurrentRequest(profileId, requestGeneration) {
                            _uiState.value = partialState.copy(
                                isLoading = true,
                                hasLoaded = true,
                                errorMessage = null,
                            )
                            if (refreshedTabsAt != null) {
                                lastListTabsRefreshAtMs = refreshedTabsAt
                                lastListTabsAuthStamp = authority.stamp
                            }
                        }
                    }
                }
            }
            if (!isCurrentRequest(profileId, requestGeneration)) return@withLock
            if (!authority.isCurrent()) {
                updateIfCurrentRequest(profileId, requestGeneration) {
                    _uiState.value = TraktLibraryUiState()
                    lastRefreshAtMs = 0L
                    lastListTabsRefreshAtMs = 0L
                    lastRefreshAuthStamp = null
                    lastListTabsAuthStamp = null
                    visibleAuthStamp = null
                }
                return@withLock
            }

            result.exceptionOrNull()?.let { error ->
                if (error is CancellationException) throw error
                log.w(error) { "Failed to refresh Trakt library" }
                val errorMessage = traktLibraryLoadErrorMessage(error)
                authority.runIfCurrent {
                    updateIfCurrentRequest(profileId, requestGeneration) {
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            hasLoaded = true,
                            errorMessage = errorMessage,
                        )
                    }
                }
                return@withLock
            }

            val nextState = result.getOrThrow().copy(
                isLoading = false,
                hasLoaded = true,
                errorMessage = null,
            )
            persistSnapshot(nextState, profileId, requestGeneration, now, authority)
        }
    }

    suspend fun getMembershipSnapshot(item: LibraryItem): TraktMembershipSnapshot {
        ensureLoaded()
        if (TraktAuthRepository.isAuthenticated.value) {
            ensureFresh()
        }
        val itemMembership = _uiState.value.membershipByContent[contentKey(item.id, item.type)].orEmpty()
        val map = _uiState.value.listTabs.associate { tab ->
            tab.key to itemMembership.contains(tab.key)
        }
        return TraktMembershipSnapshot(listMembership = map)
    }

    suspend fun applyMembershipChanges(item: LibraryItem, changes: TraktMembershipChanges) {
        ensureLoaded()
        val profileId = ProfileRepository.activeProfileId
        val requestGeneration = currentRequestGeneration(profileId) ?: return
        val headers = TraktAuthRepository.authorizedHeaders(profileId) ?: return
        ensureFresh()
        if (!isCurrentRequest(profileId, requestGeneration)) return

        val current = getMembershipSnapshot(item).listMembership
        if (!isCurrentRequest(profileId, requestGeneration)) return
        val desired = changes.desiredMembership
        val keys = (current.keys + desired.keys).distinct()
        val previousState = _uiState.value

        if (!updateIfCurrentRequest(profileId, requestGeneration) {
                _uiState.value = applyOptimisticMembershipChanges(
                    state = previousState,
                    item = item,
                    desiredMembership = desired,
                )
            }
        ) return

        try {
            for (key in keys) {
                if (!isCurrentRequest(profileId, requestGeneration)) return
                val before = current[key] == true
                val after = desired[key] == true
                if (before == after) continue

                if (key == WATCHLIST_KEY) {
                    if (after) addToWatchlist(headers, item) else removeFromWatchlist(headers, item)
                } else {
                    val listId = key.removePrefix(PERSONAL_LIST_PREFIX)
                    if (listId == key || listId.isBlank()) continue
                    if (after) addToPersonalList(headers, listId, item)
                    else removeFromPersonalList(headers, listId, item)
                }
            }
        } catch (error: Throwable) {
            updateIfCurrentRequest(profileId, requestGeneration) {
                _uiState.value = previousState
            }
            throw error
        }
    }

    private fun applyOptimisticMembershipChanges(
        state: TraktLibraryUiState,
        item: LibraryItem,
        desiredMembership: Map<String, Boolean>,
    ): TraktLibraryUiState {
        if (state.listTabs.isEmpty()) return state

        val contentKey = contentKey(item.id, item.type)
        val currentMembership = state.membershipByContent[contentKey].orEmpty()
        val updatedEntriesByList = state.entriesByList.toMutableMap()
        val keys = (currentMembership + desiredMembership.keys).distinct()

        keys.forEach { listKey ->
            val before = currentMembership.contains(listKey)
            val after = desiredMembership[listKey] == true
            if (before == after) return@forEach

            if (after) {
                val resolvedItem = resolveOptimisticItem(state, item)
                updatedEntriesByList[listKey] = listOf(resolvedItem) +
                    updatedEntriesByList[listKey].orEmpty().filterNot {
                        allContentKeys(it).contains(contentKey)
                    }
            } else {
                updatedEntriesByList[listKey] = updatedEntriesByList[listKey].orEmpty().filterNot {
                    allContentKeys(it).contains(contentKey)
                }
            }
        }

        return rebuildUiState(
            listTabs = state.listTabs,
            entriesByList = updatedEntriesByList,
        )
    }

    private fun resolveOptimisticItem(
        state: TraktLibraryUiState,
        item: LibraryItem,
    ): LibraryItem {
        val itemKey = contentKey(item.id, item.type)
        val existing = state.allItems.firstOrNull {
            allContentKeys(it).contains(itemKey)
        }
        val base = existing ?: item
        val savedAt = base.savedAtEpochMs.takeIf { it > 0L }
            ?: item.savedAtEpochMs.takeIf { it > 0L }
            ?: TraktPlatformClock.nowEpochMs()

        return base.copy(savedAtEpochMs = savedAt)
    }

    private fun rebuildUiState(
        listTabs: List<TraktListTab>,
        entriesByList: Map<String, List<LibraryItem>>,
    ): TraktLibraryUiState = rebuildTraktLibraryUiState(listTabs, entriesByList)

    private suspend fun fetchSnapshot(
        authority: TraktLibraryReadAuthority,
        profileId: Int,
        requestGeneration: Long,
        onPartialState: ((TraktLibraryUiState, Long?) -> Unit)? = null,
    ): TraktLibraryUiState = withContext(Dispatchers.Default) {
        fun isCurrent() = authority.isCurrent() && isCurrentRequest(profileId, requestGeneration)
        fun requireCurrent() {
            if (!isCurrent()) throw CancellationException("Trakt library request retired")
        }
        requireCurrent()
        val now = TraktPlatformClock.nowEpochMs()
        val cachedTabs = _uiState.value.listTabs
        val (lastTabsRefresh, refreshedAuthStamp) = synchronized(stateLock) {
            lastListTabsRefreshAtMs to lastListTabsAuthStamp
        }
        val reuseTabs = cachedTabs.isNotEmpty() &&
            refreshedAuthStamp == authority.stamp &&
            now - lastTabsRefresh <= LIST_TABS_CACHE_TTL_MS
        val allTabs = if (reuseTabs) cachedTabs else fetchListTabs(authority.headers).also { requireCurrent() }

        val entriesByList = fetchEntriesByList(
            headers = authority.headers,
            allTabs = allTabs,
            isCurrent = ::isCurrent,
            onProgress = onPartialState?.let { emitPartial ->
                { partialEntriesByList ->
                    emitPartial(
                        rebuildUiState(
                            listTabs = allTabs,
                            entriesByList = partialEntriesByList,
                        ),
                        now.takeUnless { reuseTabs },
                    )
                }
            },
        )

        requireCurrent()
        rebuildUiState(
            listTabs = allTabs,
            entriesByList = entriesByList,
        )
    }

    private fun loadSnapshotFromDisk(profileId: Int, requestGeneration: Long) {
        if (!isCurrentRequest(profileId, requestGeneration)) return
        // Local credential storage is already initialized by normal profile selection.
        // If this read is first, load it once to distinguish a legacy connected
        // account from an unavailable/replaced authorization before restoring data.
        TraktAuthRepository.ensureLoaded(profileId)
        if (!isCurrentRequest(profileId, requestGeneration)) return
        val observedStamp = TraktAuthRepository.readCurrentLibraryStamp(profileId) { it } ?: return
        val payload = TraktLibraryStorage.loadPayload(profileId).orEmpty().trim()
        if (payload.isBlank()) return

        val cached = runCatching {
            json.decodeFromString<StoredTraktLibraryPayload>(payload)
        }.onFailure {
            log.w { "Failed to parse cached Trakt library payload: ${it.message}" }
        }.getOrNull() ?: return
        if (!cachedTraktLibraryProjectionMatches(cached.libraryCacheBinding, observedStamp)) return

        val state = rebuildUiState(
            listTabs = cached.listTabs,
            entriesByList = cached.entriesByList,
        )
        fun publish() {
            updateIfCurrentRequest(profileId, requestGeneration) {
                visibleAuthStamp = observedStamp
                _uiState.value = state.copy(isLoading = false, errorMessage = null, hasLoaded = true)
            }
        }
        // Connected legacy and bound offline restores are admitted locally,
        // never across an in-process authorization replacement during decode.
        TraktAuthRepository.readCurrentLibraryStamp(profileId) { current ->
            if (current == observedStamp) publish()
        }
    }

    private fun persistSnapshot(
        state: TraktLibraryUiState,
        profileId: Int,
        requestGeneration: Long,
        refreshedAtMs: Long,
        authority: TraktLibraryReadAuthority,
    ) {
        val payload = StoredTraktLibraryPayload(
            listTabs = state.listTabs,
            entriesByList = state.entriesByList,
            libraryCacheBinding = authority.stamp.cacheBinding,
        )
        val encoded = json.encodeToString(payload)
        authority.runIfCurrent {
            updateIfCurrentRequest(profileId, requestGeneration) {
                visibleAuthStamp = authority.stamp
                _uiState.value = state
                TraktLibraryStorage.savePayload(profileId, encoded)
                lastRefreshAtMs = refreshedAtMs
                lastRefreshAuthStamp = authority.stamp
            }
        }
    }

    private suspend fun traktLibraryLoadErrorMessage(error: Throwable): String {
        val fallback = getString(Res.string.trakt_library_load_failed)
        val detail = error.userVisibleMessage()
        return when {
            detail.isBlank() -> fallback
            detail.equals(fallback, ignoreCase = true) -> fallback
            else -> detail
        }
    }

    private fun Throwable.userVisibleMessage(): String {
        val raw = message?.trim()?.takeIf { it.isNotBlank() }
            ?: toString().trim()
        val firstLine = raw.lines().firstOrNull()?.trim().orEmpty()
        return if (firstLine.length <= MAX_VISIBLE_ERROR_MESSAGE_LENGTH) {
            firstLine
        } else {
            firstLine.take(MAX_VISIBLE_ERROR_MESSAGE_LENGTH).trimEnd() + "..."
        }
    }

    private suspend fun fetchListTabs(headers: Map<String, String>): List<TraktListTab> {
        val watchlistTabs = listOf(
            TraktListTab(
                key = WATCHLIST_KEY,
                title = getString(Res.string.trakt_watchlist),
                type = TraktListType.WATCHLIST,
                sortBy = "rank",
                sortHow = "asc",
            ),
        )
        return watchlistTabs + fetchPersonalLists(headers)
    }

    private suspend fun fetchEntriesByList(
        headers: Map<String, String>,
        allTabs: List<TraktListTab>,
        isCurrent: () -> Boolean,
        onProgress: ((Map<String, List<LibraryItem>>) -> Unit)? = null,
    ): Map<String, List<LibraryItem>> = coroutineScope {
        val entriesByList = linkedMapOf<String, List<LibraryItem>>()
        allTabs.forEach { tab ->
            entriesByList[tab.key] = emptyList()
        }
        val listSemaphore = Semaphore(LIST_FETCH_CONCURRENCY)
        val personalTabs = allTabs.filter { it.type == TraktListType.PERSONAL }

        val watchlistDeferred = async {
            listSemaphore.withPermit {
                fetchWatchlistItems(headers, isCurrent)
            }
        }
        val personalEntries = personalTabs.associate { tab ->
            tab.key to async {
                val listId = tab.traktListId?.toString() ?: tab.slug.orEmpty()
                if (listId.isBlank()) {
                    emptyList()
                } else {
                    listSemaphore.withPermit {
                        fetchPersonalListItems(headers, tab, isCurrent)
                    }
                }
            }
        }

        entriesByList[WATCHLIST_KEY] = watchlistDeferred.await()
        onProgress?.invoke(entriesByList.toMap())

        val pendingEntries = personalEntries.toMutableMap()
        while (pendingEntries.isNotEmpty()) {
            val (listKey, listItems) = select<Pair<String, List<LibraryItem>>> {
                pendingEntries.forEach { (key, deferred) ->
                    deferred.onAwait { key to it }
                }
            }
            entriesByList[listKey] = listItems
            pendingEntries.remove(listKey)
            onProgress?.invoke(entriesByList.toMap())
        }

        entriesByList.toMap()
    }

    private suspend fun fetchPersonalLists(headers: Map<String, String>): List<TraktListTab> {
        val payload = getJson(headers = headers, url = "$BASE_URL/users/me/lists")
        val lists = json.decodeFromString<List<TraktListSummaryDto>>(payload)
        return lists
            .filter { it.type.equals("personal", ignoreCase = true) }
            .mapNotNull { list ->
                val traktId = list.ids?.trakt
                val listIdPath = traktId?.toString() ?: list.ids?.slug ?: return@mapNotNull null
                val fallbackTitle = traktId?.let { getString(Res.string.trakt_list_fallback_title, it) }
                    ?: "List $listIdPath"
                TraktListTab(
                    key = "$PERSONAL_LIST_PREFIX$listIdPath",
                    title = list.name?.ifBlank { null } ?: fallbackTitle,
                    type = TraktListType.PERSONAL,
                    traktListId = traktId,
                    slug = list.ids?.slug,
                    description = list.description,
                    privacy = TraktListPrivacy.fromApi(list.privacy),
                    sortBy = list.sortBy,
                    sortHow = list.sortHow,
                )
            }
    }

    private suspend fun fetchWatchlistItems(
        headers: Map<String, String>,
        isCurrent: () -> Boolean,
    ): List<LibraryItem> =
        fetchPagedMediaItems(headers, null, "", isCurrent)
            .mapNotNull(::mapToLibraryItem)
            .sortedByDescending { it.savedAtEpochMs }

    private suspend fun fetchPersonalListItems(
        headers: Map<String, String>,
        tab: TraktListTab,
        isCurrent: () -> Boolean,
    ): List<LibraryItem> {
        val listId = tab.traktListId?.toString() ?: tab.slug.orEmpty()
        if (listId.isBlank()) return emptyList()
        return fetchPagedMediaItems(headers, listId, buildSortQuery(tab.sortBy, tab.sortHow), isCurrent)
            .mapNotNull(::mapToLibraryItem)
            .sortedWith(
                compareBy<LibraryItem> { it.traktRank ?: Int.MAX_VALUE }
                    .thenByDescending { it.savedAtEpochMs },
            )
    }

    private suspend fun fetchPagedMediaItems(
        headers: Map<String, String>,
        listId: String?,
        sortQuery: String,
        isCurrent: () -> Boolean,
    ): List<TraktListItemDto> = try {
        fetchTraktLibraryMediaPages(isCurrent, TraktListItemDto::type) { page ->
            val response = getJsonResponse(
                headers = headers,
                url = "$BASE_URL${traktLibraryMediaPath(listId)}?extended=full,images&page=$page&limit=$TRAKT_LIBRARY_PAGE_LIMIT$sortQuery",
            )
            TraktLibraryPage(json.decodeFromString<List<TraktListItemDto>>(response.body), response.headers)
        }
    } catch (error: TraktLibraryPagingException) {
        throw IllegalStateException(getString(Res.string.trakt_library_load_failed))
    }

    private suspend fun getJson(headers: Map<String, String>, url: String): String =
        getJsonResponse(headers, url).body

    private suspend fun getJsonResponse(
        headers: Map<String, String>,
        url: String,
    ): RawHttpResponse {
        val response = httpRequestRaw(
            method = "GET",
            url = url,
            headers = mapOf("Accept" to "application/json") + headers,
            body = "",
            followRedirects = true,
        )
        if (response.status !in 200..299) {
            throw IllegalStateException(errorMessageForStatus(response.status, localizedString(Res.string.trakt_error_request_failed)))
        }
        if (response.body.isBlank()) {
            throw IllegalStateException(localizedString(Res.string.trakt_error_empty_response))
        }
        return response
    }

    private suspend fun postJson(
        url: String,
        body: String,
        headers: Map<String, String>,
    ): RawHttpResponse {
        val response = httpRequestRaw(
            method = "POST",
            url = url,
            headers = mapOf(
                "Accept" to "application/json",
                "Content-Type" to "application/json",
            ) + headers,
            body = body,
            followRedirects = true,
        )
        if (response.status !in 200..299) {
            throw IllegalStateException(errorMessageForStatus(response.status, localizedString(Res.string.trakt_error_request_failed)))
        }
        return response
    }

    private fun buildSortQuery(sortBy: String?, sortHow: String?): String = buildString {
        sortBy?.takeIf { it.isNotBlank() }?.let { append("&sort_by=").append(it) }
        sortHow?.takeIf { it.isNotBlank() }?.let { append("&sort_how=").append(it) }
    }

    private suspend fun addToWatchlist(headers: Map<String, String>, item: LibraryItem) {
        val body = buildMutationBody(item)
        val response = postJson(
            url = "$BASE_URL/sync/watchlist",
            body = body,
            headers = headers,
        )
        if (!isSuccessfulAddResponse(response.body)) {
            throw IllegalStateException(errorMessageForStatus(response.status, localizedString(Res.string.trakt_error_add_watchlist_failed)))
        }
    }

    private suspend fun removeFromWatchlist(headers: Map<String, String>, item: LibraryItem) {
        val body = buildMutationBody(item)
        postJson(
            url = "$BASE_URL/sync/watchlist/remove",
            body = body,
            headers = headers,
        )
    }

    private suspend fun addToPersonalList(headers: Map<String, String>, listId: String, item: LibraryItem) {
        val body = buildMutationBody(item)
        val response = postJson(
            url = "$BASE_URL/users/me/lists/$listId/items",
            body = body,
            headers = headers,
        )
        if (!isSuccessfulAddResponse(response.body)) {
            throw IllegalStateException(errorMessageForStatus(response.status, localizedString(Res.string.trakt_error_add_list_failed)))
        }
    }

    private suspend fun removeFromPersonalList(headers: Map<String, String>, listId: String, item: LibraryItem) {
        val body = buildMutationBody(item)
        postJson(
            url = "$BASE_URL/users/me/lists/$listId/items/remove",
            body = body,
            headers = headers,
        )
    }

    private suspend fun buildMutationBody(item: LibraryItem): String {
        val type = normalizeType(item.type)
        val ids = resolveIds(item)
        if (!ids.hasAnyId()) {
            throw IllegalStateException(localizedString(Res.string.trakt_error_missing_ids))
        }

        val request = if (type == "movie") {
            TraktListItemsMutationRequestDto(
                movies = listOf(
                    TraktListMovieRequestItemDto(
                        title = item.name,
                        year = extractYear(item.releaseInfo),
                        ids = ids,
                    ),
                ),
            )
        } else {
            TraktListItemsMutationRequestDto(
                shows = listOf(
                    TraktListShowRequestItemDto(
                        title = item.name,
                        year = extractYear(item.releaseInfo),
                        ids = ids,
                    ),
                ),
            )
        }
        return json.encodeToString(request)
    }

    private fun resolveIds(item: LibraryItem): TraktIdsDto {
        val parsed = parseTraktContentIds(item.id)

        return TraktIdsDto(
            imdb = item.imdbId ?: parsed.imdb,
            tmdb = item.tmdbId ?: parsed.tmdb,
            trakt = item.traktId ?: parsed.trakt,
        )
    }

    private fun mapToLibraryItem(item: TraktListItemDto): LibraryItem? {
        val movie = item.movie
        val show = item.show
        val type = when (item.type?.lowercase()) {
            "movie" -> "movie"
            "show" -> "series"
            else -> return null
        }
        val media = when (type) {
            "movie" -> movie
            else -> show
        } ?: return null
        val ids = media.ids

        val fallbackId = when {
            ids?.trakt != null -> "trakt:${ids.trakt}"
            item.id != null -> "trakt-item:${item.id}"
            !media.title.isNullOrBlank() -> "${type}:${media.title.lowercase()}:${media.year ?: 0}"
            else -> null
        } ?: return null

        val id = normalizeTraktContentId(
            ids?.toExternalIds(),
            fallback = fallbackId,
        ).takeIf { it.isNotBlank() }
            ?: return null

        val poster = media.images.traktBestPosterUrl()
        val banner = media.images.traktBestBackdropUrl()
        val logo = media.images.traktBestLogoUrl()

        val savedAt = item.listedAt
            ?.takeIf { it.isNotBlank() }
            ?.let(TraktPlatformClock::parseIsoDateTimeToEpochMs)
            ?: TraktPlatformClock.nowEpochMs()

        return LibraryItem(
            id = id,
            type = type,
            name = media.title?.ifBlank { id } ?: id,
            poster = poster,
            banner = banner,
            logo = logo,
            description = media.overview,
            releaseInfo = media.year?.toString(),
            imdbRating = media.rating?.toString(),
            genres = media.genres.orEmpty(),
            traktRank = item.rank,
            imdbId = ids?.imdb?.takeIf { it.isNotBlank() },
            tmdbId = ids?.tmdb,
            traktId = ids?.trakt,
            savedAtEpochMs = savedAt,
        )
    }

    private fun contentKey(itemId: String, itemType: String): String =
        traktLibraryContentKey(itemId, itemType)

    private fun allContentKeys(entry: LibraryItem): Set<String> =
        traktLibraryAllContentKeys(entry)

    private fun isSuccessfulAddResponse(body: String): Boolean {
        if (body.isBlank()) return false
        val parsed = runCatching {
            json.decodeFromString<TraktListItemsMutationResponseDto>(body)
        }.getOrNull() ?: return false
        val added = parsed.added
        val existing = parsed.existing
        val addCount = (added?.movies ?: 0) + (added?.shows ?: 0) + (added?.seasons ?: 0) + (added?.episodes ?: 0)
        val existingCount = (existing?.movies ?: 0) + (existing?.shows ?: 0) + (existing?.seasons ?: 0) + (existing?.episodes ?: 0)
        return addCount > 0 || existingCount > 0
    }

    private fun localizedString(resource: StringResource): String = runBlocking { getString(resource) }

    private fun errorMessageForStatus(status: Int, defaultMessage: String): String =
        when (status) {
            401, 403 -> localizedString(Res.string.trakt_error_authorization_expired)
            404 -> localizedString(Res.string.trakt_error_list_not_found)
            420 -> localizedString(Res.string.trakt_error_list_limit_reached)
            429 -> localizedString(Res.string.trakt_error_rate_limit_reached)
            else -> "$defaultMessage ($status)"
        }

    private fun normalizeType(type: String): String = normalizeTraktLibraryType(type)

    private fun extractYear(releaseInfo: String?): Int? {
        if (releaseInfo.isNullOrBlank()) return null
        val yearText = Regex("(19|20)\\d{2}").find(releaseInfo)?.value ?: return null
        return yearText.toIntOrNull()
    }

    private fun TraktIdsDto.hasAnyId(): Boolean =
        trakt != null || !imdb.isNullOrBlank() || tmdb != null

    private fun TraktIdsDto.toExternalIds(): TraktExternalIds =
        TraktExternalIds(
            trakt = trakt,
            imdb = imdb,
            tmdb = tmdb,
        )
}

@Serializable
internal data class StoredTraktLibraryPayload(
    val listTabs: List<TraktListTab> = emptyList(),
    val entriesByList: Map<String, List<LibraryItem>> = emptyMap(),
    val libraryCacheBinding: String? = null,
)

@Serializable
private data class TraktListSummaryDto(
    val name: String? = null,
    val description: String? = null,
    val privacy: String? = null,
    val type: String? = null,
    @SerialName("sort_by") val sortBy: String? = null,
    @SerialName("sort_how") val sortHow: String? = null,
    val ids: TraktListIdsDto? = null,
)

@Serializable
private data class TraktListIdsDto(
    val trakt: Long? = null,
    val slug: String? = null,
)

@Serializable
private data class TraktListItemDto(
    val rank: Int? = null,
    val id: Long? = null,
    @SerialName("listed_at") val listedAt: String? = null,
    val type: String? = null,
    val movie: TraktMediaDto? = null,
    val show: TraktMediaDto? = null,
)

@Serializable
private data class TraktMediaDto(
    val title: String? = null,
    val year: Int? = null,
    val ids: TraktIdsDto? = null,
    val overview: String? = null,
    val rating: Double? = null,
    val genres: List<String>? = null,
    val images: TraktImagesDto? = null,
)

@Serializable
private data class TraktIdsDto(
    val trakt: Int? = null,
    val imdb: String? = null,
    val tmdb: Int? = null,
)

@Serializable
private data class TraktListItemsMutationRequestDto(
    val movies: List<TraktListMovieRequestItemDto>? = null,
    val shows: List<TraktListShowRequestItemDto>? = null,
)

@Serializable
private data class TraktListItemsMutationResponseDto(
    val added: TraktListMutationCountDto? = null,
    val existing: TraktListMutationCountDto? = null,
    val deleted: TraktListMutationCountDto? = null,
)

@Serializable
private data class TraktListMutationCountDto(
    val movies: Int? = null,
    val shows: Int? = null,
    val seasons: Int? = null,
    val episodes: Int? = null,
)

@Serializable
private data class TraktListMovieRequestItemDto(
    val title: String? = null,
    val year: Int? = null,
    val ids: TraktIdsDto? = null,
)

@Serializable
private data class TraktListShowRequestItemDto(
    val title: String? = null,
    val year: Int? = null,
    val ids: TraktIdsDto? = null,
)
