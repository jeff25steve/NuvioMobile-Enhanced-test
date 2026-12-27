package com.nuvio.app.features.cloud

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthSessionIdentity
import com.nuvio.app.core.auth.AuthSessionOperationGate
import com.nuvio.app.core.auth.CachedLocalAuthIdentity
import com.nuvio.app.features.profiles.CachedProfileAssociation
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileSettingsOwner
import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.debrid.DebridServiceCredential
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.supports
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.cloud_library_playback_disabled
import nuvio.composeapp.generated.resources.cloud_library_provider_unavailable
import org.jetbrains.compose.resources.getString
import kotlin.time.Clock

internal const val WebDavCloudLibraryCacheMaxAgeMs = 12L * 60L * 60L * 1000L

internal fun isFreshWebDavCloudLibraryCache(
    providerId: String,
    savedAtEpochMs: Long,
    nowEpochMs: Long,
): Boolean = isWebDavProviderId(providerId) &&
    savedAtEpochMs > 0L &&
    nowEpochMs >= savedAtEpochMs &&
    nowEpochMs - savedAtEpochMs < WebDavCloudLibraryCacheMaxAgeMs

internal fun reusableWebDavCloudLibraryItems(
    providers: List<CloudLibraryProviderState>,
    savedAtEpochMs: Map<String, Long>,
    nowEpochMs: Long,
): Map<String, List<CloudLibraryItem>> =
    providers.asSequence()
        .filter { provider ->
            provider.errorMessage.isNullOrBlank() &&
                isFreshWebDavCloudLibraryCache(
                    providerId = provider.providerId,
                    savedAtEpochMs = savedAtEpochMs[provider.providerId] ?: 0L,
                    nowEpochMs = nowEpochMs,
                )
        }
        .associate { provider -> provider.providerId to provider.items }

internal class CloudLibraryStore(
    private val credentialsProvider: suspend () -> List<DebridServiceCredential>,
    private val providerApis: List<CloudLibraryProviderApi>,
) {
    suspend fun refresh(
        reusableItems: (providerId: String) -> List<CloudLibraryItem>? = { null },
    ): CloudLibraryUiState = refresh(credentialsProvider(), reusableItems)

    suspend fun refresh(
        capturedCredentials: List<DebridServiceCredential>,
        reusableItems: (providerId: String) -> List<CloudLibraryItem>? = { null },
        webDavOwner: CloudOwnerOperation? = null,
        canStart: () -> Boolean = { true },
    ): CloudLibraryUiState {
        val credentials = capturedCredentials
            .filter { credential -> credential.provider.supports(DebridProviderCapability.CloudLibrary) }

        val providerStates = coroutineScope {
            credentials.map { credential ->
                async {
                    currentCoroutineContext().ensureActive()
                    if (!canStart()) return@async CloudLibraryProviderState(provider = credential.provider)
                    reusableItems(credential.provider.id)?.let { items ->
                        return@async CloudLibraryProviderState(provider = credential.provider, items = items)
                    }
                    val api = providerApis.firstOrNull { it.supportsProviderId(credential.provider.id) }
                    if (api == null) {
                        return@async CloudLibraryProviderState(
                            provider = credential.provider,
                            errorMessage = getString(
                                Res.string.cloud_library_provider_unavailable,
                                credential.provider.displayName,
                            ),
                        )
                    }

                    val result = if (webDavOwner != null && api is WebDavCloudLibraryProviderApi) {
                        api.listItemsOwned(credential, webDavOwner, canStart)
                    } else {
                        api.listItems(credential)
                    }
                    result.fold(
                            onSuccess = { items ->
                                CloudLibraryProviderState(
                                    provider = credential.provider,
                                    items = items,
                                )
                            },
                            onFailure = { error ->
                                CloudLibraryProviderState(
                                    provider = credential.provider,
                                    errorMessage = error.message,
                                )
                            },
                        )
                }
            }.awaitAll()
        }

        return CloudLibraryUiState(
            isLoaded = true,
            isRefreshing = false,
            providers = providerStates,
        )
    }

    suspend fun resolvePlayback(
        item: CloudLibraryItem,
        file: CloudLibraryFile,
    ): CloudLibraryPlaybackResult {
        if (!file.playable) return CloudLibraryPlaybackResult.NotPlayable
        val credential = credentialsProvider()
            .firstOrNull { credential -> credential.provider.id == item.providerId }
            ?: return CloudLibraryPlaybackResult.MissingCredentials
        return resolvePlayback(credential, item, file)
    }

    suspend fun resolvePlayback(
        credential: DebridServiceCredential,
        item: CloudLibraryItem,
        file: CloudLibraryFile,
        webDavOwner: CloudOwnerOperation? = null,
        canStart: () -> Boolean = { true },
    ): CloudLibraryPlaybackResult {
        currentCoroutineContext().ensureActive()
        if (!file.playable || credential.provider.id != item.providerId || !canStart()) {
            return CloudLibraryPlaybackResult.NotPlayable
        }
        val api = providerApis.firstOrNull { it.supportsProviderId(item.providerId) }
            ?: return CloudLibraryPlaybackResult.Failed()
        api.cachedPlaybackResult(item, file)?.let { return it }
        if (webDavOwner != null && api is WebDavCloudLibraryProviderApi) {
            return api.resolvePlaybackOwned(credential, item, file, webDavOwner, canStart)
        }
        return api.resolvePlayback(
            apiKey = credential.apiKey,
            item = item,
            file = file,
        )
    }
}

