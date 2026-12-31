package com.nuvio.app.features.trakt

import co.touchlab.kermit.Logger
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tracking.TrackingProfileStore
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.TrackingProviderRegistry
import com.nuvio.app.features.tracking.TrackingRefreshGate
import com.nuvio.app.features.tracking.TrackingRefreshIntent
import kotlinx.coroutines.CancellationException
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

internal object TraktSyncRepository : TrackingProfileStore {
    override val providerId: TrackingProviderId = TrackingProviderId.TRAKT

    private val log = Logger.withTag("TraktSync")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }
    // Keep asynchronous jobs under one owner so isolated repository fixtures can
    // retire that owner before substituting storage, clocks or remote services.
    internal var workerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val snapshotMutex = Mutex()
    private val refreshGate = TrackingRefreshGate()
    internal var engine = TraktSyncEngine(
        TraktApiSyncRemote(captureAuthority = TraktAuthRepository::authorizedLibraryRead),
        TraktPlatformClock::nowEpochMs,
    )
    internal var isAuthenticated: () -> Boolean = {
        TraktAuthRepository.ensureLoaded()
        TraktAuthRepository.isAuthenticated.value
    }
    internal var storage: TraktSyncPayloadStore = PlatformTraktSyncPayloadStore
    internal var activeProfileId: () -> Int = { ProfileRepository.activeProfileId }
    internal var now: () -> Long = TraktPlatformClock::nowEpochMs
    internal var localCacheStamp: (Int) -> TraktLibraryReadStamp? = { profileId ->
        if (ProfileRepository.activeProfileId != profileId) null else {
            TraktAuthRepository.ensureLoaded(profileId)
            TraktAuthRepository.readCurrentLibraryStamp(profileId) { it }
        }
    }
    internal var commitWithLocalCacheStamp: (Int, TraktLibraryReadStamp, () -> Unit) -> Boolean =
        { profileId, stamp, action ->
            TraktAuthRepository.readCurrentLibraryStamp(profileId) { current ->
                if (current != stamp) false else { action(); true }
            } == true
        }

    private val _state = MutableStateFlow(TraktSyncState())
    private val _projection = MutableStateFlow(TraktSnapshotProjection.Empty)
    val state: StateFlow<TraktSyncState> = _state.asStateFlow()
    val projection: StateFlow<TraktSnapshotProjection> = _projection.asStateFlow()

    private var hasLoaded = false
    private val loadLock = SynchronizedObject()
    private var loadJob: Job? = null
    private var profileGeneration = 0L

    init {
        TrackingProviderRegistry.registerProfileStore(this)
        workerScope.launch {
            while (true) {
                delay(TRAKT_AUTOMATIC_REFRESH_INTERVAL_MS)
                try {
                    refresh(TrackingRefreshIntent.AUTOMATIC)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    log.w { "Periodic Trakt sync failed: ${error.message}" }
                }
            }
        }
    }

    fun ensureLoaded() {
        synchronized(loadLock) {
            if (hasLoaded) return
            hasLoaded = true
            val generation = profileGeneration
            val profileId = activeProfileId()
            loadJob = workerScope.launch { load(profileId, generation) }
        }
    }

    internal suspend fun awaitLoaded() {
        ensureLoaded()
        synchronized(loadLock) { loadJob }?.join()
    }

    private suspend fun load(profileId: Int, generation: Long) {
        if (!isCurrent(profileId, generation)) return
        val admittedStamp = localCacheStamp(profileId)
        if (!isCurrent(profileId, generation)) return
        val persisted = admittedStamp?.let { storage.load(profileId) }
            ?.trim()
            ?.takeIf(String::isNotEmpty)
            ?.let { payload ->
                runCatching { json.decodeFromString<TraktSyncSnapshot>(payload) }
                    .onFailure { error -> log.w { "Failed to parse Trakt sync snapshot: ${error.message}" } }
                    .getOrNull()
            }
            ?.takeIf { cachedTraktLibraryProjectionMatches(it.libraryCacheBinding, admittedStamp) }
        val playback = persisted?.let { stored ->
            storage.loadPlayback(profileId)
                ?.trim()
                ?.takeIf(String::isNotEmpty)
                ?.let { payload ->
                    runCatching { json.decodeFromString<TraktStoredPlayback>(payload) }
                        .onFailure { error -> log.w { "Failed to parse Trakt playback: ${error.message}" } }
                        .getOrNull()
                }
                ?.takeIf { it.storageRevision == stored.storageRevision }
        }
        val snapshot = playback?.let { stored ->
            persisted?.copy(
                playback = stored.playback,
                activities = stored.activities,
                lastSyncedAtEpochMs = stored.lastSyncedAtEpochMs,
                lastCheckedAtEpochMs = stored.lastCheckedAtEpochMs,
            )
        } ?: persisted ?: TraktSyncSnapshot()
        val projection = TraktSnapshotProjection.create(snapshot)
        currentCoroutineContext().ensureActive()
        snapshotMutex.withLock {
            currentCoroutineContext().ensureActive()
            fun publishEmpty() {
                synchronized(loadLock) {
                    if (isCurrentLocked(profileId, generation)) {
                        _projection.value = TraktSnapshotProjection.Empty
                        _state.value = TraktSyncState(hasLoaded = true)
                    }
                }
            }
            if (admittedStamp == null) {
                publishEmpty()
                return@withLock
            }
            // Decode/projection can take time. Re-enter the exact admitted local
            // auth stamp before the generation lock; a separate observed check
            // is not enough if disconnect/invalid credentials cross this boundary.
            val committed = commitWithLocalCacheStamp(profileId, admittedStamp) {
                synchronized(loadLock) {
                    if (isCurrentLocked(profileId, generation)) {
                        _projection.value = projection
                        _state.value = TraktSyncState(snapshot = snapshot, hasLoaded = true)
                    }
                }
            }
            if (!committed) publishEmpty()
        }
    }

    fun refreshAsync(intent: TrackingRefreshIntent) {
        workerScope.launch { refresh(intent) }
    }

    suspend fun refresh(intent: TrackingRefreshIntent) {
        awaitLoaded()
        val (profileId, generation) = synchronized(loadLock) { activeProfileId() to profileGeneration }
        refreshGate.runIfNeeded(
            profileGeneration = generation,
            shouldRun = {
                val current = _state.value
                val stamp = localCacheStamp(profileId)
                isAuthenticated() &&
                    stamp != null && isCurrent(profileId, generation) &&
                    (current.snapshot.libraryCacheBinding != stamp.cacheBinding || shouldRunTraktRefresh(
                        intent = intent,
                        lastCheckedAtEpochMs = current.snapshot.lastCheckedAtEpochMs,
                        nowEpochMs = now(),
                        failedAtEpochMs = current.failedAtEpochMs,
                    ))
            },
        ) {
            refreshSnapshot(profileId, generation)
        }
    }

    suspend fun clearCurrentProfile() {
        awaitLoaded()
        val (profileId, generation) = synchronized(loadLock) {
            profileGeneration += 1L
            activeProfileId() to profileGeneration
        }
        snapshotMutex.withLock {
            synchronized(loadLock) {
                if (!isCurrentLocked(profileId, generation)) return
                storage.save(profileId, "")
                _projection.value = TraktSnapshotProjection.Empty
                _state.value = TraktSyncState(hasLoaded = true)
            }
        }
    }

    internal suspend fun commit(receipt: TraktMutationReceipt) {
        val (profileId, generation) = synchronized(loadLock) { activeProfileId() to profileGeneration }
        val stamp = localCacheStamp(profileId) ?: return
        awaitLoaded()
        snapshotMutex.withLock {
            if (!isCurrent(profileId, generation)) return@withLock
            val current = _state.value
            // A receipt cannot turn another account's cached history into the
            // replacement account's baseline. An empty, uninitialized baseline is safe.
            val baseline = current.snapshot.takeIf { it.libraryCacheBinding == stamp.cacheBinding }
                ?: if (!current.snapshot.isInitialized) TraktSyncSnapshot(libraryCacheBinding = stamp.cacheBinding)
                else return@withLock
            val snapshot = baseline.applyReceipt(receipt)
            if (snapshot == baseline) return@withLock
            val projection = projectionFor(baseline, snapshot)
            val prepared = prepareStore(current.snapshot, snapshot)
            currentCoroutineContext().ensureActive()
            commitWithLocalCacheStamp(profileId, stamp) {
                synchronized(loadLock) {
                    if (isCurrentLocked(profileId, generation)) {
                        persistPrepared(profileId, prepared)
                        _projection.value = projection
                        _state.value = current.copy(snapshot = prepared.snapshot)
                    }
                }
            }
        }
    }

    private suspend fun refreshSnapshot(profileId: Int, generation: Long) = snapshotMutex.withLock {
        val previous = synchronized(loadLock) {
            if (!isCurrentLocked(profileId, generation)) return@withLock
            _state.value.also { _state.value = it.copy(isLoading = true) }
        }
        val result = try {
            engine.readSnapshot(previous.snapshot, profileId) { isCurrent(profileId, generation) }
        } catch (error: CancellationException) {
            synchronized(loadLock) {
                if (isCurrentLocked(profileId, generation)) _state.value = previous
            }
            throw error
        } catch (error: Throwable) {
            log.w { "Trakt sync failed: ${error.message}" }
            synchronized(loadLock) {
                if (isCurrentLocked(profileId, generation)) {
                    _state.value = previous.copy(
                        isLoading = false,
                        hasLoaded = true,
                        errorMessage = error.message ?: "Unable to sync Trakt",
                        failedAtEpochMs = now(),
                    )
                }
            }
            return@withLock
        }
        if (!isCurrent(profileId, generation)) return@withLock
        val (projection, prepared) = try {
            result.context.requireCurrent()
            val projection = projectionFor(previous.snapshot, result.snapshot)
            val prepared = prepareStore(previous.snapshot, result.snapshot)
            result.context.requireCurrent()
            projection to prepared
        } catch (error: CancellationException) {
            synchronized(loadLock) {
                if (isCurrentLocked(profileId, generation)) _state.value = previous
            }
            throw error
        }
        // Projection and encoding may suspend. Enter the original auth fence
        // only after they finish, then atomically check the repository generation
        // before any storage or UI publication. No provider work occurs here.
        val committed = result.context.commitIfCurrent {
            synchronized(loadLock) {
                if (isCurrentLocked(profileId, generation)) {
                    persistPrepared(profileId, prepared)
                    _projection.value = projection
                    _state.value = TraktSyncState(snapshot = prepared.snapshot, hasLoaded = true)
                }
            }
        }
        if (!committed) synchronized(loadLock) {
            if (isCurrentLocked(profileId, generation)) _state.value = previous
        }
    }

    private suspend fun projectionFor(previous: TraktSyncSnapshot, next: TraktSyncSnapshot): TraktSnapshotProjection =
        when {
            !next.hasSameListsAs(previous) -> buildProjection(next)
            next.playback === previous.playback -> _projection.value
            else -> withContext(Dispatchers.Default) { _projection.value.withUpdatedPlayback(next) }
        }

    private data class PreparedStore(
        val snapshot: TraktSyncSnapshot,
        val fullPayload: String? = null,
        val playbackPayload: String? = null,
    )

    @OptIn(ExperimentalUuidApi::class)
    private suspend fun prepareStore(previous: TraktSyncSnapshot, next: TraktSyncSnapshot): PreparedStore {
        if (!next.hasSameListsAs(previous)) {
            val stored = next.copy(storageRevision = Uuid.random().toString())
            return PreparedStore(stored, fullPayload = encode(stored))
        }
        val stored = next.copy(storageRevision = previous.storageRevision)
        if (stored.playback == previous.playback && stored.activities == previous.activities) return PreparedStore(stored)
        val payload = withContext(Dispatchers.Default) {
            json.encodeToString(
                TraktStoredPlayback(
                    storageRevision = stored.storageRevision,
                    playback = stored.playback,
                    activities = stored.activities,
                    lastSyncedAtEpochMs = stored.lastSyncedAtEpochMs,
                    lastCheckedAtEpochMs = stored.lastCheckedAtEpochMs,
                ),
            )
        }
        return PreparedStore(stored, playbackPayload = payload)
    }

    private fun persistPrepared(profileId: Int, prepared: PreparedStore) {
        prepared.fullPayload?.let { storage.save(profileId, it) }
        prepared.playbackPayload?.let { storage.savePlayback(profileId, it) }
    }

    private fun TraktSyncSnapshot.hasSameListsAs(previous: TraktSyncSnapshot): Boolean =
        previous.isInitialized &&
            isInitialized &&
            schemaVersion == previous.schemaVersion &&
            libraryCacheBinding == previous.libraryCacheBinding &&
            watchedMovies === previous.watchedMovies &&
            watchedShows === previous.watchedShows &&
            droppedShows === previous.droppedShows &&
            ratings === previous.ratings

    private fun isCurrent(profileId: Int, generation: Long): Boolean =
        synchronized(loadLock) { isCurrentLocked(profileId, generation) }

    private fun isCurrentLocked(profileId: Int, generation: Long): Boolean =
        profileId == activeProfileId() && generation == profileGeneration

    private suspend fun buildProjection(snapshot: TraktSyncSnapshot): TraktSnapshotProjection =
        withContext(Dispatchers.Default) { TraktSnapshotProjection.create(snapshot) }

    private suspend fun encode(snapshot: TraktSyncSnapshot): String =
        withContext(Dispatchers.Default) { json.encodeToString(snapshot) }

    override fun onProfileChanged() {
        synchronized(loadLock) {
            profileGeneration += 1L
            hasLoaded = false
            _projection.value = TraktSnapshotProjection.Empty
            _state.value = TraktSyncState()
        }
        ensureLoaded()
    }

    /** Retire the cached remote projection only, never local history/settings.
     * Disk remains untouched; the durable auth binding rejects a mismatched base.
     */
    internal fun onTraktAuthorizationReplaced(profileId: Int) {
        synchronized(loadLock) {
            if (profileId != activeProfileId()) return
            profileGeneration += 1L
            hasLoaded = true
            loadJob = null
            _projection.value = TraktSnapshotProjection.Empty
            _state.value = TraktSyncState(hasLoaded = true)
        }
    }

    override fun clearLocalState() {
        synchronized(loadLock) {
            profileGeneration += 1L
            hasLoaded = false
            _projection.value = TraktSnapshotProjection.Empty
            _state.value = TraktSyncState()
            storage.save(activeProfileId(), "")
        }
    }

    override fun removeStoredProfile(profileId: Int) {
        TraktSyncStorage.removeProfile(profileId)
    }
}

internal interface TraktSyncPayloadStore {
    fun load(profileId: Int): String?
    fun save(profileId: Int, payload: String)
    fun loadPlayback(profileId: Int): String?
    fun savePlayback(profileId: Int, payload: String)
}

private object PlatformTraktSyncPayloadStore : TraktSyncPayloadStore {
    override fun load(profileId: Int): String? = TraktSyncStorage.loadPayload(profileId)

    override fun save(profileId: Int, payload: String) {
        TraktSyncStorage.savePayload(profileId, payload)
    }

    override fun loadPlayback(profileId: Int): String? = TraktSyncStorage.loadPlayback(profileId)

    override fun savePlayback(profileId: Int, payload: String) {
        TraktSyncStorage.savePlayback(profileId, payload)
    }
}

@Serializable
private data class TraktStoredPlayback(
    val storageRevision: String? = null,
    val playback: List<TraktSyncPlayback> = emptyList(),
    val activities: TraktSyncActivities? = null,
    val lastSyncedAtEpochMs: Long? = null,
    val lastCheckedAtEpochMs: Long? = null,
)
