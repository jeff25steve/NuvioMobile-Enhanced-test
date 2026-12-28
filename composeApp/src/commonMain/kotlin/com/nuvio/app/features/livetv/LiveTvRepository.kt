package com.nuvio.app.features.livetv

import co.touchlab.kermit.Logger
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfilePinCrypto
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.player.PlaybackDrm
import com.nuvio.app.features.player.parseKodiDrm
import io.ktor.http.decodeURLQueryComponent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withContext
import kotlin.random.Random
import kotlin.time.Clock

object LiveTvRepository {
    private val log = Logger.withTag("LiveTvRepository")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _uiState = MutableStateFlow(LiveTvUiState())
    val uiState: StateFlow<LiveTvUiState> = _uiState.asStateFlow()

    private val localSettingsWarmupGeneration = LiveTvRequestGeneration()
    private var startupSettingsWarmupRevoked = false
    private var hasLoaded = false
    private var loadedAccountUserId: String? = null
    private var loadedProfileIndex: Int? = null
    private var channelsRequested = false
    private var channelsSignature: String? = null
    private var refreshJob: Job? = null
    private val channelRefreshGeneration = LiveTvRequestGeneration()
    private var restoredEpg: LiveTvCachedEpg? = null
    private var epgJob: Job? = null
    private val epgRefreshGeneration = LiveTvRequestGeneration()
    private var detectedEpgUrls: List<String> = emptyList()
    private val epgGuideCache = mutableMapOf<String, LiveTvCachedEpgGuide>()

    private fun localSettingsOwner() = LiveTvLocalSettingsOwner(
        accountUserId = (AuthRepository.state.value as? AuthState.Authenticated)?.userId.orEmpty(),
        profileIndex = ProfileRepository.activeProfileId,
        profileRevision = ProfileRepository.profileSettingsRevocations.value,
    )

    private fun isLoadedFor(owner: LiveTvLocalSettingsOwner): Boolean =
        hasLoaded && loadedAccountUserId == owner.accountUserId && loadedProfileIndex == owner.profileIndex

    fun ensureLoaded() {
        val owner = localSettingsOwner()
        if (isLoadedFor(owner)) return
        if (hasLoaded) resetInMemoryState()
        localSettingsWarmupGeneration.invalidate()
        publishLocalSettings(owner, readLocalSettings())
    }

    /** Startup's asynchronous reader must not publish after a synchronous profile reload. */
    internal suspend fun preloadLocalSettings() {
        var sessionLease: AuthRepository.OpenSessionLease? = null
        runLiveTvLocalSettingsWarmup(
            stateDispatcher = Dispatchers.Main,
            readDispatcher = Dispatchers.IO,
            begin = begin@{
                if (startupSettingsWarmupRevoked) return@begin null
                val owner = localSettingsOwner()
                if (isLoadedFor(owner)) return@begin null
                // Authenticated startup cannot admit new work during a reserved account reset.
                // Cached unauthenticated startup is local-only, and clear revokes it permanently.
                if (AuthRepository.state.value is AuthState.Authenticated) {
                    sessionLease = AuthRepository.captureOpenSessionLease() ?: return@begin null
                }
                if (hasLoaded) resetInMemoryState()
                LiveTvLocalSettingsTicket(owner, localSettingsWarmupGeneration.begin())
            },
            read = ::readLocalSettings,
            publishIfCurrent = { ticket, snapshot ->
                val publish = {
                    if (!startupSettingsWarmupRevoked &&
                        ticket.owner == localSettingsOwner() &&
                        localSettingsWarmupGeneration.isCurrent(ticket.generation) &&
                        !isLoadedFor(ticket.owner)
                    ) {
                        publishLocalSettings(ticket.owner, snapshot)
                    }
                }
                val admittedLease = sessionLease
                if (admittedLease != null) {
                    AuthRepository.runIfOpenSessionLeaseCurrent(admittedLease, publish)
                } else {
                    publish()
                }
            },
        )
    }

    private fun readLocalSettings(): LiveTvUiState {
        val playlists = loadSavedPlaylists()
        return LiveTvUiState(
            isLoaded = true,
            playlistUrl = playlists.firstEnabledUrlSource(),
            playlists = playlists,
            stalkerSettings = LiveTvStorage.loadStalkerSettings(),
            xtreamSettings = LiveTvStorage.loadXtreamSettings(),
            favoriteChannelIds = loadFavoriteChannelIds(),
            lastWatchedChannelId = LiveTvStorage.loadLastWatchedChannelId(),
            recentChannelIds = loadRecentChannelIds(),
            isChannelGridEnabled = LiveTvStorage.loadChannelViewMode() == "grid",
            isNavigationEnabled = LiveTvStorage.loadNavigationEnabled() ?: true,
            epgSources = decodeEpgSources(LiveTvStorage.loadEpgSourcesBlob().orEmpty()),
            isEpgAutoDetectEnabled = LiveTvStorage.loadEpgAutoDetectEnabled() ?: true,
        )
    }

    private fun publishLocalSettings(owner: LiveTvLocalSettingsOwner, state: LiveTvUiState) {
        loadedAccountUserId = owner.accountUserId
        loadedProfileIndex = owner.profileIndex
        hasLoaded = true
        _uiState.value = state
        publishNavigationVisibility()
    }

    fun onProfileChanged() {
        resetInMemoryState()
        ensureLoaded()
    }

    suspend fun clearLocalState() {
        val activeJobs = withContext(Dispatchers.Main) {
            listOfNotNull(refreshJob, epgJob).also {
                // The application startup scope survives account cleanup. Do not let it
                // admit new warmup work while old storage is being wiped.
                startupSettingsWarmupRevoked = true
                resetInMemoryState()
            }
        }
        activeJobs.joinAll()
    }

    private fun cancelPendingRefreshJobs() {
        refreshJob?.cancel()
        refreshJob = null
        epgRefreshGeneration.invalidate()
        epgJob?.cancel()
        epgJob = null
    }

