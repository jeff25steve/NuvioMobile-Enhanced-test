package com.nuvio.app.features.cloud

import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.debrid.DebridServiceCredential
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.supports
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    ): CloudLibraryUiState {
        val credentials = credentialsProvider()
            .filter { credential -> credential.provider.supports(DebridProviderCapability.CloudLibrary) }

        val providerStates = coroutineScope {
            credentials.map { credential ->
                async {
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

                    api.listItems(credential)
                        .fold(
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
        val api = providerApis.firstOrNull { it.supportsProviderId(item.providerId) }
            ?: return CloudLibraryPlaybackResult.Failed()
        api.cachedPlaybackResult(item, file)?.let { return it }
        return api.resolvePlayback(
            apiKey = credential.apiKey,
            item = item,
            file = file,
        )
    }
}

object CloudLibraryRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val store = CloudLibraryStore(
        credentialsProvider = {
            DebridSettingsRepository.ensureLoaded()
            DebridProviders.configuredServices(DebridSettingsRepository.snapshot()) + WebDavRepository.credentials()
        },
        providerApis = CloudLibraryProviderApis.all(),
    )
    private val _uiState = MutableStateFlow(CloudLibraryUiState())
    private val refreshLock = SynchronizedObject()
    private val cacheSaveMutex = Mutex()
    private var refreshGeneration = 0L
    private var loadedConnectionKeys: List<CloudConnectionKey> = emptyList()
    private var restoredConnectionKeys: List<CloudConnectionKey> = emptyList()
    private var providerSavedAt: Map<String, Long> = emptyMap()
    val uiState = _uiState.asStateFlow()

    fun ensureLoaded() {
        DebridSettingsRepository.ensureLoaded()
        if (!DebridSettingsRepository.snapshot().cloudLibraryEnabled) {
            invalidateRefreshesAndDisable()
            return
        }
        val current = _uiState.value
        if (current.isRefreshing) return
        val connectedKeys = connectedCloudConnectionKeys()
        val needsRefresh = synchronized(refreshLock) {
            !current.isLoaded || connectedKeys != loadedConnectionKeys
        }
        if (needsRefresh) {
            refreshInternal(cachedKeys = connectedKeys)
        }
    }

    fun refresh() {
        refreshInternal(cachedKeys = null)
    }

    private fun refreshInternal(cachedKeys: List<CloudConnectionKey>?) {
        DebridSettingsRepository.ensureLoaded()
        val requestGeneration = beginRefreshGeneration()
        if (!DebridSettingsRepository.snapshot().cloudLibraryEnabled) {
            invalidateRefreshesAndDisable()
            return
        }
        val requestedConnectionKeys = connectedCloudConnectionKeys()
        if (!markRefreshStarted(requestGeneration)) return
        scope.launch {
            val restoredCache = cachedKeys != null && restoreCachedState(cachedKeys, requestGeneration)
            if (!isRefreshGenerationCurrent(requestGeneration)) return@launch
            val previous = _uiState.value
            val now = Clock.System.now().toEpochMilliseconds()
            val savedAtSnapshot = synchronized(refreshLock) { providerSavedAt }
            val reusableItems = if (restoredCache) {
                reusableWebDavCloudLibraryItems(
                    providers = previous.providers,
                    savedAtEpochMs = savedAtSnapshot,
                    nowEpochMs = now,
                )
            } else {
                emptyMap()
            }
            val refreshed = store.refresh { providerId ->
                reusableItems[providerId]
            }.keepingItemsOnFailure(previous)
            val reusedProviderIds = refreshed.providers
                .asSequence()
                .filter { it.providerId in reusableItems && it.errorMessage.isNullOrBlank() }
                .map { it.providerId }
                .toSet()
            publishRefreshResult(
                requestGeneration = requestGeneration,
                requestedConnectionKeys = requestedConnectionKeys,
                refreshed = refreshed,
                reusedProviderIds = reusedProviderIds,
            )
        }
    }

    suspend fun findPlaybackTargetForProgress(
        contentId: String,
        videoId: String,
    ): CloudLibraryPlaybackTarget? =
        when (val result = findPlaybackTargetForProgressResult(contentId = contentId, videoId = videoId)) {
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
        DebridSettingsRepository.ensureLoaded()
        if (!DebridSettingsRepository.snapshot().cloudLibraryEnabled) {
            invalidateRefreshesAndDisable()
            return CloudLibraryPlaybackTargetLookupResult.Disabled
        }

        val providerId = cloudLibraryProviderId(contentId)
            .ifBlank { cloudLibraryProviderId(videoId) }
        val connectedCredentials = connectedCloudCredentials()
        if (connectedCredentials.isEmpty()) {
            return CloudLibraryPlaybackTargetLookupResult.NotConnected(
                providerName = providerId.takeIf { it.isNotBlank() }?.let(DebridProviders::displayName),
            )
        }
        if (
            providerId.isNotBlank() &&
            connectedCredentials.none { credential -> credential.provider.id.equals(providerId, ignoreCase = true) }
        ) {
            return CloudLibraryPlaybackTargetLookupResult.NotConnected(
                providerName = DebridProviders.displayName(providerId),
            )
        }

        val connectedKeys = connectedCloudConnectionKeys()
        val shouldRestoreCache = synchronized(refreshLock) {
            connectedKeys != loadedConnectionKeys && connectedKeys != restoredConnectionKeys
        }
        if (shouldRestoreCache) {
            val restoreGeneration = synchronized(refreshLock) { refreshGeneration }
            restoreCachedState(connectedKeys, restoreGeneration)
        }

        _uiState.value.findPlaybackTargetForProgress(
            contentId = contentId,
            videoId = videoId,
        )?.let { target -> return CloudLibraryPlaybackTargetLookupResult.Found(target) }

        val refreshed = refreshNow()
        val refreshedTarget = refreshed.findPlaybackTargetForProgress(
            contentId = contentId,
            videoId = videoId,
        )
        return if (refreshedTarget != null) {
            CloudLibraryPlaybackTargetLookupResult.Found(refreshedTarget)
        } else {
            CloudLibraryPlaybackTargetLookupResult.NotFound
        }
    }

    suspend fun resolvePlayback(
        item: CloudLibraryItem,
        file: CloudLibraryFile,
    ): CloudLibraryPlaybackResult {
        DebridSettingsRepository.ensureLoaded()
        if (!DebridSettingsRepository.snapshot().cloudLibraryEnabled) {
            return CloudLibraryPlaybackResult.Failed(getString(Res.string.cloud_library_playback_disabled))
        }
        val result = store.resolvePlayback(item, file)
        if (result is CloudLibraryPlaybackResult.Success) {
            rememberResolvedPlaybackUrl(item = item, file = file, url = result.url)
        }
        return result
    }

    private fun rememberResolvedPlaybackUrl(
        item: CloudLibraryItem,
        file: CloudLibraryFile,
        url: String,
    ) {
        if (url.isBlank()) return
        _uiState.update { current ->
            current.withResolvedPlaybackUrl(
                item = item,
                file = file,
                url = url,
            )
        }
    }

    private fun connectedCloudCredentials(): List<DebridServiceCredential> =
        DebridSettingsRepository.snapshot()
            .takeIf { settings -> settings.cloudLibraryEnabled }
            ?.let { settings -> DebridProviders.configuredServices(settings) + WebDavRepository.credentials() }
            .orEmpty()
            .filter { credential -> credential.provider.supports(DebridProviderCapability.CloudLibrary) }

    private fun connectedCloudConnectionKeys(): List<CloudConnectionKey> =
        connectedCloudCredentials().map { credential ->
            CloudConnectionKey(
                providerId = credential.provider.id,
                apiKeyFingerprint = cloudCredentialFingerprint(credential.apiKey),
            )
        }.sortedBy { it.providerId }

    private suspend fun refreshNow(): CloudLibraryUiState {
        DebridSettingsRepository.ensureLoaded()
        val requestGeneration = beginRefreshGeneration()
        if (!DebridSettingsRepository.snapshot().cloudLibraryEnabled) {
            invalidateRefreshesAndDisable()
            return _uiState.value
        }
        val requestedConnectionKeys = connectedCloudConnectionKeys()
        if (!markRefreshStarted(requestGeneration)) return _uiState.value
        val previous = _uiState.value
        val refreshed = store.refresh().keepingItemsOnFailure(previous)
        publishRefreshResult(
            requestGeneration = requestGeneration,
            requestedConnectionKeys = requestedConnectionKeys,
            refreshed = refreshed,
        )
        return _uiState.value
    }

    private suspend fun restoreCachedState(keys: List<CloudConnectionKey>, requestGeneration: Long): Boolean {
        if (keys.isEmpty()) return false
        val cached = withContext(Dispatchers.Default) {
            CloudLibraryCacheStore.load(keys.cacheSignature())
        } ?: return false
        val applied = synchronized(refreshLock) {
            if (
                !shouldApplyCloudLibraryCacheRestore(
                    requestGeneration = requestGeneration,
                    latestRequestGeneration = refreshGeneration,
                    requestedConnectionSignature = keys.cacheSignature(),
                    currentConnectionSignature = connectedCloudConnectionKeys().cacheSignature(),
                    loadedConnectionSignature = loadedConnectionKeys
                        .takeIf { it.isNotEmpty() }
                        ?.cacheSignature(),
                    restoredConnectionSignature = restoredConnectionKeys
                        .takeIf { it.isNotEmpty() }
                        ?.cacheSignature(),
                )
            ) return@synchronized false
            restoredConnectionKeys = keys
            providerSavedAt = cached.savedAtEpochMs
            _uiState.update { current ->
                current.copy(
                    isLoaded = true,
                    isEnabled = true,
                    providers = cached.providers.map { providerState ->
                        providerState.copy(isLoading = current.isRefreshing)
                    },
                )
            }
            true
        }
        return applied
    }

    private fun beginRefreshGeneration(): Long = synchronized(refreshLock) {
        refreshGeneration += 1
        refreshGeneration
    }

    private fun markRefreshStarted(requestGeneration: Long): Boolean = synchronized(refreshLock) {
        if (requestGeneration != refreshGeneration) return@synchronized false
        _uiState.update { current ->
            current.copy(
                isEnabled = true,
                isRefreshing = true,
                providers = current.providers.map { it.copy(isLoading = true, errorMessage = null) },
            )
        }
        true
    }

    private fun isRefreshGenerationCurrent(requestGeneration: Long): Boolean =
        synchronized(refreshLock) { requestGeneration == refreshGeneration }

    private fun invalidateRefreshesAndDisable() {
        synchronized(refreshLock) {
            refreshGeneration += 1
            loadedConnectionKeys = emptyList()
            restoredConnectionKeys = emptyList()
            providerSavedAt = emptyMap()
            _uiState.value = CloudLibraryUiState(isLoaded = true, isEnabled = false)
        }
    }

    private suspend fun publishRefreshResult(
        requestGeneration: Long,
        requestedConnectionKeys: List<CloudConnectionKey>,
        refreshed: CloudLibraryUiState,
        reusedProviderIds: Set<String> = emptySet(),
    ) {
        var currentConnectionKeys: List<CloudConnectionKey> = emptyList()
        var shouldReloadForChangedConnections = false
        val applied = synchronized(refreshLock) {
            currentConnectionKeys = connectedCloudConnectionKeys()
            val cloudLibraryEnabled = DebridSettingsRepository.snapshot().cloudLibraryEnabled
            if (
                !shouldApplyCloudLibraryRefresh(
                    requestGeneration = requestGeneration,
                    latestRequestGeneration = refreshGeneration,
                    requestedConnectionSignature = requestedConnectionKeys.cacheSignature(),
                    currentConnectionSignature = currentConnectionKeys.cacheSignature(),
                    cloudLibraryEnabled = cloudLibraryEnabled,
                )
            ) {
                if (requestGeneration == refreshGeneration) {
                    if (!cloudLibraryEnabled) {
                        refreshGeneration += 1
                        loadedConnectionKeys = emptyList()
                        restoredConnectionKeys = emptyList()
                        _uiState.value = CloudLibraryUiState(isLoaded = true, isEnabled = false)
                    } else {
                        _uiState.update { current ->
                            current.copy(
                                isRefreshing = false,
                                providers = current.providers.map { it.copy(isLoading = false) },
                            )
                        }
                        shouldReloadForChangedConnections = true
                    }
                }
                false
            } else {
                loadedConnectionKeys = currentConnectionKeys
                _uiState.value = refreshed
                true
            }
        }
        if (shouldReloadForChangedConnections) {
            scope.launch { ensureLoaded() }
        }
        if (applied) {
            cacheSaveMutex.lock()
            try {
                val savedAtSnapshot = synchronized(refreshLock) {
                    val stillCurrent = requestGeneration == refreshGeneration &&
                        connectedCloudConnectionKeys() == currentConnectionKeys &&
                        DebridSettingsRepository.snapshot().cloudLibraryEnabled
                    if (!stillCurrent) {
                        null
                    } else {
                        val now = Clock.System.now().toEpochMilliseconds()
                        providerSavedAt = refreshed.providers.associate { provider ->
                            val previousSavedAt = providerSavedAt[provider.providerId] ?: 0L
                            provider.providerId to when {
                                provider.providerId in reusedProviderIds -> previousSavedAt
                                provider.errorMessage.isNullOrBlank() -> now
                                else -> 0L
                            }
                        }
                        providerSavedAt
                    }
                }
                savedAtSnapshot?.let { savedAt ->
                    CloudLibraryCacheStore.save(
                        currentConnectionKeys.cacheSignature(),
                        refreshed.providers,
                        savedAt,
                    )
                }
            } finally {
                cacheSaveMutex.unlock()
            }
        }
    }

    private fun List<CloudConnectionKey>.cacheSignature(): List<String> =
        map { key -> "${key.providerId}:${key.apiKeyFingerprint}" }

    private data class CloudConnectionKey(
        val providerId: String,
        val apiKeyFingerprint: String,
    )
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
