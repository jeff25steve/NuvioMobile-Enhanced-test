package com.nuvio.app.features.library

import co.touchlab.kermit.Logger
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.tracking.ensureTrackingProvidersRegistered
import com.nuvio.app.features.addons.ADDON_LIBRARY_RESOURCE
import com.nuvio.app.features.addons.AddonEventDispatcher
import com.nuvio.app.features.addons.AddonLibraryAction
import com.nuvio.app.features.library.sync.LibrarySyncAdapter
import com.nuvio.app.features.library.sync.SupabaseLibrarySyncAdapter
import com.nuvio.app.features.library.sync.consumeCursorPages
import com.nuvio.app.features.library.sync.libraryDeltaPageSize
import com.nuvio.app.features.library.sync.librarySnapshotPageSize
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.features.servers.ServerItemRef
import com.nuvio.app.features.tracking.TrackingLibraryProvider
import com.nuvio.app.features.tracking.TrackingLibraryTab
import com.nuvio.app.features.tracking.TrackingLibraryTabKind
import com.nuvio.app.features.tracking.TrackingMembershipApplyResult
import com.nuvio.app.features.tracking.TrackingMembershipResolution
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.TrackingProviderRegistry
import com.nuvio.app.features.tracking.TrackingRefreshIntent
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.tracking.supportsContentType
import com.nuvio.app.features.tracking.effectiveLibrarySourceMode as resolveEffectiveLibrarySourceMode
import com.nuvio.app.features.tracking.providerId
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.library_local_tab_title
import nuvio.composeapp.generated.resources.library_server_title_unsupported
import nuvio.composeapp.generated.resources.library_other
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

internal data class LibraryContentProjection(
    val items: List<LibraryItem>,
    val sections: List<LibrarySection>,
)

internal class LibraryContentProjectionCache {
    private val lock = SynchronizedObject()
    private var cachedToken: LibraryProfileToken? = null
    private var cachedContentRevision = Long.MIN_VALUE
    private var cachedProjection: LibraryContentProjection? = null

    fun getOrCreate(
        snapshot: LibraryLocalSnapshot,
        create: (List<LibraryItem>) -> LibraryContentProjection,
    ): LibraryContentProjection {
        val cached = synchronized(lock) {
            cachedProjection?.takeIf {
                cachedToken == snapshot.token && cachedContentRevision == snapshot.contentRevision
            }
        }
        if (cached != null) return cached

        val created = create(snapshot.items)
        return synchronized(lock) {
            cachedProjection?.takeIf {
                cachedToken == snapshot.token && cachedContentRevision == snapshot.contentRevision
            } ?: created.also { projection ->
                cachedToken = snapshot.token
                cachedContentRevision = snapshot.contentRevision
                cachedProjection = projection
            }
        }
    }
}

object LibraryRepository {
    private const val pushDebounceMs = 500L

    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val log = Logger.withTag("LibraryRepository")

    private val localContentProjectionCache = LibraryContentProjectionCache()
    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private val localState = LibraryLocalState()
    private val loadLock = SynchronizedObject()
    private val nuvioSyncMutex = Mutex()
    private val persistenceLock = SynchronizedObject()
    private val persistenceQueue = Channel<LibraryLocalSnapshot>(Channel.UNLIMITED)
    private val pushRetryLock = SynchronizedObject()
    private var pendingPushRetryJob: Job? = null
    private val lastPersistedRevisionByProfile = mutableMapOf<Int, Long>()
    private var failedLoadProfileId: Int? = null
    internal var syncAdapter: LibrarySyncAdapter = SupabaseLibrarySyncAdapter

    init {
        syncScope.launch {
            for (snapshot in persistenceQueue) persistSnapshotOnWorker(snapshot)
        }
        ensureTrackingProvidersRegistered()
        syncScope.launch {
            TrackingProviderRegistry.connectedProviderIds.collectLatest {
                TrackingProviderRegistry.connectedLibraryProviders().forEach(TrackingLibraryProvider::prepare)
                activeLibraryProvider()?.let { provider ->
                    refreshLibraryProvider(
                        provider = provider,
                        reason = "connection state change",
                        intent = provider.connectionRefreshIntent,
                    )
                }
                publish()
            }
        }
        syncScope.launch {
            TrackingSettingsRepository.uiState
                .map { it.librarySourceMode }
                .distinctUntilChanged()
                .collectLatest {
                    publish()
                    activeLibraryProvider()?.let { provider ->
                        provider.prepare()
                        refreshLibraryProviderAsync(provider)
                    }
                }
        }
        TrackingProviderRegistry.libraryProviders().forEach { provider ->
            syncScope.launch {
                provider.changes.collectLatest {
                    if (TrackingProviderRegistry.isAuthenticated(provider.providerId)) {
                        publish()
                    }
                }
            }
        }
        syncScope.launch {
            kotlinx.coroutines.flow.combine(
                CustomPosterUrlRepository.pattern,
                CustomPosterUrlRepository.enabledScreens
            ) { _, _ -> Unit }
                .distinctUntilChanged()
                .drop(1)
                .collectLatest { publish() }
        }

        // Replay disk-persisted mutations as soon as the authenticated account is ready.
        syncScope.launch {
            AuthRepository.state.collect { auth ->
                if (auth is AuthState.Authenticated && !auth.isAnonymous) pushPendingLocalChanges(force = true)
            }
        }
        syncScope.launch {
            NetworkStatusRepository.uiState
                .map { it.condition }
                .distinctUntilChanged()
                .collect { condition ->
                    if (condition == NetworkCondition.Online) pushPendingLocalChanges(force = true)
                }
        }
    }