    private fun resetInMemoryState() {
        localSettingsWarmupGeneration.invalidate()
        channelRefreshGeneration.invalidate()
        epgRefreshGeneration.invalidate()
        refreshJob?.cancel()
        refreshJob = null
        epgJob?.cancel()
        epgJob = null
        hasLoaded = false
        loadedAccountUserId = null
        loadedProfileIndex = null
        channelsRequested = false
        channelsSignature = null
        restoredEpg = null
        detectedEpgUrls = emptyList()
        epgGuideCache.clear()
        clearCachedStalkerSession()
        _uiState.value = LiveTvUiState()
        publishNavigationVisibility()
    }

    fun ensureChannelsLoaded() {
        ensureLoaded()
        if (channelsRequested) return
        channelsRequested = true
        val state = _uiState.value
        if (!state.hasPlaylist) return
        val signature = currentLiveTvChannelSourceSignature(state)
        _uiState.value = state.copy(isLoading = true, errorMessage = null)
        refreshJob = scope.launch {
            val cachedChannels = withContext(Dispatchers.Default) { LiveTvCacheStore.loadChannels() }
                ?.takeIf { it.signature == signature && it.channels.isNotEmpty() }
            restoredEpg = withContext(Dispatchers.Default) { LiveTvCacheStore.loadEpg() }
            if (cachedChannels != null && currentLiveTvChannelSourceSignature(_uiState.value) == signature) {
                detectedEpgUrls = cachedChannels.epgUrls
                channelsSignature = signature
                _uiState.value = _uiState.value.copy(
                    channels = cachedChannels.channels,
                    isLoading = false,
                    errorMessage = null,
                )
                refreshEpg(force = false)
                return@launch
            }
            refresh()
        }
    }

    fun savePlaylistUrl(url: String) {
        ensureLoaded()
        val normalized = url.trim()
        val playlists = if (normalized.isBlank()) {
            emptyList()
        } else {
            listOf(createUrlPlaylist(normalized))
        }
        persistPlaylists(playlists)
        _uiState.value = _uiState.value.copy(
            playlistUrl = playlists.firstEnabledUrlSource(),
            playlists = playlists,
            channels = emptyList(),
            isLoading = false,
            errorMessage = null,
        )
        publishNavigationVisibility()
        refresh()
    }

    fun addPlaylistUrl(url: String) {
        addPlaylistUrl(name = null, url = url)
    }

    fun addPlaylistUrl(name: String?, url: String) {
        ensureLoaded()
        val normalized = url.trim()
        if (normalized.isBlank()) return

        val current = _uiState.value.playlists
        if (current.any { it.type == LiveTvPlaylistType.Url && it.source.equals(normalized, ignoreCase = true) }) {
            return
        }

        val playlists = current + createUrlPlaylist(normalized, name)
        persistPlaylists(playlists)
        _uiState.value = _uiState.value.copy(
            playlistUrl = playlists.firstEnabledUrlSource(),
            playlists = playlists,
            errorMessage = null,
        )
        publishNavigationVisibility()
        refresh()
    }

    fun addLocalPlaylist(fileName: String?, content: String) {
        addLocalPlaylist(name = null, fileName = fileName, content = content)
    }

    fun addLocalPlaylist(name: String?, fileName: String?, content: String) {
        ensureLoaded()
        val normalizedContent = content.trim()
        if (normalizedContent.isBlank()) return

        val fallbackName = name?.trim()?.takeIf(String::isNotBlank)
            ?: fileName
                ?.let { file -> file.substringBeforeLast('.', missingDelimiterValue = file) }
                ?.trim()
                ?.takeIf(String::isNotBlank)
            ?: "Local playlist"
        val playlist = LiveTvPlaylist(
            id = stablePlaylistId("local:${fallbackName}:${normalizedContent.hashCode()}:${Random.nextInt()}", _uiState.value.playlists.size),
            name = fallbackName,
            type = LiveTvPlaylistType.LocalFile,
            source = normalizedContent,
            isEnabled = true,
        )
        val playlists = _uiState.value.playlists + playlist
        persistPlaylists(playlists)
        _uiState.value = _uiState.value.copy(
            playlistUrl = playlists.firstEnabledUrlSource(),
            playlists = playlists,
            errorMessage = null,
        )
        publishNavigationVisibility()
        refresh()
    }

    fun updatePlaylist(playlistId: String, name: String, source: String) {
        ensureLoaded()
        val current = _uiState.value.playlists
        val existing = current.firstOrNull { it.id == playlistId } ?: return
        val normalizedName = name.trim().ifBlank { existing.name }
        val normalizedSource = source.trim()
        if (normalizedSource.isBlank()) return
        if (existing.type == LiveTvPlaylistType.Url && current.any {
                it.id != playlistId &&
                    it.type == LiveTvPlaylistType.Url &&
                    it.source.equals(normalizedSource, ignoreCase = true)
            }
        ) {
            return
        }

        val playlists = current.map { playlist ->
            if (playlist.id == playlistId) {
                playlist.copy(
                    name = normalizedName,
                    source = normalizedSource,
                )
            } else {
                playlist
            }
        }
        persistPlaylists(playlists)
        _uiState.value = _uiState.value.copy(
            playlistUrl = playlists.firstEnabledUrlSource(),
            playlists = playlists,
            errorMessage = null,
        )
        publishNavigationVisibility()
        refresh()
    }

    fun removePlaylist(playlistId: String) {
        ensureLoaded()
        val playlists = _uiState.value.playlists.filterNot { it.id == playlistId }
        persistPlaylists(playlists)
        _uiState.value = _uiState.value.copy(
            playlistUrl = playlists.firstEnabledUrlSource(),
            playlists = playlists,
            channels = emptyList(),
            isLoading = false,
            errorMessage = null,
        )
        publishNavigationVisibility()
        refresh()
    }