/** Captured profile/account operation identity, never persisted or logged. */
internal data class CloudOwnerOperation(
    internal val profile: ProfileSettingsOwner,
    internal val auth: AuthRepository.LocalProfileSessionLease,
    internal val cachedAssociation: CachedProfileAssociation?,
    internal val generation: Long,
) {
    val profileId: Int get() = profile.profileId
    override fun toString(): String = "CloudOwnerOperation"
}

object CloudLibraryRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val store by lazy {
        CloudLibraryStore(
            credentialsProvider = { captureRequest()?.credentials.orEmpty() },
            providerApis = CloudLibraryProviderApis.all(),
        )
    }
    private val _uiState = MutableStateFlow(CloudLibraryUiState())
    private val refreshLock = SynchronizedObject()
    private val cacheSaveMutex = Mutex()
    private val ownership = CloudSourceOwnership<CloudOwner>()
    private var ownershipGeneration = 0L
    private var refreshGeneration = 0L
    private var admittedOwner: CloudOwner? = null
    private var visibleOwner: CloudOwner? = null
    private var visibleKeys: List<CloudConnectionKey> = emptyList()
    private var loadedConnectionKeys: List<CloudConnectionKey> = emptyList()
    private var restoredConnectionKeys: List<CloudConnectionKey> = emptyList()
    private var providerSavedAt: Map<String, Long> = emptyMap()
    val uiState = _uiState.asStateFlow()

    // Start only when Cloud/WebDAV first has an admitted owner. This observer never starts I/O.
    private val ownerObservation by lazy {
        scope.launch(start = CoroutineStart.LAZY) {
            combine(
                AuthRepository.openSessionOwnershipChanges,
                ProfileRepository.profileSettingsRevocations,
            ) { _, _ -> Unit }.collect { invalidateIfDetachedOwner() }
        }
    }

    /** Value identity, not lease-object identity: fresh captures of the same owner retain grants. */
    private sealed class CloudAuthKey {
        data class Live(val identity: AuthSessionIdentity, val resetRevision: Long) : CloudAuthKey()
        data class Cached(val identity: CachedLocalAuthIdentity, val stamp: AuthSessionOperationGate.IdleLocalStamp) : CloudAuthKey()

        val accountId: String get() = when (this) {
            is Live -> identity.userId
            is Cached -> identity.accountId
        }
        val backend: String get() = when (this) {
            is Live -> identity.serverConfiguration.backendUrl
            is Cached -> identity.configuration.backendUrl
        }
        fun lease(): AuthRepository.LocalProfileSessionLease = when (this) {
            is Live -> AuthRepository.LocalProfileSessionLease.Live(AuthRepository.OpenSessionLease(identity, resetRevision))
            is Cached -> AuthRepository.LocalProfileSessionLease.Cached(identity, stamp)
        }
        final override fun toString(): String = "CloudAuthKey"
    }

    private fun AuthRepository.LocalProfileSessionLease.key(): CloudAuthKey = when (this) {
        is AuthRepository.LocalProfileSessionLease.Live -> CloudAuthKey.Live(lease.identity, lease.resetRevision)
        is AuthRepository.LocalProfileSessionLease.Cached -> CloudAuthKey.Cached(identity, stamp)
    }

    private data class CloudOwner(
        val profile: ProfileSettingsOwner,
        val auth: CloudAuthKey,
        val cachedAssociation: CachedProfileAssociation?,
    ) {
        val profileId: Int get() = profile.profileId
        override fun toString(): String = "CloudOwner"
    }

    private fun CloudOwnerOperation.owner(): CloudOwner = CloudOwner(profile, auth.key(), cachedAssociation)
    private data class CloudConnectionKey(val providerId: String, val fingerprint: String)
    private data class CloudRequest(
        val owner: CloudOwner,
        val ownershipGeneration: Long,
        val enabled: Boolean,
        val credentials: List<DebridServiceCredential>,
        val keys: List<CloudConnectionKey>,
    ) {
        fun operation() = CloudOwnerOperation(owner.profile, owner.auth.lease(), owner.cachedAssociation, ownershipGeneration)
        override fun toString(): String = "CloudRequest"

        fun cacheSignature(): List<String> {
            if (keys.isEmpty()) return emptyList()
            // Scope persisted metadata to the account/backend, not a transient session
            // generation or any raw account/credential material.
            val userId = owner.auth.accountId
            val backend = owner.auth.backend
            val ownerFingerprint = cloudCredentialFingerprint(
                "${userId.length}:$userId${backend.length}:$backend",
            )
            // A proven cached profile may restore its same local provider account offline.
            // Live/cached mode and transient reset revisions are deliberately not persisted.
            return listOf("owner-v3:$ownerFingerprint") +
                keys.map { key -> "${key.providerId}:${key.fingerprint}" }
        }
    }

    internal fun captureOwnershipGeneration(): Long = synchronized(refreshLock) { ownershipGeneration }

    /**
     * Synchronous Debrid settings I/O and publication share the profile-transition/Cloud lock.
     * Callers must never acquire auth or profile ownership while holding this local-only lock.
     */
    internal fun <T> withCloudSettingsLock(block: () -> T): T = synchronized(refreshLock) { block() }

    private fun invalidateIfDetachedOwner() {
        val (generation, observedOwner) = synchronized(refreshLock) { ownershipGeneration to admittedOwner }
        observedOwner ?: return
        val currentOwner = captureOwnerOperation()?.owner()
        synchronized(refreshLock) {
            if (generation == ownershipGeneration && observedOwner == admittedOwner && currentOwner != observedOwner) {
                invalidateOwnershipLocked()
            }
        }
    }

    internal fun captureOwnerOperation(): CloudOwnerOperation? {
        val generation = captureOwnershipGeneration()
        val profile = ProfileRepository.captureProfileSettingsOwner(ProfileRepository.activeProfileId) ?: return null
        var cachedAssociation: CachedProfileAssociation? = null
        val auth = AuthRepository.captureLocalProfileSessionLease {
            ProfileRepository.captureCachedProfileAssociation(profile).also { cachedAssociation = it }?.accountId
        } ?: return null
        val op = CloudOwnerOperation(profile, auth, cachedAssociation, generation)
        val admitted = withOwnerOperation(op) {
            val owner = op.owner()
            if (admittedOwner != null && admittedOwner != owner) invalidateOwnershipLocked()
            admittedOwner = owner
            op.copy(generation = ownershipGeneration)
        }
        if (admitted != null) ownerObservation.start()
        return admitted
    }

    /** Exact profile/account scope, allowing unchanged provider grants across unrelated provider rotations. */
    internal fun <T> withProfileOwnerOperation(op: CloudOwnerOperation, block: () -> T): T? {
        var result: T? = null
        AuthRepository.runIfLocalProfileSessionLeaseCurrent(op.auth) {
            ProfileRepository.runIfCurrentSettingsOwner(op.profile) {
                val associationCurrent = op.auth !is AuthRepository.LocalProfileSessionLease.Cached ||
                    (op.cachedAssociation != null && ProfileRepository.captureCachedProfileAssociation(op.profile) == op.cachedAssociation)
                if (associationCurrent) {
                    synchronized(refreshLock) { result = block() }
                }
            }
        }
        return result
    }

    internal fun <T> withOwnerOperation(op: CloudOwnerOperation, block: () -> T): T? =
        withProfileOwnerOperation(op) {
            if (ownershipGeneration == op.generation) block() else null
        }

    internal fun isProfileOwnerOperationCurrent(op: CloudOwnerOperation): Boolean =
        withProfileOwnerOperation(op) { true } == true

    internal suspend fun awaitOwnerRevocation(op: CloudOwnerOperation) {
        if (!isProfileOwnerOperationCurrent(op)) return
        combine(
            AuthRepository.openSessionOwnershipChanges,
            ProfileRepository.profileSettingsRevocations,
        ) { _, _ -> Unit }.flowOn(Dispatchers.Default).first { !isProfileOwnerOperationCurrent(op) }
    }

    private fun captureRequest(): CloudRequest? {
        repeat(2) {
            val op = captureOwnerOperation() ?: run {
                invalidateIfDetachedOwner()
                return null
            }
            val settings = DebridSettingsRepository.cloudSnapshotForProfile(op.profileId) ?: run {
                invalidateIfDetachedOwner()
                return@repeat
            }
            val credentials = if (settings.cloudLibraryEnabled) {
                (DebridProviders.configuredServices(settings) + WebDavRepository.credentials(op))
                    .filter { it.provider.supports(DebridProviderCapability.CloudLibrary) }
            } else emptyList()
            val keys = credentials.map { credential ->
                CloudConnectionKey(credential.provider.id, cloudCredentialFingerprint(credential.apiKey))
            }.sortedBy { it.providerId }
            val request = CloudRequest(op.owner(), op.generation,
                settings.cloudLibraryEnabled, credentials, keys)
            val captured = withOwnerOperation(op) { request }
            if (captured != null) return captured
        }
        invalidateIfDetachedOwner()
        return null
    }

    /** Gate → auth generation → ready profile → cloud lock; never invert this ordering. */
    private fun <T> withRequest(request: CloudRequest, block: () -> T): T? =
        withOwnerOperation(request.operation(), block)

    /** Called with refreshLock. Retain only rows belonging to an unchanged provider owner. */
    private fun reconcileRequestLocked(request: CloudRequest) {
        val changed = visibleOwner != request.owner || visibleKeys != request.keys
        val retained = ownership.reconcile(request.owner, request.keys.associate { it.providerId to it.fingerprint })
        if (changed) {
            refreshGeneration += 1
            loadedConnectionKeys = emptyList()
            restoredConnectionKeys = emptyList()
            providerSavedAt = providerSavedAt.filterKeys { it in retained }
            val remaining = _uiState.value.providers.filter { it.providerId in retained }
                .map { it.copy(isLoading = false) }
            _uiState.value = CloudLibraryUiState(
                isLoaded = remaining.isNotEmpty(),
                isEnabled = request.enabled,
                providers = remaining,
            )
        }
        visibleOwner = request.owner
        visibleKeys = request.keys
    }

    private fun invalidateOwnershipLocked() {
        ownershipGeneration += 1
        refreshGeneration += 1
        ownership.clear()
        WebDavRepository.clearVisibleConnections()
        CloudStreamSource.clearOwnedTargets()
        admittedOwner = null
        visibleOwner = null
        visibleKeys = emptyList()
        loadedConnectionKeys = emptyList()
        restoredConnectionKeys = emptyList()
        providerSavedAt = emptyMap()
        _uiState.value = CloudLibraryUiState()
    }

    internal fun invalidateOwnership() = synchronized(refreshLock) { invalidateOwnershipLocked() }

    internal fun publishProfileOwnershipChange(publish: () -> Unit) = synchronized(refreshLock) {
        invalidateOwnershipLocked()
        publish()
    }

    // Settings/storage publication and invalidation are one synchronous boundary.
    // No provider API is invoked here.
    private fun invalidateProviderOwnershipLocked(providerIds: Set<String>) {
        if (providerIds.isEmpty()) return
        ownershipGeneration += 1
        refreshGeneration += 1
        ownership.revoke(providerIds)
        visibleKeys = visibleKeys.filterNot { it.providerId in providerIds }
        loadedConnectionKeys = emptyList()
        restoredConnectionKeys = emptyList()
        providerSavedAt = providerSavedAt.filterKeys { it !in providerIds }
        val remaining = _uiState.value.providers.filterNot { it.providerId in providerIds }
            .map { it.copy(isLoading = false) }
        _uiState.value = _uiState.value.copy(
            isLoaded = remaining.isNotEmpty(),
            isRefreshing = false,
            providers = remaining,
        )
    }

    internal fun commitCloudSettings(
        profileId: Int,
        expectedGeneration: Long,
        changed: Set<String>,
        disabled: Boolean,
        publish: () -> Unit,
    ): Boolean = synchronized(refreshLock) {
        if (ownershipGeneration != expectedGeneration || ProfileRepository.activeProfileId != profileId) {
            return@synchronized false
        }
        if (disabled) invalidateOwnershipLocked() else invalidateProviderOwnershipLocked(changed)
        publish()
        true
    }

    internal fun <T> updateOwnedProviderConfiguration(
        op: CloudOwnerOperation,
        prepare: () -> Pair<Set<String>, () -> T>,
    ): T? = withOwnerOperation(op) {
        val (changed, publish) = prepare()
        invalidateProviderOwnershipLocked(changed)
        publish()
    }

    internal suspend fun invalidateOwnershipAndDrainCacheWrites() {
        invalidateOwnership()
        // The auth reset gate prevents new publications while local data is wiped.
        cacheSaveMutex.lock()
        cacheSaveMutex.unlock()
    }

    private fun disable(request: CloudRequest) {
        withRequest(request) {
            reconcileRequestLocked(request)
            _uiState.value = CloudLibraryUiState(isLoaded = true, isEnabled = false)
        }
    }

    fun ensureLoaded() {
        val request = captureRequest() ?: return
        if (!request.enabled) {
            disable(request)
            return
        }
        val needsRefresh = withRequest(request) {
            reconcileRequestLocked(request)
            val state = _uiState.value
            !state.isRefreshing && (!state.isLoaded || request.keys != loadedConnectionKeys)
        } ?: false
        if (needsRefresh) refreshInternal(request, restoreCache = true)
    }

    fun refresh() {
        val request = captureRequest() ?: return
        if (!request.enabled) {
            disable(request)
            return
        }
        refreshInternal(request, restoreCache = false)
    }

    private fun beginRefresh(request: CloudRequest): Long? = withRequest(request) {
        reconcileRequestLocked(request)
        refreshGeneration += 1
        _uiState.update { current ->
            current.copy(
                isEnabled = true,
                isRefreshing = true,
                providers = current.providers.map { it.copy(isLoading = true, errorMessage = null) },
            )
        }
        refreshGeneration
    }

    private fun isRefreshCurrent(request: CloudRequest, generation: Long): Boolean =
        withRequest(request) { generation == refreshGeneration } == true

    private fun refreshInternal(request: CloudRequest, restoreCache: Boolean) {
        val generation = beginRefresh(request) ?: return
        scope.launch {
            try {
                val restored = restoreCache && restoreCachedState(request, generation)
                val previous = withRequest(request) {
                    _uiState.value.takeIf { generation == refreshGeneration }
                } ?: return@launch
                val now = Clock.System.now().toEpochMilliseconds()
                val savedAtSnapshot = synchronized(refreshLock) { providerSavedAt }
                val reusable = if (restored) {
                    reusableWebDavCloudLibraryItems(previous.providers, savedAtSnapshot, now)
                } else emptyMap()
                val refreshed = store.refresh(
                    capturedCredentials = request.credentials,
                    reusableItems = { providerId -> reusable[providerId] },
                    webDavOwner = request.operation(),
                    canStart = { isRefreshCurrent(request, generation) },
                ).keepingItemsOnFailure(previous)
                val reusedProviderIds = refreshed.providers.asSequence()
                    .filter { it.providerId in reusable && it.errorMessage.isNullOrBlank() }
                    .map { it.providerId }.toSet()
                publishRefreshResult(request, generation, refreshed, reusedProviderIds)
            } finally {
                finishRefreshIfCurrent(request, generation)
            }
        }
    }

    private fun finishRefreshIfCurrent(request: CloudRequest, generation: Long) {
        val finished = withRequest(request) {
            if (generation == refreshGeneration && _uiState.value.isRefreshing) {
                _uiState.update { current ->
                    current.copy(
                        isRefreshing = false,
                        providers = current.providers.map { it.copy(isLoading = false) },
                    )
                }
            }
            true
        } == true
        if (!finished) synchronized(refreshLock) {
            if (generation == refreshGeneration) invalidateOwnershipLocked()
        }
    }

    suspend fun findPlaybackTargetForProgress(
        contentId: String,
        videoId: String,
    ): CloudLibraryPlaybackTarget? =
        when (val result = findPlaybackTargetForProgressResult(contentId, videoId)) {
            is CloudLibraryPlaybackTargetLookupResult.Found -> result.target
            CloudLibraryPlaybackTargetLookupResult.Disabled,
            is CloudLibraryPlaybackTargetLookupResult.NotConnected,
            CloudLibraryPlaybackTargetLookupResult.NotFound,
            -> null
        }

    suspend fun findPlaybackTargetForProgressResult(
        contentId: String,
        videoId: String,
    ): CloudLibraryPlaybackTargetLookupResult {
        val request = captureRequest() ?: return CloudLibraryPlaybackTargetLookupResult.NotFound
        if (!request.enabled) {
            disable(request)
            return CloudLibraryPlaybackTargetLookupResult.Disabled
        }
        val providerId = cloudLibraryProviderId(contentId).ifBlank { cloudLibraryProviderId(videoId) }
        if (request.credentials.isEmpty() || (providerId.isNotBlank() &&
                request.credentials.none { it.provider.id.equals(providerId, ignoreCase = true) })) {
            return CloudLibraryPlaybackTargetLookupResult.NotConnected(
                providerName = providerId.takeIf { it.isNotBlank() }?.let(DebridProviders::displayName),
            )
        }
        val restoreGeneration = withRequest(request) {
            reconcileRequestLocked(request)
            refreshGeneration.takeIf {
                request.keys != loadedConnectionKeys && request.keys != restoredConnectionKeys
            }
        }
        if (restoreGeneration != null) restoreCachedState(request, restoreGeneration)
        val current = withRequest(request) {
            _uiState.value.findPlaybackTargetForProgress(contentId, videoId)
        }
        if (current != null) return CloudLibraryPlaybackTargetLookupResult.Found(current)
        val refreshed = refreshNow(request)
        val target = refreshed?.findPlaybackTargetForProgress(contentId, videoId)
        return if (target != null && isPlaybackTargetCurrent(target.item, target.file)) {
            CloudLibraryPlaybackTargetLookupResult.Found(target)
        } else CloudLibraryPlaybackTargetLookupResult.NotFound
    }

    internal fun currentOwnedState(): CloudLibraryUiState? {
        val request = captureRequest()?.takeIf { it.enabled } ?: return null
        return withRequest(request) {
            reconcileRequestLocked(request)
            _uiState.value
        }
    }

    private fun currentTargetLocked(item: CloudLibraryItem, file: CloudLibraryFile): CloudLibraryPlaybackTarget? =
        _uiState.value.currentOwnedPlaybackTarget(item, file, ownership.token(item.providerId))

    internal fun isPlaybackTargetCurrent(item: CloudLibraryItem, file: CloudLibraryFile): Boolean =
        withPlaybackTargetCurrent(item, file) { true } == true

    /** Final synchronous handoff must be ordered with source grant revocation. No suspension here. */
    internal fun <T> withPlaybackTargetCurrent(item: CloudLibraryItem, file: CloudLibraryFile, handoff: () -> T): T? {
        val request = captureRequest()?.takeIf { it.enabled } ?: return null
        return withRequest(request) {
            reconcileRequestLocked(request)
            if (currentTargetLocked(item, file) == null) null else handoff()
        }
    }

    suspend fun resolvePlayback(
        item: CloudLibraryItem,
        file: CloudLibraryFile,
    ): CloudLibraryPlaybackResult {
        val request = captureRequest() ?: return CloudLibraryPlaybackResult.NotPlayable
        if (!request.enabled) {
            return CloudLibraryPlaybackResult.Failed(getString(Res.string.cloud_library_playback_disabled))
        }
        val target = withRequest(request) {
            reconcileRequestLocked(request)
            currentTargetLocked(item, file)
        } ?: return CloudLibraryPlaybackResult.NotPlayable
        val credential = request.credentials.singleOrNull { it.provider.id == item.providerId }
            ?: return CloudLibraryPlaybackResult.MissingCredentials
        val result = store.resolvePlayback(credential, target.item, target.file, request.operation()) {
            withProfileOwnerOperation(request.operation()) {
                // Same-owner ordinary refreshes and unrelated provider changes keep this grant.
                visibleOwner == request.owner && currentTargetLocked(target.item, target.file) != null
            } == true
        }
        currentCoroutineContext().ensureActive()
        val current = captureRequest()?.takeIf { it.enabled } ?: return CloudLibraryPlaybackResult.NotPlayable
        val accepted = withRequest(current) {
            reconcileRequestLocked(current)
            val currentTarget = currentTargetLocked(target.item, target.file) ?: return@withRequest false
            if (result is CloudLibraryPlaybackResult.Success && result.url.isNotBlank()) {
                _uiState.update {
                    it.withResolvedPlaybackUrl(currentTarget.item, currentTarget.file, result.url)
                }
            }
            true
        } == true
        return if (accepted) result else CloudLibraryPlaybackResult.NotPlayable
    }

    private suspend fun refreshNow(request: CloudRequest): CloudLibraryUiState? {
        val generation = beginRefresh(request) ?: return null
        try {
            val previous = withRequest(request) {
                _uiState.value.takeIf { generation == refreshGeneration }
            } ?: return null
            val refreshed = store.refresh(
                capturedCredentials = request.credentials,
                webDavOwner = request.operation(),
                canStart = { isRefreshCurrent(request, generation) },
            ).keepingItemsOnFailure(previous)
            if (!publishRefreshResult(request, generation, refreshed)) return null
            return withRequest(request) {
                _uiState.value.takeIf { generation == refreshGeneration }
            }
        } finally {
            finishRefreshIfCurrent(request, generation)
        }
    }

    private fun ownedProviders(providers: List<CloudLibraryProviderState>): List<CloudLibraryProviderState> =
        providers.mapNotNull { state ->
            val token = ownership.token(state.providerId) ?: return@mapNotNull null
            state.copy(items = state.items.map { it.copy(sourceToken = token) })
        }

    private suspend fun restoreCachedState(request: CloudRequest, generation: Long): Boolean {
        if (request.keys.isEmpty()) return false
        val cached = withContext(Dispatchers.Default) {
            CloudLibraryCacheStore.load(
                signature = request.cacheSignature(),
                profileId = request.owner.profileId,
                providersById = request.credentials.associate { it.provider.id to it.provider },
            )
        } ?: return false
        return withRequest(request) {
            if (generation != refreshGeneration ||
                request.keys == loadedConnectionKeys || request.keys == restoredConnectionKeys
            ) return@withRequest false
            restoredConnectionKeys = request.keys
            providerSavedAt = cached.savedAtEpochMs
            _uiState.update { current ->
                current.copy(
                    isLoaded = true,
                    isEnabled = true,
                    providers = ownedProviders(cached.providers).map { it.copy(isLoading = current.isRefreshing) },
                )
            }
            true
        } == true
    }

    private suspend fun publishRefreshResult(
        request: CloudRequest,
        generation: Long,
        refreshed: CloudLibraryUiState,
        reusedProviderIds: Set<String> = emptySet(),
    ): Boolean {
        val applied = withRequest(request) {
            if (generation != refreshGeneration) return@withRequest false
            loadedConnectionKeys = request.keys
            _uiState.value = refreshed.copy(providers = ownedProviders(refreshed.providers))
            true
        } == true
        if (!applied) {
            synchronized(refreshLock) {
                // A stale completion must not clear a newer request, but cannot leave
                // its own old rows/spinner visible after losing the account boundary.
                if (generation == refreshGeneration) invalidateOwnershipLocked()
            }
            return false
        }
        cacheSaveMutex.lock()
        try {
            val savedAt = withRequest(request) {
                if (generation != refreshGeneration) return@withRequest null
                val now = Clock.System.now().toEpochMilliseconds()
                providerSavedAt = refreshed.providers.associate { provider ->
                    val old = providerSavedAt[provider.providerId] ?: 0L
                    provider.providerId to when {
                        provider.providerId in reusedProviderIds -> old
                        provider.errorMessage.isNullOrBlank() -> now
                        else -> 0L
                    }
                }
                providerSavedAt
            }
            if (savedAt != null) CloudLibraryCacheStore.save(
                signature = request.cacheSignature(),
                providers = refreshed.providers,
                savedAtEpochMs = savedAt,
                profileId = request.owner.profileId,
            )
        } finally {
            cacheSaveMutex.unlock()
        }
        return true
    }
}