    /**
     * Read-only local content revision for consumers that must not initialise Library sync.
     * A null value means this repository has not loaded the profile in memory yet.
     */
    internal fun voiceSearchSnapshot(profileId: Int): LibraryLocalSnapshot? {
        val snapshot = localState.snapshot()
        return snapshot.takeIf { it.hasLoaded && it.token.profileId == profileId }
    }

    internal fun voiceSearchContentRevision(profileId: Int): Long? =
        voiceSearchSnapshot(profileId)?.contentRevision

    /** Load local Library storage off the caller thread before starting provider refreshes. */
    suspend fun ensureLoadedAsync() {
        ensureTrackingProvidersRegistered()
        TrackingProviderRegistry.ensureLoaded()
        TrackingSettingsRepository.ensureLoaded()
        TrackingProviderRegistry.libraryProviders().forEach(TrackingLibraryProvider::ensureLoaded)
        withContext(Dispatchers.Default) {
            while (true) {
                val profileId = ProfileRepository.activeProfileId
                val snapshot = localState.snapshot()
                if (snapshot.hasLoaded && snapshot.token.profileId == profileId) break
                if (failedLoadProfileId == profileId || !loadFromDisk(profileId)) break
            }
        }
        TrackingProviderRegistry.connectedLibraryProviders().forEach(TrackingLibraryProvider::prepare)
        activeLibraryProvider()?.let(::refreshLibraryProviderAsync)
        pushPendingLocalChanges()
    }

    fun ensureLoaded() {
        ensureTrackingProvidersRegistered()
        TrackingProviderRegistry.ensureLoaded()
        TrackingSettingsRepository.ensureLoaded()
        TrackingProviderRegistry.libraryProviders().forEach(TrackingLibraryProvider::ensureLoaded)
        while (true) {
            val activeProfileId = ProfileRepository.activeProfileId
            val snapshot = localState.snapshot()
            if (snapshot.hasLoaded && snapshot.token.profileId == activeProfileId) break
            if (failedLoadProfileId == activeProfileId || !loadFromDisk(activeProfileId)) break
        }
        TrackingProviderRegistry.connectedLibraryProviders().forEach(TrackingLibraryProvider::prepare)
        activeLibraryProvider()?.let(::refreshLibraryProviderAsync)
        pushPendingLocalChanges()
    }

    private fun pushPendingLocalChanges(force: Boolean = false) {
        val snapshot = localState.snapshot()
        if (
            !snapshot.hasLoaded ||
            !snapshot.hasPendingPush ||
            snapshot.token.profileId != ProfileRepository.activeProfileId
        ) return
        val retryAlreadyScheduled = synchronized(pushRetryLock) {
            pendingPushRetryJob?.isActive == true
        }
        if (!force && retryAlreadyScheduled) return
        pushToServer(snapshot, delayMs = 0L)
    }

    private fun cancelPendingPushRetry() {
        val retry = synchronized(pushRetryLock) {
            pendingPushRetryJob.also { pendingPushRetryJob = null }
        }
        retry?.cancel()
    }

    private fun schedulePendingPushRetry(snapshot: LibraryLocalSnapshot, attempt: Int) {
        if (NetworkStatusRepository.uiState.value.isOfflineLike) return
        var retryJob: Job? = null
        retryJob = syncScope.launch(start = CoroutineStart.LAZY) {
            delay(libraryPushRetryDelayMs(attempt))
            synchronized(pushRetryLock) {
                if (pendingPushRetryJob === retryJob) pendingPushRetryJob = null
            }
            val latest = localState.snapshot()
            if (
                latest.token != snapshot.token ||
                !latest.hasPendingPush ||
                ProfileRepository.activeProfileId != snapshot.token.profileId
            ) return@launch
            pushToServer(latest, delayMs = 0L, retryAttempt = attempt)
        }
        val previous = synchronized(pushRetryLock) {
            pendingPushRetryJob.also { pendingPushRetryJob = retryJob }
        }
        previous?.cancel()
        retryJob?.start()
    }

    fun onProfileChanged(profileId: Int) {
        val current = localState.snapshot()
        if (profileId == current.token.profileId && current.hasLoaded) return

        if (!loadFromDisk(profileId)) return
        TrackingProviderRegistry.libraryProviders().forEach(TrackingLibraryProvider::onProfileChanged)
        TrackingProviderRegistry.connectedLibraryProviders().forEach(TrackingLibraryProvider::prepare)
        activeLibraryProvider()?.let(::refreshLibraryProviderAsync)
        pushPendingLocalChanges()
    }

    fun retryLocalStorageLoad() {
        val profileId = ProfileRepository.activeProfileId
        if (failedLoadProfileId != profileId) return
        failedLoadProfileId = null
        _uiState.value = LibraryUiState()
        loadFromDisk(profileId)
    }