    fun setPlaylistEnabled(playlistId: String, isEnabled: Boolean) {
        ensureLoaded()
        val current = _uiState.value.playlists
        if (current.none { it.id == playlistId }) return

        val playlists = current.map { playlist ->
            if (playlist.id == playlistId) {
                playlist.copy(isEnabled = isEnabled)
            } else {
                playlist
            }
        }
        persistPlaylists(playlists)
        _uiState.value = _uiState.value.copy(
            playlistUrl = playlists.firstEnabledUrlSource(),
            playlists = playlists,
            channels = emptyList(),
            isLoading = false,
            errorMessage = null,
        )
        publishNavigationVisibility()
        refresh()
    }

    fun setNavigationEnabled(enabled: Boolean) {
        ensureLoaded()
        if (_uiState.value.isNavigationEnabled == enabled) return

        LiveTvStorage.saveNavigationEnabled(enabled)
        _uiState.value = _uiState.value.copy(isNavigationEnabled = enabled)
        publishNavigationVisibility()
    }

    fun saveStalkerSettings(settings: LiveTvStalkerSettings) {
        ensureLoaded()
        val normalized = settings.copy(
            portalUrl = settings.portalUrl.trim().trimEnd('/'),
            macAddress = settings.macAddress.trim().uppercase(),
            username = settings.username.trim(),
            password = settings.password.trim(),
        )
        LiveTvStorage.saveStalkerSettings(normalized)
        _uiState.value = _uiState.value.copy(stalkerSettings = normalized, errorMessage = null)
        publishNavigationVisibility()
        refresh()
    }

    fun saveXtreamSettings(settings: LiveTvXtreamSettings) {
        ensureLoaded()
        val normalized = settings.copy(
            serverUrl = settings.serverUrl.trim().trimEnd('/').substringBefore("/player_api.php").trimEnd('/'),
            username = settings.username.trim(),
            password = settings.password.trim(),
        )
        LiveTvStorage.saveXtreamSettings(normalized)
        _uiState.value = _uiState.value.copy(xtreamSettings = normalized, errorMessage = null)
        publishNavigationVisibility()
        refresh()
    }

    fun removeStalker() = saveStalkerSettings(LiveTvStalkerSettings())
    fun removeXtream() = saveXtreamSettings(LiveTvXtreamSettings())

    fun reloadChannels() {
        refresh()
    }

    fun reloadEpg() {
        refreshEpg(force = true)
    }

    suspend fun prepareForPlayback(channel: LiveTvChannel): LiveTvChannel {
        val playable = if (channel.stalkerCommand.isNullOrBlank()) channel
        else preparePortalChannelForPlayback(channel, _uiState.value.stalkerSettings)
        return playable
    }

    fun refresh() {
        ensureLoaded()
        val generation = channelRefreshGeneration.begin()
        val currentState = _uiState.value
        val playlists = currentState.playlists
        if (!currentState.hasPlaylist) {
            cancelPendingRefreshJobs()
            channelsSignature = null
            restoredEpg = null
            detectedEpgUrls = emptyList()
            _uiState.value = _uiState.value.copy(
                playlistUrl = "",
                playlists = emptyList(),
                channels = emptyList(),
                isLoading = false,
                errorMessage = null,
                epgPrograms = emptyMap(),
                isEpgLoading = false,
                epgErrorMessage = null,
            )
            publishNavigationVisibility()
            return
        }

        val enabledPlaylists = playlists.filter { it.isEnabled }
        val hasEnabledPortal = (currentState.xtreamSettings.isConfigured && currentState.xtreamSettings.isEnabled) ||
            (currentState.stalkerSettings.isConfigured && currentState.stalkerSettings.isEnabled)
        if (enabledPlaylists.isEmpty() && !hasEnabledPortal) {
            cancelPendingRefreshJobs()
            channelsSignature = null
            restoredEpg = null
            detectedEpgUrls = emptyList()
            _uiState.value = _uiState.value.copy(
                playlistUrl = "",
                playlists = playlists,
                channels = emptyList(),
                isLoading = false,
                errorMessage = null,
                epgPrograms = emptyMap(),
                isEpgLoading = false,
                epgErrorMessage = null,
            )
            return
        }

        channelsRequested = true
        val signature = currentLiveTvChannelSourceSignature(currentState)
        _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
        refreshJob?.cancel()
        refreshJob = scope.launch {
            val loadedChannels = mutableListOf<LiveTvChannel>()
            val failedPlaylistNames = mutableListOf<String>()
            val playlistEpgUrls = mutableListOf<String>()

            val playlistResults = enabledPlaylists.map { playlist ->
                async {
                    runCatching {
                        val payload = when (playlist.type) {
                            LiveTvPlaylistType.Url -> httpGetText(playlist.source)
                            LiveTvPlaylistType.LocalFile -> playlist.source
                        }
                        withContext(Dispatchers.Default) {
                            parseM3uEpgUrls(payload) to parseM3uPlaylist(payload, playlist)
                        }
                    }
                }
            }
            val xtreamResult = if (currentState.xtreamSettings.isConfigured && currentState.xtreamSettings.isEnabled) {
                async { runCatching { withContext(Dispatchers.Default) { fetchXtreamChannels(currentState.xtreamSettings) } } }
            } else {
                null
            }
            val stalkerResult = if (currentState.stalkerSettings.isConfigured && currentState.stalkerSettings.isEnabled) {
                async { runCatching { withContext(Dispatchers.Default) { fetchStalkerChannels(currentState.stalkerSettings) } } }
            } else {
                null
            }

            enabledPlaylists.zip(playlistResults.awaitAll()).forEach { (playlist, result) ->
                result.fold(
                    onSuccess = { (epgUrls, channels) ->
                        playlistEpgUrls += epgUrls
                        loadedChannels += channels
                    },
                    onFailure = { error ->
                        if (error is CancellationException) throw error
                        failedPlaylistNames += playlist.name
                        log.w(error) { "Failed to load live TV playlist ${playlist.name}" }
                    },
                )
            }

            xtreamResult?.await()?.fold(
                onSuccess = { loadedChannels += it },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    failedPlaylistNames += "Xtream"
                    log.w(error) { "Failed to load Xtream provider" }
                },
            )
            stalkerResult?.await()?.fold(
                onSuccess = { loadedChannels += it },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    failedPlaylistNames += "Stalker Portal"
                    log.w(error) { "Failed to load Stalker provider" }
                },
            )