internal fun CloudLibraryUiState.currentOwnedPlaybackTarget(
    item: CloudLibraryItem,
    file: CloudLibraryFile,
    token: Any?,
): CloudLibraryPlaybackTarget? {
    if (token == null || item.sourceToken !== token) return null
    val provider = providers.singleOrNull { it.providerId == item.providerId } ?: return null
    val currentItem = provider.items.singleOrNull { it.stableKey == item.stableKey && it.sourceToken === token }
        ?: return null
    val currentFile = currentItem.files.singleOrNull { it.stableKey == file.stableKey && it.playable }
        ?: return null
    return CloudLibraryPlaybackTarget(currentItem, currentFile)
}

internal fun CloudLibraryUiState.keepingItemsOnFailure(
    previous: CloudLibraryUiState,
): CloudLibraryUiState =
    copy(
        providers = providers.map { providerState ->
            if (providerState.errorMessage.isNullOrBlank() || providerState.items.isNotEmpty()) {
                return@map providerState
            }
            val previousItems = previous.providers
                .firstOrNull { it.providerId == providerState.providerId }
                ?.items
                .orEmpty()
            if (previousItems.isEmpty()) providerState else providerState.copy(items = previousItems)
        },
    )

internal fun CloudLibraryUiState.findPlaybackTargetForProgress(
    contentId: String,
    videoId: String,
): CloudLibraryPlaybackTarget? {
    val normalizedContentId = contentId.trim()
    val normalizedVideoId = videoId.trim()
    if (normalizedContentId.isBlank()) return null

    var singleMatchingItem: CloudLibraryItem? = null
    var hasMultipleMatchingItems = false
    for (providerState in providers) {
        for (item in providerState.items) {
            if (item.stableKey != normalizedContentId) continue

            if (singleMatchingItem == null) {
                singleMatchingItem = item
            } else {
                hasMultipleMatchingItems = true
            }

            for (file in item.files) {
                if (file.playable && item.playbackVideoId(file) == normalizedVideoId) {
                    return CloudLibraryPlaybackTarget(item = item, file = file)
                }
            }
        }
    }

    if (hasMultipleMatchingItems) return null
    val singleItem = singleMatchingItem ?: return null
    var singlePlayableFile: CloudLibraryFile? = null
    for (file in singleItem.files) {
        if (!file.playable) continue
        if (singlePlayableFile != null) return null
        singlePlayableFile = file
    }
    val singleFile = singlePlayableFile ?: return null
    return CloudLibraryPlaybackTarget(item = singleItem, file = singleFile)
}