    fun clearLocalState() {
        cancelPendingPushRetry()
        val transition = synchronized(loadLock) { localState.reset() }
        failedLoadProfileId = null
        transition.detachedPushJob?.cancel()
        TrackingProviderRegistry.libraryProviders().forEach(TrackingLibraryProvider::clearLocalState)
        _uiState.value = LibraryUiState()
    }

    internal fun runAccountStorageWipe(wipeStorage: () -> Unit) {
        cancelPendingPushRetry()
        synchronized(loadLock) {
            val transition = localState.reset()
            failedLoadProfileId = null
            transition.detachedPushJob?.cancel()
            synchronized(persistenceLock) {
                try {
                    wipeStorage()
                } finally {
                    lastPersistedRevisionByProfile.clear()
                    LibraryStorageRevisionCache.clear()
                }
            }
        }
    }

    private fun loadFromDisk(profileId: Int): Boolean {
        if (localState.snapshot().token.profileId != profileId) cancelPendingPushRetry()
        var shouldPublish = false
        val loaded = synchronized(loadLock) {
            if (ProfileRepository.activeProfileId != profileId) return@synchronized false
            val current = localState.snapshot()
            if (current.hasLoaded && current.token.profileId == profileId) {
                return@synchronized true
            }

            val transition = localState.beginProfileLoad(profileId)
            transition.detachedPushJob?.cancel()
            shouldPublish = completeLoadFromDisk(transition.snapshot.token)
            shouldPublish
        }
        if (shouldPublish) publish()
        return loaded
    }

    private fun completeLoadFromDisk(token: LibraryProfileToken): Boolean {
        val decoded = try {
            val payload = LibraryStorage.loadPayload(token.profileId).orEmpty().trim()
            LibraryStoragePayloadCodec.decodeResult(payload)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            LibraryPayloadDecodeResult(payload = null, error = error)
        }
        val storedPayload = decoded.payload

        if (!decoded.isValid) {
            log.e(decoded.error) {
                "Stored Library payload is corrupted; preserving the original data and refusing to replace it " +
                    "profile=${token.profileId}"
            }
            // Keep the repository in a recoverable, not-loaded state. Publishing a synthetic empty
            // Library here could make a later save overwrite the only copy of user data.
            failedLoadProfileId = token.profileId
            if (effectiveLibrarySourceMode() == LibrarySourceMode.LOCAL) {
                _uiState.value = LibraryUiState(
                    isLoaded = true,
                    isLoading = false,
                    storedDataCorrupted = true,
                )
            }
            return false
        }

        failedLoadProfileId = null
        val validPayload = requireNotNull(storedPayload)
        return localState.completeProfileLoad(
            token = token,
            activeProfileId = ProfileRepository.activeProfileId,
            items = validPayload.items,
            deltaCursorEventId = validPayload.deltaCursorEventId,
            deltaInitialized = validPayload.deltaInitialized,
            pendingUpsertKeys = validPayload.pendingUpsertKeys,
            pendingDeleteKeys = validPayload.pendingDeleteKeys,
            persistedContentRevision = validPayload.contentRevision,
        ) != null
    }