            val fetchedChannels = withContext(Dispatchers.Default) { distinctLiveTvChannels(loadedChannels) }
            if (!channelRefreshGeneration.isCurrent(generation)) return@launch
            val previousChannels = _uiState.value.channels
            val keepPrevious = fetchedChannels.isEmpty() &&
                failedPlaylistNames.isNotEmpty() &&
                previousChannels.isNotEmpty() &&
                channelsSignature == signature
            val channels = if (keepPrevious) previousChannels else fetchedChannels
            _uiState.value = _uiState.value.copy(
                playlistUrl = playlists.firstEnabledUrlSource(),
                playlists = playlists,
                channels = channels,
                isLoading = false,
                errorMessage = when {
                    channels.isEmpty() && failedPlaylistNames.isNotEmpty() -> "Playlist could not be loaded."
                    channels.isEmpty() -> "No channels found in these playlists."
                    failedPlaylistNames.isNotEmpty() -> "Some playlists could not be loaded: ${failedPlaylistNames.joinToString()}"
                    else -> null
                },
            )
            if (!keepPrevious) {
                val channelsChanged = previousChannels.isNotEmpty() &&
                    withContext(Dispatchers.Default) { previousChannels != fetchedChannels }
                if (channelsChanged) restoredEpg = null
                detectedEpgUrls = playlistEpgUrls.distinct()
                channelsSignature = signature
                if (fetchedChannels.isNotEmpty()) {
                    val epgUrls = detectedEpgUrls
                    val savedAt = Clock.System.now().toEpochMilliseconds()
                    withContext(Dispatchers.Default) {
                        LiveTvCacheStore.saveChannels(signature, savedAt, epgUrls, fetchedChannels)
                    }
                }
            }
            if (channelRefreshGeneration.isCurrent(generation)) {
                refreshEpg(force = false)
            }
        }
    }

    fun addEpgSource(name: String?, url: String) {
        ensureLoaded()
        val normalized = url.trim()
        if (normalized.isBlank()) return
        val current = _uiState.value.epgSources
        if (current.any { it.url.equals(normalized, ignoreCase = true) }) return
        val source = LiveTvEpgSource(
            id = stableEpgSourceId(normalized, current.size),
            name = name?.trim()?.takeIf(String::isNotBlank) ?: epgSourceNameFromUrl(normalized),
            url = normalized,
        )
        updateEpgSources(current + source)
    }

    fun removeEpgSource(sourceId: String) {
        ensureLoaded()
        updateEpgSources(_uiState.value.epgSources.filterNot { it.id == sourceId })
    }

    fun setEpgSourceEnabled(sourceId: String, isEnabled: Boolean) {
        ensureLoaded()
        val current = _uiState.value.epgSources
        if (current.none { it.id == sourceId }) return
        updateEpgSources(current.map { source -> if (source.id == sourceId) source.copy(isEnabled = isEnabled) else source })
    }

    fun setEpgAutoDetectEnabled(enabled: Boolean) {
        ensureLoaded()
        if (_uiState.value.isEpgAutoDetectEnabled == enabled) return
        LiveTvStorage.saveEpgAutoDetectEnabled(enabled)
        _uiState.value = _uiState.value.copy(isEpgAutoDetectEnabled = enabled)
        refreshEpg(force = false)
    }

    fun refreshEpg(force: Boolean = true) {
        ensureLoaded()
        val generation = epgRefreshGeneration.begin()
        val state = _uiState.value
        val requests = buildEpgRequests(state)
        epgJob?.cancel()
        epgGuideCache.keys.retainAll(requests.map { it.cacheKey }.toSet())
        if (state.channels.isEmpty() || requests.isEmpty()) {
            epgJob = null
            _uiState.value = state.copy(
                epgPrograms = emptyMap(),
                isEpgLoading = false,
                epgErrorMessage = null,
            )
            return
        }

        if (!force && applyRestoredEpg()) return
        val epgSignature = liveTvEpgSignature(state, requests)

        _uiState.value = state.copy(isEpgLoading = true, epgErrorMessage = null)
        epgJob = scope.launch {
            val nowMillis = Clock.System.now().toEpochMilliseconds()
            val guides = mutableListOf<LiveTvEpgGuide>()
            val failedGuideNames = mutableListOf<String>()
            val results = requests.map { request ->
                val cached = epgGuideCache[request.cacheKey]
                    ?.takeIf { !force && nowMillis - it.loadedAtMillis < LIVE_TV_EPG_CACHE_TTL_MILLIS }
                if (cached != null) {
                    async { Result.success(cached.guide) }
                } else {
                    async { runCatching { withContext(Dispatchers.Default) { request.load(nowMillis) } } }
                }
            }.awaitAll()
            if (!epgRefreshGeneration.isCurrent(generation)) return@launch
            requests.zip(results).forEach { (request, result) ->
                result.fold(
                    onSuccess = { guide ->
                        if (epgGuideCache[request.cacheKey]?.guide !== guide) {
                            epgGuideCache[request.cacheKey] = LiveTvCachedEpgGuide(guide, nowMillis)
                        }
                        guides += guide
                    },
                    onFailure = { error ->
                        if (error is CancellationException) throw error
                        failedGuideNames += request.label
                        log.w(error) { "Failed to load live TV guide ${request.label}" }
                    },
                )
            }
            val latestState = _uiState.value
            val latestRequests = buildEpgRequests(latestState)
            if (
                !epgRefreshGeneration.isCurrent(generation) ||
                liveTvEpgSignature(latestState, latestRequests) != epgSignature
            ) return@launch
            val programs = withContext(Dispatchers.Default) {
                matchEpgToChannels(latestState.channels, guides)
            }
            if (!epgRefreshGeneration.isCurrent(generation)) return@launch
            _uiState.value = latestState.copy(
                epgPrograms = programs,
                isEpgLoading = false,
                epgErrorMessage = if (failedGuideNames.isNotEmpty()) {
                    "Some guides could not be loaded: ${failedGuideNames.joinToString()}"
                } else {
                    null
                },
            )
            if (programs.isNotEmpty()) {
                restoredEpg = LiveTvCachedEpg(epgSignature, nowMillis, programs)
                withContext(Dispatchers.Default) {
                    LiveTvCacheStore.saveEpg(epgSignature, nowMillis, programs)
                }
            }
        }
    }

    private fun applyRestoredEpg(): Boolean {
        val state = _uiState.value
        val restored = restoredEpg ?: return false
        if (state.channels.isEmpty()) return false
        val requests = buildEpgRequests(state)
        if (requests.isEmpty()) return false
        if (restored.signature != liveTvEpgSignature(state, requests)) return false
        if (Clock.System.now().toEpochMilliseconds() - restored.savedAtMillis >= LIVE_TV_EPG_CACHE_TTL_MILLIS) return false
        _uiState.value = state.copy(
            epgPrograms = restored.programs,
            isEpgLoading = false,
            epgErrorMessage = null,
        )
        return true
    }

    private fun buildEpgRequests(state: LiveTvUiState): List<LiveTvEpgRequest> {
        val urls = linkedMapOf<String, String>()
        state.epgSources.filter { it.isEnabled }.forEach { source -> urls.getOrPut(source.url) { source.name } }
        if (state.isEpgAutoDetectEnabled) {
            detectedEpgUrls.forEach { url -> urls.getOrPut(url) { epgSourceNameFromUrl(url) } }
            if (state.xtreamSettings.isConfigured && state.xtreamSettings.isEnabled) {
                urls.getOrPut(xtreamEpgUrl(state.xtreamSettings)) { "Xtream" }
            }
        }
        return buildList {
            urls.forEach { (url, label) ->
                add(LiveTvEpgRequest(cacheKey = "xmltv:$url", label = label) { nowMillis -> fetchXmltvGuide(url, nowMillis) })
            }
            val stalkerSettings = state.stalkerSettings
            if (state.isEpgAutoDetectEnabled && stalkerSettings.isConfigured && stalkerSettings.isEnabled) {
                add(
                    LiveTvEpgRequest(
                        cacheKey = "stalker:${stalkerSettings.portalUrl}:${stalkerSettings.macAddress}",
                        label = "Stalker Portal",
                    ) { nowMillis ->
                        fetchStalkerEpgGuide(
                            settings = stalkerSettings,
                            windowStartMillis = nowMillis - LIVE_TV_EPG_PAST_WINDOW_MILLIS,
                            windowEndMillis = nowMillis + LIVE_TV_EPG_FUTURE_WINDOW_MILLIS,
                        )
                    },
                )
            }
        }
    }

    private fun updateEpgSources(sources: List<LiveTvEpgSource>) {
        LiveTvStorage.saveEpgSourcesBlob(encodeEpgSources(sources))
        _uiState.value = _uiState.value.copy(epgSources = sources)
        refreshEpg(force = false)
    }

    fun toggleFavoriteChannel(channelId: String) {
        ensureLoaded()
        val favorites = _uiState.value.favoriteChannelIds
            .let { current ->
                if (channelId in current) {
                    current - channelId
                } else {
                    current + channelId
                }
            }
        persistFavoriteChannelIds(favorites)
        _uiState.value = _uiState.value.copy(favoriteChannelIds = favorites)
    }

    fun markChannelWatched(channel: LiveTvChannel) {
        ensureLoaded()
        LiveTvStorage.saveLastWatchedChannelId(channel.id)
        val recents = (listOf(channel.id) + _uiState.value.recentChannelIds.filterNot { it == channel.id })
            .take(LIVE_TV_MAX_RECENT_CHANNELS)
        LiveTvStorage.saveRecentChannelIdsBlob(recents.joinToString("\n"))
        _uiState.value = _uiState.value.copy(
            lastWatchedChannelId = channel.id,
            recentChannelIds = recents,
        )
    }

    fun setChannelGridEnabled(enabled: Boolean) {
        ensureLoaded()
        LiveTvStorage.saveChannelViewMode(if (enabled) "grid" else "list")
        _uiState.value = _uiState.value.copy(isChannelGridEnabled = enabled)
    }

    fun clearRecentChannels() {
        ensureLoaded()
        LiveTvStorage.saveRecentChannelIdsBlob("")
        _uiState.value = _uiState.value.copy(recentChannelIds = emptyList())
    }

    private fun loadRecentChannelIds(): List<String> =
        LiveTvStorage.loadRecentChannelIdsBlob()
            .orEmpty()
            .lineSequence()
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
            .take(LIVE_TV_MAX_RECENT_CHANNELS)
            .toList()

    private fun publishNavigationVisibility() {
        LiveTvStorage.publishNavigationVisibility(_uiState.value.showInNavigation)
    }

    private fun loadSavedPlaylists(): List<LiveTvPlaylist> {
        val saved = decodePlaylists(LiveTvStorage.loadPlaylistsBlob().orEmpty())
        if (saved.isNotEmpty()) return saved

        val legacyUrl = LiveTvStorage.loadPlaylistUrl()?.trim().orEmpty()
        return if (legacyUrl.isBlank()) emptyList() else listOf(createUrlPlaylist(legacyUrl))
    }

    private fun persistPlaylists(playlists: List<LiveTvPlaylist>) {
        LiveTvStorage.savePlaylistsBlob(encodePlaylists(playlists))
        LiveTvStorage.savePlaylistUrl(playlists.firstUrlSource())
    }

    private fun loadFavoriteChannelIds(): Set<String> =
        LiveTvStorage.loadFavoriteChannelIdsBlob()
            .orEmpty()
            .lineSequence()
            .map(String::trim)
            .filter(String::isNotBlank)
            .toSet()

    private fun persistFavoriteChannelIds(channelIds: Set<String>) {
        LiveTvStorage.saveFavoriteChannelIdsBlob(channelIds.sorted().joinToString("\n"))
    }
}