internal fun CloudLibraryUiState.withResolvedPlaybackUrl(
    item: CloudLibraryItem,
    file: CloudLibraryFile,
    url: String,
): CloudLibraryUiState {
    val normalizedUrl = url.trim().takeIf { it.isNotBlank() } ?: return this
    val targetItemKey = item.stableKey
    val targetFileKey = file.stableKey
    var didUpdate = false
    val updatedProviders = providers.map { providerState ->
        if (providerState.providerId != item.providerId) return@map providerState
        val updatedItems = providerState.items.map { candidateItem ->
            if (candidateItem.stableKey != targetItemKey) return@map candidateItem
            val updatedFiles = candidateItem.files.map { candidateFile ->
                if (candidateFile.stableKey != targetFileKey) {
                    candidateFile
                } else {
                    didUpdate = true
                    candidateFile.copy(playbackUrl = normalizedUrl)
                }
            }
            candidateItem.copy(files = updatedFiles)
        }
        providerState.copy(items = updatedItems)
    }
    return if (didUpdate) {
        copy(providers = updatedProviders)
    } else {
        this
    }
}


private fun cloudCredentialFingerprint(apiKey: String): String =
    // Reuse the already cross-platform SHA-256 implementation used for profile PIN material.
    com.nuvio.app.features.profiles.ProfilePinCrypto.sha256Hex(apiKey)