    suspend fun pullFromServer(
        profileId: Int,
        refreshIntent: TrackingRefreshIntent = TrackingRefreshIntent.AUTOMATIC,
    ) {
        val operationToken = activeOperationToken(profileId) ?: run {
            log.d { "Skipping library pull for inactive profile $profileId" }
            return
        }

        activeLibraryProvider()?.let { provider ->
            refreshLibraryProvider(
                provider = provider,
                reason = "explicit pull",
                intent = refreshIntent,
            )
            if (!isActiveOperation(operationToken)) return
            publish()
            return
        }

        nuvioSyncMutex.withLock {
            val serializedToken = activeOperationToken(profileId) ?: return@withLock
            val pullSnapshot = localState.markPullStarted(serializedToken) ?: return@withLock

            try {
                if (!pullSnapshot.deltaInitialized) {
                    val cursorBeforeSnapshot = syncAdapter.getDeltaCursor(profileId)
                    val serverItems = syncAdapter.pullSnapshot(
                        profileId = profileId,
                        pageSize = librarySnapshotPageSize,
                    )
                    val applyResult = localState.applyServerItems(
                        pullSnapshot = pullSnapshot,
                        serverItems = serverItems,
                        cursorEventId = cursorBeforeSnapshot,
                    ) ?: return@withLock
                    persist(applyResult.snapshot)
                    publish()
                    if (applyResult.preservedLocalItems) {
                        log.i {
                            "Merged pending local library changes during snapshot bootstrap " +
                                "profile=$profileId items=${applyResult.snapshot.items.size}"
                        }
                    }
                }
                pullLibraryDelta(serializedToken, profileId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                log.e(error) { "Failed to pull library from server" }
            }
        }
    }

    private suspend fun pullLibraryDelta(
        token: LibraryProfileToken,
        profileId: Int,
    ) {
        val initialSnapshot = localState.snapshot()
        if (initialSnapshot.token != token) return
        consumeCursorPages(
            initialCursor = initialSnapshot.deltaCursorEventId,
            pageSize = libraryDeltaPageSize,
            fetchPage = { cursor, limit ->
                if (isActiveOperation(token)) {
                    syncAdapter.pullDelta(
                        profileId = profileId,
                        sinceEventId = cursor,
                        limit = limit,
                    )
                } else {
                    emptyList()
                }
            },
            applyPage = { events, cursor ->
                if (!isActiveOperation(token)) {
                    null
                } else {
                    val snapshot = localState.applyDeltaEvents(token, events)
                    val nextCursor = snapshot?.deltaCursorEventId
                    if (snapshot == null || nextCursor == null || nextCursor <= cursor) {
                        if (snapshot != null && nextCursor != null && nextCursor <= cursor) {
                            log.w {
                                "Stopping library delta page at cursor=$cursor because the page made no cursor progress"
                            }
                        }
                        // An unsupported event deliberately leaves the cursor unchanged. Stop
                        // this page loop so the same event can be retried after client support
                        // is added, rather than tripping the paging progress assertion.
                        null
                    } else {
                        persist(snapshot)
                        publish()
                        nextCursor
                    }
                }
            },
        )
    }

    private fun activeOperationToken(profileId: Int): LibraryProfileToken? {
        if (ProfileRepository.activeProfileId != profileId) return null
        if (!loadFromDisk(profileId)) return null
        return localState.currentTokenIfLoaded(profileId)
            ?.takeIf { ProfileRepository.activeProfileId == profileId }
    }

    private fun isActiveOperation(token: LibraryProfileToken): Boolean =
        localState.isCurrent(token) && ProfileRepository.activeProfileId == token.profileId

    suspend fun toggleSaved(
        item: LibraryItem,
        confirmedRemovalProviders: Set<TrackingProviderId> = emptySet(),
    ): TrackingMembershipApplyResult = withAddonLibraryEvent(item.id, item.type) {
        toggleSavedInternal(item, confirmedRemovalProviders)
    }

    private suspend fun toggleSavedInternal(
        item: LibraryItem,
        confirmedRemovalProviders: Set<TrackingProviderId>,
    ): TrackingMembershipApplyResult {
        ensureLoaded()

        activeLibraryProvider()?.let { provider ->
            if (item.isServerItem) throw IllegalStateException(getString(Res.string.library_server_title_unsupported))
            val providerMembership = provider.membership(item)
            val desiredMembership = provider.toggledDefaultMembership(providerMembership)
            log.i {
                "toggleSaved routed to ${provider.providerId.storageId} library source " +
                    "item=${item.id} type=${item.type} profile=${localState.snapshot().token.profileId}"
            }
            return applyMembershipChanges(
                item = item,
                desiredMembership = desiredMembership,
                confirmedRemovalProviders = confirmedRemovalProviders,
                targetProviderIds = setOf(provider.providerId),
                updateLocal = false,
            )
        }

        return toggleLocalSavedInternal(item)
    }

    fun toggleLocalSaved(item: LibraryItem) {
        ensureLoaded()
        if (!localState.snapshot().hasLoaded) return
        withAddonLibraryEvent(item.id, item.type) {
            toggleLocalSavedInternal(item)
        }
    }

    private fun toggleLocalSavedInternal(item: LibraryItem): TrackingMembershipApplyResult {
        if (!localState.snapshot().hasLoaded) return TrackingMembershipApplyResult()
        val result = localState.toggle(
            item.copy(savedAtEpochMs = LibraryClock.nowEpochMs()),
        )
        if (result.isSaved) {
            log.i {
                "Saving local library item item=${item.id} type=${item.type} " +
                    "profile=${result.snapshot.token.profileId}"
            }
        } else {
            log.i {
                "Removing local library item id=${item.id} type=${item.type} " +
                    "profile=${result.snapshot.token.profileId}"
            }
        }
        persist(result.snapshot)
        publish()
        pushToServer(result.snapshot)
        return TrackingMembershipApplyResult()
    }

    fun save(item: LibraryItem) {
        ensureLoaded()
        if (!localState.snapshot().hasLoaded) return
        val snapshot = localState.upsert(item.copy(savedAtEpochMs = LibraryClock.nowEpochMs()))
        log.i {
            "Saving local library item item=${item.id} type=${item.type} profile=${snapshot.token.profileId}"
        }
        persist(snapshot)
        publish()
        pushToServer(snapshot)
    }

    fun remove(id: String) {
        ensureLoaded()
        if (!localState.snapshot().hasLoaded) return
        val removedType = if (AddonEventDispatcher.hasEnabledAddonFor(ADDON_LIBRARY_RESOURCE)) savedItem(id)?.type else null
        val result = localState.removeById(id)
        if (result.affectedCount > 0) {
            removedType?.let { type ->
                AddonEventDispatcher.library(type = type, id = id, action = AddonLibraryAction.LIBRARY_REMOVE)
            }
            log.i {
                "Removing local library item id=$id profile=${result.snapshot.token.profileId} " +
                    "removed=${result.affectedCount}"
            }
            persist(result.snapshot)
            publish()
            pushToServer(result.snapshot)
        }
    }

    private fun remove(id: String, type: String) {
        ensureLoaded()
        if (!localState.snapshot().hasLoaded) return
        val result = localState.remove(id, type)
        if (result.affectedCount > 0) {
            log.i {
                "Removing local library item id=$id type=$type profile=${result.snapshot.token.profileId}"
            }
            persist(result.snapshot)
            publish()
            pushToServer(result.snapshot)
        }
    }

    fun isSaved(id: String, type: String? = null): Boolean {
        ensureLoaded()

        activeLibraryProvider()?.let { provider -> return provider.contains(id, type) }

        return if (type != null) {
            localState.contains(id, type)
        } else {
            localState.containsId(id)
        }
    }

    fun membershipLookup(): LibraryMembershipLookup {
        ensureLoaded()
        activeLibraryProvider()?.let { provider ->
            return LibraryMembershipLookup { itemId, itemType -> provider.contains(itemId, itemType) }
        }
        return LibraryMembershipLookup { itemId, itemType -> localState.contains(itemId, itemType) }
    }

    fun savedItem(id: String): LibraryItem? {
        ensureLoaded()

        activeLibraryProvider()?.let { provider -> return provider.find(id) }

        return localState.findById(id)
    }

    fun libraryListTabs(item: LibraryItem? = null): List<TrackingLibraryTab> =
        libraryTabsWithLocal(
            TrackingProviderRegistry.connectedLibraryProviders()
                .flatMap { provider -> provider.snapshot().tabs },
        ).filter { tab ->
            item == null || (tab.supportsContentType(item.type) && (!item.isServerItem || tab.providerId == null))
        }

    internal fun listManagementContext(): LibraryManagementContext? {
        val source = effectiveLibrarySourceMode()
        val provider = activeLibraryProvider(source) ?: return null
        if (provider.listManager == null) return null
        val account = TrackingProviderRegistry.authProvider(provider.providerId) ?: return null
        return LibraryManagementContext(ProfileRepository.activeProfileId, source, account.accountGeneration)
    }

    internal fun listManager(context: LibraryManagementContext): com.nuvio.app.features.tracking.TrackingListManager {
        check(context == listManagementContext()) { "Library account changed" }
        return requireNotNull(activeLibraryProvider(context.source)?.listManager)
    }

    suspend fun getMembershipSnapshot(item: LibraryItem): Map<String, Boolean> {
        ensureLoaded()
        val localSnapshot = localState.snapshot()
        val localItem = localSnapshot.items.firstOrNull { saved -> saved.id == item.id && saved.type == item.type }
        val inLocal = localItem != null
        val memberships = linkedMapOf<String, Boolean>()
        if (!item.isServerItem) {
            TrackingProviderRegistry.connectedLibraryProviders().forEach { provider ->
                memberships += provider.membership(item)
            }
        }
        return libraryMembershipWithLocal(inLocal = inLocal, providerMembership = memberships)
            .toMutableMap()
            .apply {
                putAll(localLibraryMembership(localItem?.effectiveStatus))
            }
    }

    suspend fun applyMembershipChanges(
        item: LibraryItem,
        desiredMembership: Map<String, Boolean>,
        confirmedRemovalProviders: Set<TrackingProviderId> = emptySet(),
    ): TrackingMembershipApplyResult = withAddonLibraryEvent(item.id, item.type) {
        applyMembershipChanges(
            item = item,
            desiredMembership = desiredMembership,
            confirmedRemovalProviders = confirmedRemovalProviders,
            targetProviderIds = null,
            updateLocal = true,
        )
    }

    private inline fun <T> withAddonLibraryEvent(id: String, type: String, mutation: () -> T): T {
        if (!AddonEventDispatcher.hasEnabledAddonFor(ADDON_LIBRARY_RESOURCE)) return mutation()
        val wasSaved = isSaved(id, type)
        val result = mutation()
        val isSavedNow = isSaved(id, type)
        if (wasSaved != isSavedNow) {
            AddonEventDispatcher.library(
                type = type,
                id = id,
                action = if (isSavedNow) AddonLibraryAction.LIBRARY_ADD else AddonLibraryAction.LIBRARY_REMOVE,
            )
        }
        return result
    }

    private suspend fun applyMembershipChanges(
        item: LibraryItem,
        desiredMembership: Map<String, Boolean>,
        confirmedRemovalProviders: Set<TrackingProviderId>,
        targetProviderIds: Set<TrackingProviderId>?,
        updateLocal: Boolean,
    ): TrackingMembershipApplyResult {
        ensureLoaded()
        val localStatusSelectionProvided = desiredMembership.keys.any(::isLocalLibraryStatusKey)
        val selectedLocalStatus = selectedLocalLibraryStatus(desiredMembership)
        val localDesired = if (localStatusSelectionProvided) {
            selectedLocalStatus != null
        } else {
            desiredMembership[LOCAL_LIBRARY_LIST_KEY] == true
        }
        val localSnapshot = localState.snapshot()
        val localItem = localSnapshot.items.firstOrNull { saved -> saved.id == item.id && saved.type == item.type }
        val currentlyInLocal = localItem != null
        val profileId = localSnapshot.token.profileId
        val requestedChanges = TrackingProviderRegistry.connectedLibraryProviders()
            .filter { provider -> targetProviderIds == null || provider.providerId in targetProviderIds }
            .mapNotNull { provider ->
                val providerListKeys = provider.snapshot().tabs.mapTo(mutableSetOf(), TrackingLibraryTab::key)
                val providerMembership = desiredMembership.filterKeys(providerListKeys::contains)
                providerMembership.takeIf { membership -> membership.isNotEmpty() }?.let { membership ->
                    provider to membership
                }
            }
        if (item.isServerItem && requestedChanges.any { (_, membership) -> membership.values.any { it } }) {
            throw IllegalStateException(getString(Res.string.library_server_title_unsupported))
        }
        val providerChanges = if (item.isServerItem) emptyList() else requestedChanges
        val requiredConfirmations = providerChanges.mapNotNull { (provider, providerMembership) ->
            provider.membershipRemovalConfirmation(item, providerMembership)
                ?.takeUnless { confirmation -> confirmation.providerId in confirmedRemovalProviders }
        }
        log.i {
            "Applying library membership item=${item.id} type=${item.type} profile=$profileId " +
                "localDesired=$localDesired currentlyInLocal=$currentlyInLocal " +
                "connectedProviders=${TrackingProviderRegistry.connectedProviderIdsSnapshot()}"
        }
        if (requiredConfirmations.isNotEmpty()) {
            return TrackingMembershipApplyResult(
                requiredRemovalConfirmations = requiredConfirmations,
            )
        }
        if (updateLocal) {
            if (localStatusSelectionProvided) {
                when {
                    selectedLocalStatus != null &&
                        (!currentlyInLocal || localItem?.effectiveStatus != selectedLocalStatus) ->
                        save(item.copy(status = selectedLocalStatus))
                    selectedLocalStatus == null && currentlyInLocal ->
                        remove(item.id, item.type)
                }
            } else if (localDesired != currentlyInLocal) {
                if (localDesired) {
                    save(item)
                } else {
                    remove(item.id, item.type)
                }
            }
        }

        var firstFailure: Throwable? = null
        val resolutions = mutableListOf<TrackingMembershipResolution>()
        providerChanges.forEach { (provider, providerMembership) ->
            try {
                provider.applyMembership(
                    profileId = profileId,
                    item = item,
                    desiredMembership = providerMembership,
                    destructiveRemovalConfirmed = provider.providerId in confirmedRemovalProviders,
                )?.let(resolutions::add)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (firstFailure == null) firstFailure = error
                log.e(error) { "Failed to update ${provider.providerId.storageId} library membership" }
            }
        }
        publish()
        firstFailure?.let { throw it }
        return TrackingMembershipApplyResult(resolutions = resolutions)
    }

    suspend fun removeFromList(
        item: LibraryItem,
        listKey: String,
        confirmedRemovalProviders: Set<TrackingProviderId> = emptySet(),
    ): TrackingMembershipApplyResult = withAddonLibraryEvent(item.id, item.type) {
        removeFromListInternal(item, listKey, confirmedRemovalProviders)
    }

    private suspend fun removeFromListInternal(
        item: LibraryItem,
        listKey: String,
        confirmedRemovalProviders: Set<TrackingProviderId>,
    ): TrackingMembershipApplyResult {
        ensureLoaded()
        val targetProvider = TrackingProviderRegistry.connectedLibraryProviders()
            .firstOrNull { provider -> provider.snapshot().tabs.any { tab -> tab.key == listKey } }
        val isLocalStatus = isLocalLibraryStatusKey(listKey)
        val localItem = localState.snapshot().items.firstOrNull { saved -> saved.id == item.id && saved.type == item.type }
        val currentMembership = when {
            listKey == LOCAL_LIBRARY_LIST_KEY ->
                mapOf(LOCAL_LIBRARY_LIST_KEY to (localItem != null))
            isLocalStatus ->
                localLibraryMembership(localItem?.effectiveStatus)
            else ->
                targetProvider?.membership(item).orEmpty()
        }
        val desiredMembership = libraryMembershipWithRemovedList(
            currentMembership = currentMembership,
            listKey = listKey,
        )
        return applyMembershipChanges(
            item = item,
            desiredMembership = desiredMembership,
            confirmedRemovalProviders = confirmedRemovalProviders,
            targetProviderIds = targetProvider?.let { provider -> setOf(provider.providerId) }.orEmpty(),
            updateLocal = listKey == LOCAL_LIBRARY_LIST_KEY || isLocalStatus,
        )
    }

    private fun pushToServer(
        snapshot: LibraryLocalSnapshot,
        delayMs: Long = pushDebounceMs,
        retryAttempt: Int = 0,
    ) {
        if (!snapshot.hasPendingPush) return
        if (retryAttempt == 0) cancelPendingPushRetry()
        val authState = AuthRepository.state.value
        val profileId = snapshot.token.profileId
        if (authState !is AuthState.Authenticated) {
            log.w { "Skipping library push: auth state is ${authState::class.simpleName} profile=$profileId" }
            return
        }
        if (authState.isAnonymous) {
            log.w { "Skipping library push: anonymous auth user=${authState.userId} profile=$profileId" }
            return
        }
        if (localState.hasActivePushJob(snapshot)) return
        val pushJob = syncScope.launch(start = CoroutineStart.LAZY) {
            delay(delayMs)
            nuvioSyncMutex.withLock {
                if (!localState.isCurrent(snapshot)) {
                    val current = localState.snapshot()
                    log.d {
                        "Skipping stale debounced library push scheduled=${snapshot.token} " +
                            "current=${current.token} scheduledRevision=${snapshot.revision} " +
                            "currentRevision=${current.revision}"
                    }
                    if (current.token == snapshot.token && current.hasPendingPush) {
                        schedulePendingPushRetry(current, retryAttempt + 1)
                    }
                    return@withLock
                }
                val currentAuthState = AuthRepository.state.value
                if (currentAuthState !is AuthState.Authenticated || currentAuthState.isAnonymous) {
                    return@withLock
                }
                runCatching {
                    val itemsByKey = snapshot.items.associateBy { item ->
                        libraryItemKey(item.id, item.type)
                    }
                    val upsertItems = snapshot.pendingUpsertKeys.mapNotNull { key ->
                        itemsByKey[libraryItemKey(key.contentId, key.contentType)]
                    }.filterNot { ServerItemRef.isServerId(it.id) }
                    syncAdapter.pushItems(profileId, upsertItems)
                    syncAdapter.deleteItems(profileId, snapshot.pendingDeleteKeys.filterNot { ServerItemRef.isServerId(it.contentId) })
                    val completedSnapshot = localState.markPushCompleted(snapshot)
                    completedSnapshot?.let(::persist)
                    if (completedSnapshot != null) cancelPendingPushRetry()
                    log.i {
                        "Library delta push completed profile=$profileId " +
                            "upserts=${upsertItems.size} deletes=${snapshot.pendingDeleteKeys.size}"
                    }
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                    log.e(error) {
                        "Failed to push library delta profile=$profileId " +
                            "upserts=${snapshot.pendingUpsertKeys.size} deletes=${snapshot.pendingDeleteKeys.size}"
                    }
                    val current = localState.snapshot()
                    if (current.token == snapshot.token && current.hasPendingPush) {
                        schedulePendingPushRetry(current, retryAttempt + 1)
                    }
                }
            }
        }
        pushJob.invokeOnCompletion {
            localState.clearPushJob(pushJob)
            val latest = localState.snapshot()
            val auth = AuthRepository.state.value as? AuthState.Authenticated
            if (
                latest.token == snapshot.token &&
                latest.hasPendingPush &&
                auth != null &&
                !auth.isAnonymous &&
                !NetworkStatusRepository.uiState.value.isOfflineLike
            ) {
                // A credential transition can race the in-flight job's auth check. Replaying
                // here closes that window; a scheduled retry or newer upload remains deduplicated.
                pushPendingLocalChanges()
            }
        }

        val installResult = localState.installPushJob(snapshot, pushJob)
        if (!installResult.installed) {
            pushJob.cancel()
            val current = localState.snapshot()
            if (current.token == snapshot.token && current.hasPendingPush) {
                schedulePendingPushRetry(current, retryAttempt + 1)
            }
            return
        }
        installResult.detachedPushJob?.cancel()
        pushJob.start()
    }

    private fun publish() {
        val localSnapshot = localState.snapshot()
        val sourceMode = effectiveLibrarySourceMode()
        activeLibraryProvider(sourceMode)?.let { provider ->
            val providerSnapshot = provider.snapshot()
            val newUiState = LibraryUiState(
                sourceMode = sourceMode,
                items = providerSnapshot.items,
                sections = providerSnapshot.sections,
                isLoaded = providerSnapshot.hasLoaded,
                isLoading = providerSnapshot.isLoading,
                errorMessage = providerSnapshot.errorMessage,
            )
            localState.runIfTokenCurrent(localSnapshot.token) {
                _uiState.value = newUiState
            }
            return
        }

        val projection = localContentProjectionCache.getOrCreate(localSnapshot) { snapshotItems ->
            val items = snapshotItems.sortedByDescending { it.savedAtEpochMs }
            val sections = items
                .groupBy { it.type }
                .map { (type, typeItems) ->
                    LibrarySection(
                        type = type,
                        displayTitle = type.toLibraryDisplayTitle(),
                        items = typeItems,
                    )
                }
                .sortedBy { it.displayTitle }
            LibraryContentProjection(items = items, sections = sections)
        }

        if (failedLoadProfileId == localSnapshot.token.profileId && !localSnapshot.hasLoaded) {
            _uiState.value = LibraryUiState(
                sourceMode = LibrarySourceMode.LOCAL,
                isLoaded = true,
                storedDataCorrupted = true,
            )
            return
        }

        val newUiState = LibraryUiState(
            sourceMode = LibrarySourceMode.LOCAL,
            items = projection.items,
            sections = projection.sections,
            isLoaded = localSnapshot.hasLoaded,
            isLoading = localSnapshot.isLoading,
            errorMessage = null,
        )
        localState.runIfCurrent(localSnapshot) {
            _uiState.value = newUiState
        }
    }

    /** Queue immutable snapshots so encoding and platform storage never block the UI caller. */
    private fun persist(snapshot: LibraryLocalSnapshot) {
        if (failedLoadProfileId == snapshot.token.profileId && !snapshot.hasLoaded) return
        val sendResult = persistenceQueue.trySend(snapshot)
        if (sendResult.isFailure) {
            val error = sendResult.exceptionOrNull()
                ?: IllegalStateException("Library persistence queue is closed")
            log.e(error) { "Unable to enqueue Library persistence for profile=${snapshot.token.profileId}" }
        }
    }

    private suspend fun persistSnapshotOnWorker(snapshot: LibraryLocalSnapshot) {
        val latestByProfile = linkedMapOf<Int, LibraryLocalSnapshot>()
        latestByProfile[snapshot.token.profileId] = snapshot
        while (true) {
            val next = persistenceQueue.tryReceive().getOrNull() ?: break
            val profileId = next.token.profileId
            val previous = latestByProfile[profileId]
            if (previous == null || next.revision > previous.revision) latestByProfile[profileId] = next
        }
        for ((profileId, latest) in latestByProfile) {
            if (failedLoadProfileId == profileId && !latest.hasLoaded) continue
            try {
                val payload = withContext(Dispatchers.Default) { LibraryStoragePayloadCodec.encode(latest) }
                synchronized(persistenceLock) {
                    val lastRevision = lastPersistedRevisionByProfile[profileId] ?: Long.MIN_VALUE
                    if (latest.revision <= lastRevision) return@synchronized
                    if (localState.snapshot() == latest) {
                        LibraryStorage.savePayload(profileId, payload)
                        LibraryStorageRevisionCache.rememberRevision(profileId, latest.contentRevision)
                        lastPersistedRevisionByProfile[profileId] = latest.revision
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                log.e(error) { "Failed to persist Library snapshot for profile=$profileId revision=${latest.revision}" }
            }
        }
    }

    private fun refreshLibraryProviderAsync(provider: TrackingLibraryProvider) {
        syncScope.launch {
            refreshLibraryProvider(
                provider = provider,
                reason = "background refresh",
                intent = TrackingRefreshIntent.AUTOMATIC,
            )
            publish()
        }
    }

    private suspend fun refreshLibraryProvider(
        provider: TrackingLibraryProvider,
        reason: String,
        intent: TrackingRefreshIntent,
    ) {
        log.i {
            "Tracking library refresh request provider=${provider.providerId.storageId} " +
                "reason=$reason intent=$intent"
        }
        try {
            provider.refresh(intent)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            log.e(error) {
                "Failed to refresh ${provider.providerId.storageId} library during $reason"
            }
        }
    }

    private fun selectedLibrarySourceMode(): LibrarySourceMode {
        TrackingSettingsRepository.ensureLoaded()
        return TrackingSettingsRepository.uiState.value.librarySourceMode
    }

    private fun effectiveLibrarySourceMode(): LibrarySourceMode =
        resolveEffectiveLibrarySourceMode(
            requestedSource = selectedLibrarySourceMode(),
            isProviderAuthenticated = { providerId ->
                TrackingProviderRegistry.libraryProvider(providerId) != null &&
                    TrackingProviderRegistry.isAuthenticated(providerId)
            },
        )

    private fun activeLibraryProvider(
        sourceMode: LibrarySourceMode = effectiveLibrarySourceMode(),
    ): TrackingLibraryProvider? =
        sourceMode.providerId?.let(TrackingProviderRegistry::libraryProvider)
}

internal const val LOCAL_LIBRARY_LIST_KEY = "local"

private val LibraryItem.isServerItem: Boolean
    get() = ServerItemRef.isServerId(id)
private const val DEFAULT_LOCAL_LIBRARY_TAB_TITLE = "Nuvio Library"
private const val DEFAULT_LIBRARY_OTHER_TITLE = "Other"

internal fun localLibraryListTab(): TrackingLibraryTab =
    TrackingLibraryTab(
        key = LOCAL_LIBRARY_LIST_KEY,
        title = localizedStringOrDefault(
            resource = Res.string.library_local_tab_title,
            fallback = DEFAULT_LOCAL_LIBRARY_TAB_TITLE,
        ),
        providerId = null,
        kind = TrackingLibraryTabKind.WATCHLIST,
    )

internal fun libraryTabsWithLocal(providerTabs: List<TrackingLibraryTab>): List<TrackingLibraryTab> =
    localLibraryStatusTabs() + providerTabs

internal fun libraryMembershipWithLocal(
    inLocal: Boolean,
    providerMembership: Map<String, Boolean> = emptyMap(),
): Map<String, Boolean> =
    linkedMapOf<String, Boolean>(LOCAL_LIBRARY_LIST_KEY to inLocal).apply {
        putAll(providerMembership)
    }

internal fun libraryMembershipWithRemovedList(
    currentMembership: Map<String, Boolean>,
    listKey: String,
): Map<String, Boolean> =
    currentMembership.toMutableMap().apply {
        this[listKey] = false
    }

internal fun String.toLibraryDisplayTitle(): String {
    val normalized = trim()
    if (normalized.isBlank()) return localizedLibraryOtherTitle()

    return normalized
        .split('-', '_', ' ')
        .filter { it.isNotBlank() }
        .joinToString(" ") { token ->
            token.lowercase().replaceFirstChar { char -> char.uppercase() }
        }
        .ifBlank { localizedLibraryOtherTitle() }
}

private fun localizedLibraryOtherTitle(): String =
    localizedStringOrDefault(
        resource = Res.string.library_other,
        fallback = DEFAULT_LIBRARY_OTHER_TITLE,
    )

internal fun localizedStringOrDefault(resource: StringResource, fallback: String): String =
    runCatching { runBlocking { getString(resource) } }
        .getOrDefault(fallback)