internal class LiveTvRequestGeneration {
    private var value: Long = 0L

    fun begin(): Long {
        value += 1L
        return value
    }

    fun invalidate() {
        value += 1L
    }

    fun isCurrent(expected: Long): Boolean = value == expected
}

private const val LIVE_TV_MAX_RECENT_CHANNELS = 30

private const val LIVE_TV_EPG_CACHE_TTL_MILLIS = 24L * 60L * 60L * 1000L

private fun currentLiveTvChannelSourceSignature(state: LiveTvUiState): String =
    liveTvChannelSourceSignature(
        state = state,
        accountUserId = (AuthRepository.state.value as? AuthState.Authenticated)?.userId.orEmpty(),
        profileIndex = ProfileRepository.activeProfileId,
    )

private fun liveTvEpgSignature(state: LiveTvUiState, requests: List<LiveTvEpgRequest>): String =
    liveTvEpgSourceSignature(
        channelSourceSignature = currentLiveTvChannelSourceSignature(state),
        requestCacheKeys = requests.map { it.cacheKey },
    )

internal data class LiveTvCachedEpgGuide(
    val guide: LiveTvEpgGuide,
    val loadedAtMillis: Long,
)

internal class LiveTvEpgRequest(
    val cacheKey: String,
    val label: String,
    val load: suspend (Long) -> LiveTvEpgGuide,
)

internal fun parseM3uEpgUrls(payload: String): List<String> {
    val header = payload.lineSequence()
        .map(String::trim)
        .firstOrNull(String::isNotBlank)
        ?: return emptyList()
    if (!header.startsWith("#EXTM3U", ignoreCase = true)) return emptyList()
    return listOf("url-tvg", "x-tvg-url", "tvg-url")
        .mapNotNull { key -> readM3uAttribute(header, key) }
        .flatMap { value -> value.split(',') }
        .map(String::trim)
        .filter { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
        .distinct()
}

internal fun parseM3uPlaylist(
    payload: String,
    playlist: LiveTvPlaylist? = null,
): List<LiveTvChannel> {
    val channels = mutableListOf<LiveTvChannel>()
    var pendingInfo: M3uInfo? = null
    val pendingHeaders = linkedMapOf<String, String>()
    val pendingDrm = PendingKodiDrm()
    var pendingStreamType: String? = null

    payload.lineSequence()
        .map(String::trim)
        .filter(String::isNotBlank)
        .forEach { line ->
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    pendingInfo = parseExtInf(line)
                    pendingHeaders.clear()
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    parseVlcHeaderOption(line)?.let { (name, value) -> pendingHeaders[name] = value }
                }
                line.startsWith("#EXTHTTP:", ignoreCase = true) -> {
                    pendingHeaders.putAll(parseExtHttpHeaders(line))
                }
                line.startsWith("#KODIPROP:", ignoreCase = true) -> {
                    parseKodiProp(line.substringAfter(':', missingDelimiterValue = ""), pendingHeaders, pendingDrm)
                        ?.let { pendingStreamType = it }
                }
                line.startsWith("#") -> Unit
                else -> {
                    val (streamUrl, urlHeaders) = parseM3uUrl(line)
                    if (streamUrl.isNotBlank()) {
                        val info = pendingInfo
                        val name = info?.name?.takeIf(String::isNotBlank)
                            ?: streamUrl.substringAfterLast('/').substringBefore('?').ifBlank { "Channel" }
                        val headers = buildMap {
                            putAll(defaultLiveTvStreamHeaders(streamUrl))
                            putAll(pendingHeaders)
                            putAll(urlHeaders)
                        }
                        val drm = pendingDrm.build()
                        channels += LiveTvChannel(
                            id = stableChannelId(streamUrl, channels.size, headers, pendingStreamType, drm),
                            name = name,
                            streamUrl = streamUrl,
                            logoUrl = info?.logoUrl?.takeIf(String::isNotBlank),
                            group = info?.group?.takeIf(String::isNotBlank),
                            playlistId = playlist?.id,
                            playlistName = playlist?.name,
                            headers = headers,
                            streamType = pendingStreamType,
                            epgId = info?.epgId?.takeIf(String::isNotBlank),
                            drm = drm,
                        )
                    }
                    pendingInfo = null
                    pendingHeaders.clear()
                    pendingStreamType = null
                    pendingDrm.clear()
                }
            }
        }

    return distinctLiveTvChannels(channels)
}

private class PendingKodiDrm {
    var licenseType: String? = null
    var licenseKey: String? = null

    fun build(): PlaybackDrm? = parseKodiDrm(licenseType, licenseKey, ::parseM3uHeaderQuery)

    fun clear() {
        licenseType = null
        licenseKey = null
    }
}

private fun parseKodiProp(
    property: String,
    headers: MutableMap<String, String>,
    drm: PendingKodiDrm,
): String? {
    val key = property.substringBefore('=', missingDelimiterValue = "").trim().lowercase()
    val value = property.substringAfter('=', missingDelimiterValue = "").trim()
    if (value.isBlank()) return null

    return when (key) {
        "inputstream.adaptive.manifest_type" -> when (value.lowercase()) {
            "mpd", "dash" -> "dash"
            "hls", "m3u8" -> "hls"
            "ism", "isml", "smoothstreaming" -> "ss"
            else -> null
        }
        "mimetype" -> when {
            value.contains("mpegurl", ignoreCase = true) -> "hls"
            value.contains("dash", ignoreCase = true) -> "dash"
            else -> null
        }
        "inputstream.adaptive.stream_headers",
        "inputstream.adaptive.common_headers",
        "inputstream.adaptive.manifest_headers" -> {
            parseM3uHeaderQuery(value).forEach { (name, headerValue) ->
                headers.putCanonicalM3uHeader(name, headerValue)
            }
            null
        }
        "inputstream.adaptive.license_type" -> {
            drm.licenseType = value
            null
        }
        "inputstream.adaptive.license_key" -> {
            drm.licenseKey = value
            null
        }
        "inputstream.adaptive.drm_legacy" -> {
            val parts = value.split('|', limit = 2)
            drm.licenseType = parts.first()
            drm.licenseKey = parts.getOrNull(1)
            null
        }
        else -> null
    }
}

private fun parseM3uHeaderQuery(query: String): Map<String, String> =
    query.split('&')
        .mapNotNull { parameter ->
            val separator = parameter.indexOf('=')
            if (separator <= 0) return@mapNotNull null
            val rawName = parameter.substring(0, separator)
            val rawValue = parameter.substring(separator + 1)
            val name = runCatching { rawName.decodeURLQueryComponent(plusIsSpace = true) }
                .getOrNull()
                ?.let(::canonicalM3uHeaderName)
                ?.takeIf(String::isNotBlank)
                ?: return@mapNotNull null
            val value = runCatching { rawValue.decodeURLQueryComponent(plusIsSpace = true) }
                .getOrNull()
                ?.trim()
                ?.trim('"')
                ?.takeIf(String::isNotBlank)
                ?: return@mapNotNull null
            name to value
        }
        .toMap()

private fun MutableMap<String, String>.putCanonicalM3uHeader(rawName: String, rawValue: String) {
    val name = canonicalM3uHeaderName(rawName)
    val value = rawValue.trim()
    if (name.isBlank() || name.any { it.isWhitespace() || it == ':' } || value.isBlank()) return
    keys.firstOrNull { it.equals(name, ignoreCase = true) }?.let(::remove)
    put(name, value)
}

private fun parseVlcHeaderOption(line: String): Pair<String, String>? {
    val option = line.substringAfter(':', missingDelimiterValue = "").trim()
    val separator = option.indexOf('=')
    if (separator <= 0) return null

    val optionName = option.substring(0, separator).trim().lowercase()
    val optionValue = option.substring(separator + 1).trim()
    if (optionValue.isEmpty()) return null

    val headerName = when (optionName) {
        "http-user-agent" -> "User-Agent"
        "http-referrer", "http-referer" -> "Referer"
        "http-cookie" -> "Cookie"
        "http-header" -> {
            val headerSeparator = optionValue.indexOf(':')
            if (headerSeparator <= 0) return null
            return optionValue.substring(0, headerSeparator).trim()
                .takeIf(String::isNotBlank)
                ?.let { it to optionValue.substring(headerSeparator + 1).trim() }
        }
        else -> return null
    }
    return headerName to optionValue
}

private fun parseExtHttpHeaders(line: String): Map<String, String> {
    val rawJson = line.substringAfter(':', missingDelimiterValue = "").trim()
    val headers = runCatching { Json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull()
        ?: return emptyMap()
    return buildMap {
        for ((name, element) in headers) {
            val value = (element as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?.takeIf(String::isNotBlank)
                ?: continue
            val headerName = canonicalM3uHeaderName(name)
            if (headerName.isNotBlank()) put(headerName, value)
        }
    }
}

private fun parseM3uUrl(line: String): Pair<String, Map<String, String>> {
    val separator = line.indexOf('|')
    if (separator < 0) return line.trim() to emptyMap()

    val streamUrl = line.substring(0, separator).trim()
    val options = line.substring(separator + 1)
    val headers = linkedMapOf<String, String>()
    for (option in options.split('&')) {
        val equals = option.indexOf('=')
        if (equals <= 0) continue
        val rawName = option.substring(0, equals)
        val rawValue = option.substring(equals + 1)
        val name = runCatching { rawName.decodeURLQueryComponent(plusIsSpace = true) }.getOrNull()
            ?.let(::canonicalM3uHeaderName)
            ?.takeIf(String::isNotBlank)
            ?: continue
        val value = runCatching { rawValue.decodeURLQueryComponent(plusIsSpace = true) }.getOrNull()
            ?.takeIf(String::isNotBlank)
            ?: continue
        headers[name] = value
    }
    return streamUrl to headers
}

private fun canonicalM3uHeaderName(name: String): String = when (name.trim().lowercase()) {
    "user-agent" -> "User-Agent"
    "referer", "referrer" -> "Referer"
    "origin" -> "Origin"
    "cookie" -> "Cookie"
    else -> name.trim()
}

private data class M3uInfo(
    val name: String,
    val logoUrl: String?,
    val group: String?,
    val epgId: String? = null,
)

private fun parseExtInf(line: String): M3uInfo {
    val name = line.substringAfter(',', missingDelimiterValue = "")
        .trim()
        .ifBlank {
            readM3uAttribute(line, "tvg-name").orEmpty()
        }
    return M3uInfo(
        name = name,
        logoUrl = readM3uAttribute(line, "tvg-logo"),
        group = readM3uAttribute(line, "group-title"),
        epgId = readM3uAttribute(line, "tvg-id"),
    )
}

private fun readM3uAttribute(line: String, key: String): String? {
    val marker = "$key=\""
    val start = line.indexOf(marker, ignoreCase = true)
    if (start < 0) return null
    val valueStart = start + marker.length
    val valueEnd = line.indexOf('"', startIndex = valueStart).takeIf { it >= 0 } ?: return null
    return line.substring(valueStart, valueEnd).trim()
}

private fun createUrlPlaylist(url: String, customName: String? = null): LiveTvPlaylist =
    LiveTvPlaylist(
        id = stablePlaylistId(url, 0),
        name = customName?.trim()?.takeIf(String::isNotBlank) ?: playlistNameFromUrl(url),
        type = LiveTvPlaylistType.Url,
        source = url,
    )

private fun playlistNameFromUrl(url: String): String {
    val trimmed = url.trim()
    val fileName = trimmed
        .substringBefore('?')
        .substringAfterLast('/')
        .substringBeforeLast('.', missingDelimiterValue = "")
        .trim()
    if (fileName.isNotBlank()) return fileName

    return trimmed
        .substringAfter("://", missingDelimiterValue = trimmed)
        .substringBefore('/')
        .trim()
        .ifBlank { "M3U playlist" }
}

private fun List<LiveTvPlaylist>.firstUrlSource(): String =
    firstOrNull { it.type == LiveTvPlaylistType.Url }?.source.orEmpty()

private fun List<LiveTvPlaylist>.firstEnabledUrlSource(): String =
    firstOrNull { it.isEnabled && it.type == LiveTvPlaylistType.Url }?.source.orEmpty()

private fun decodePlaylistEnabled(value: String?): Boolean =
    value?.equals("false", ignoreCase = true) != true

private const val playlistRecordSeparator = "\u001E"
private const val playlistFieldSeparator = "\u001F"

private fun encodePlaylists(playlists: List<LiveTvPlaylist>): String =
    playlists.joinToString(playlistRecordSeparator) { playlist ->
        listOf(
            playlist.id,
            playlist.name,
            playlist.type.name,
            playlist.source,
            playlist.isEnabled.toString(),
        ).joinToString(playlistFieldSeparator) { escapePlaylistField(it) }
    }

private fun decodePlaylists(blob: String): List<LiveTvPlaylist> =
    blob
        .split(playlistRecordSeparator)
        .mapNotNull { record ->
            if (record.isBlank()) return@mapNotNull null
            val fields = record.split(playlistFieldSeparator).map(::unescapePlaylistField)
            val type = fields.getOrNull(2)?.let { raw ->
                runCatching { LiveTvPlaylistType.valueOf(raw) }.getOrNull()
            } ?: return@mapNotNull null
            LiveTvPlaylist(
                id = fields.getOrNull(0)?.takeIf(String::isNotBlank) ?: return@mapNotNull null,
                name = fields.getOrNull(1)?.takeIf(String::isNotBlank) ?: "M3U playlist",
                type = type,
                source = fields.getOrNull(3)?.takeIf(String::isNotBlank) ?: return@mapNotNull null,
                isEnabled = decodePlaylistEnabled(fields.getOrNull(4)),
            )
        }

private fun escapePlaylistField(value: String): String =
    value
        .replace("%", "%25")
        .replace(playlistRecordSeparator, "%1E")
        .replace(playlistFieldSeparator, "%1F")

private fun unescapePlaylistField(value: String): String =
    value
        .replace("%1F", playlistFieldSeparator)
        .replace("%1E", playlistRecordSeparator)
        .replace("%25", "%")

private fun encodeEpgSources(sources: List<LiveTvEpgSource>): String =
    sources.joinToString(playlistRecordSeparator) { source ->
        listOf(
            source.id,
            source.name,
            source.url,
            source.isEnabled.toString(),
        ).joinToString(playlistFieldSeparator) { escapePlaylistField(it) }
    }

private fun decodeEpgSources(blob: String): List<LiveTvEpgSource> =
    blob
        .split(playlistRecordSeparator)
        .mapNotNull { record ->
            if (record.isBlank()) return@mapNotNull null
            val fields = record.split(playlistFieldSeparator).map(::unescapePlaylistField)
            val url = fields.getOrNull(2)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            LiveTvEpgSource(
                id = fields.getOrNull(0)?.takeIf(String::isNotBlank) ?: return@mapNotNull null,
                name = fields.getOrNull(1)?.takeIf(String::isNotBlank) ?: epgSourceNameFromUrl(url),
                url = url,
                isEnabled = decodePlaylistEnabled(fields.getOrNull(3)),
            )
        }

private fun epgSourceNameFromUrl(url: String): String {
    val trimmed = url.trim()
    val fileName = trimmed
        .substringBefore('?')
        .substringAfterLast('/')
        .removeSuffix(".gz")
        .removeSuffix(".GZ")
        .substringBeforeLast('.', missingDelimiterValue = "")
        .trim()
    if (fileName.isNotBlank() && !fileName.equals("xmltv", ignoreCase = true)) return fileName

    return trimmed
        .substringAfter("://", missingDelimiterValue = trimmed)
        .substringBefore('/')
        .trim()
        .ifBlank { "EPG" }
}

private fun stableEpgSourceId(source: String, index: Int): String =
    "epg:${source.hashCode().toUInt().toString(16)}:$index"

private fun stableChannelId(
    streamUrl: String,
    index: Int,
    headers: Map<String, String>,
    streamType: String?,
    drm: PlaybackDrm?,
): String {
    val base = "live:${streamUrl.hashCode().toUInt().toString(16)}:$index"
    // Preserve legacy IDs for ordinary unprotected channels. Add an opaque variant fingerprint
    // when the same URL is configured with different headers, packaging or DRM credentials.
    if (drm == null && streamType.isNullOrBlank() && headers == defaultLiveTvStreamHeaders(streamUrl)) {
        return base
    }
    val variantIdentity = buildString {
        fun appendField(value: String) {
            append(value.length).append(':').append(value).append(';')
        }
        appendField(streamType.orEmpty())
        headers.entries.sortedBy { it.key }.forEach { (name, value) ->
            appendField(name)
            appendField(value)
        }
        drm?.let { configuration ->
            appendField(configuration.scheme.name)
            appendField(configuration.licenseUrl.orEmpty())
            configuration.clearKeys.entries.sortedBy { it.key }.forEach { (kid, key) ->
                appendField(kid)
                appendField(key)
            }
            configuration.licenseHeaders.entries.sortedBy { it.key }.forEach { (name, value) ->
                appendField(name)
                appendField(value)
            }
        }
    }
    // Hash the canonical identity so channel IDs never expose tokens, keys or raw headers.
    return "$base:${ProfilePinCrypto.sha256Hex(variantIdentity)}"
}

private fun stablePlaylistId(source: String, index: Int): String =
    "playlist:${source.hashCode().toUInt().toString(16)}:$index"
