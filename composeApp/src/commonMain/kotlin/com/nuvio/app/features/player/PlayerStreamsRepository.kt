package com.nuvio.app.features.player

import co.touchlab.kermit.Logger
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DebridStreamPresentation
import com.nuvio.app.features.debrid.DirectDebridStreamPreparer
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.plugins.PluginsUiState
import com.nuvio.app.features.servers.ServerStreams
import com.nuvio.app.features.servers.ServerRepository
import com.nuvio.app.features.usenet.BuiltInUsenetOrder
import com.nuvio.app.features.usenet.UsenetPlayback
import com.nuvio.app.features.usenet.UsenetRepository
import com.nuvio.app.features.usenet.UsenetStreamSource
import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.InstalledStreamAddonTarget
import com.nuvio.app.features.streams.LocalStreamRequestKey
import com.nuvio.app.features.streams.OwnedStreamSearch
import com.nuvio.app.features.streams.captureOwnedStreamSearch
import com.nuvio.app.features.streams.currentLocalStreamConfiguration
import com.nuvio.app.features.streams.isCurrentLocalStreamConfiguration
import com.nuvio.app.features.streams.streamSourceConfigurationChanges
import com.nuvio.app.features.streams.streamSearchMediaKey
import com.nuvio.app.features.streams.StreamAutoPlaySelector
import com.nuvio.app.features.streams.StreamBadgePresentation
import com.nuvio.app.features.streams.StreamBadgeSettingsRepository
import com.nuvio.app.features.streams.StreamLoadCompletion
import com.nuvio.app.features.streams.StreamSearchSessions
import com.nuvio.app.features.streams.StreamSearchTargets
import com.nuvio.app.features.streams.withoutPendingGroups
import com.nuvio.app.features.streams.StreamsUiState
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.mergeScraperStreams
import com.nuvio.app.features.streams.streamAddonInstanceId
import com.nuvio.app.features.streams.supportsStream
import com.nuvio.app.features.streams.toEmptyStateReason
import com.nuvio.app.features.streams.toPluginProviderGroups
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import com.nuvio.app.features.streams.StreamSearchAuthority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock

internal class SourceSearchOwnership {
    private val lock = reentrantLock()
    private var generation = 0L

    fun <T> withLock(action: () -> T): T = lock.withLock(action)

    /**
     * The owner fence always precedes the request lock. This is the one mutable
     * request admission used by initial/panel/independent search consumers.
     */
    fun <T> runIfCurrent(
        owner: StreamSearchAuthority,
        configurationCurrent: () -> Boolean,
        action: () -> T,
    ): T? = owner.readIfCurrent {
        lock.withLock { if (configurationCurrent()) action() else null }
    }

    fun begin(): Long = lock.withLock { ++generation }

    fun invalidate() {
        lock.withLock { generation++ }
    }

    fun invalidateAndRun(action: () -> Unit) {
        lock.withLock {
            generation++
            action()
        }
    }

    fun stopIfOwned(expectedGeneration: Long, stop: () -> Unit): Boolean =
        lock.withLock {
            if (generation != expectedGeneration) {
                false
            } else {
                generation++
                stop()
                true
            }
        }

    fun owns(expectedGeneration: Long): Boolean =
        lock.withLock { generation == expectedGeneration }
}

/** Apply a completion only while its particular attempt owns the state, including same-title refreshes. */
internal fun MutableStateFlow<StreamsUiState>.updateForPlayerStreamRequest(
    requestToken: String,
    ownerCurrent: () -> Boolean = { true },
    transform: (StreamsUiState) -> StreamsUiState,
) {
    update { current ->
        if (current.requestToken != requestToken || !ownerCurrent()) current
        else {
            val replacement = transform(current)
            if (ownerCurrent()) replacement else current
        }
    }
}

/**
 * Dedicated stream fetcher for use inside the player (sources & episodes panels).
 * Uses its own state so it doesn't interfere with the main [StreamsRepository].
 */
object PlayerStreamsRepository {
    private val log = Logger.withTag("PlayerStreamsRepo")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val requestSequence = atomic(0L)

    // source panel
    private val _sourceState = MutableStateFlow(StreamsUiState())
    val sourceState: StateFlow<StreamsUiState> = _sourceState.asStateFlow()
    private var sourceJob: Job? = null
    private var sourceRequestKey: LocalStreamRequestKey? = null
    private val sourceSearchOwnership = SourceSearchOwnership()

    // episode streams panel
    private val _episodeStreamsState = MutableStateFlow(StreamsUiState())
    val episodeStreamsState: StateFlow<StreamsUiState> = _episodeStreamsState.asStateFlow()
    private var episodeStreamsJob: Job? = null
    private var episodeStreamsRequestKey: LocalStreamRequestKey? = null
    private val episodeSearchOwnership = SourceSearchOwnership()

    init {
        scope.launch {
            UsenetPlayback.outcomeChanges.drop(1).collect {
                _sourceState.update { current ->
                    current.copy(groups = current.groups.map(UsenetPlayback::arrangeOutcomes))
                }
                _episodeStreamsState.update { current ->
                    current.copy(groups = current.groups.map(UsenetPlayback::arrangeOutcomes))
                }
            }
        }
    }

    fun loadSources(
        type: String,
        videoId: String,
        season: Int? = null,
        episode: Int? = null,
        forceRefresh: Boolean = false,
        parentMetaId: String? = null,
        parentMetaType: String? = type,
    ): Long? {
        val ownedSearch = captureOwnedStreamSearch()
        return fetchStreams(
                type = type,
                videoId = videoId,
                season = season,
                episode = episode,
                forceRefresh = forceRefresh,
                parentMetaId = parentMetaId,
                parentMetaType = parentMetaType,
                ownedSearch = ownedSearch,
                stateFlow = _sourceState,
                requestKeyHolder = { sourceRequestKey },
                setRequestKey = { sourceRequestKey = it },
                jobHolder = { sourceJob },
                setJob = { sourceJob = it },
                ownership = sourceSearchOwnership,
            )
    }

    fun loadEpisodeStreams(
        type: String,
        videoId: String,
        season: Int? = null,
        episode: Int? = null,
        forceRefresh: Boolean = false,
        parentMetaId: String? = null,
        parentMetaType: String? = type,
    ) {
        fetchStreams(
            type = type,
            videoId = videoId,
            season = season,
            episode = episode,
            forceRefresh = forceRefresh,
            parentMetaId = parentMetaId,
            parentMetaType = parentMetaType,
            ownedSearch = captureOwnedStreamSearch(),
            stateFlow = _episodeStreamsState,
            requestKeyHolder = { episodeStreamsRequestKey },
            setRequestKey = { episodeStreamsRequestKey = it },
            jobHolder = { episodeStreamsJob },
            setJob = { episodeStreamsJob = it },
            ownership = episodeSearchOwnership,
        )
    }

    suspend fun awaitEpisodeStreams(
        type: String,
        videoId: String,
        season: Int?,
        episode: Int?,
        parentMetaId: String? = null,
        timeoutMs: Long,
        parentMetaType: String? = type,
    ): List<StreamItem> {
        val ownedSearch = captureOwnedStreamSearch() ?: return emptyList()
        val independentOwnership = SourceSearchOwnership()
        return awaitIndependentEpisodeStreams(timeoutMs) { owner, state ->
            withContext(Dispatchers.Main.immediate) {
                val started = fetchStreams(
                    type = type,
                    videoId = videoId,
                    season = season,
                    episode = episode,
                    forceRefresh = false,
                    parentMetaId = parentMetaId,
                    parentMetaType = parentMetaType,
                    ownedSearch = ownedSearch,
                    stateFlow = state,
                    requestKeyHolder = { null },
                    setRequestKey = {},
                    jobHolder = { null },
                    setJob = {},
                    ownership = independentOwnership,
                    searchScope = CoroutineScope(owner.coroutineContext + Dispatchers.Default),
                )
                if (started == null) state.value = StreamsUiState(
                    emptyStateReason = com.nuvio.app.features.streams.StreamsEmptyStateReason.StreamFetchFailed,
                )
            }
        }
    }

    fun stopSourcesLoading() {
        var retired: Job? = null
        sourceSearchOwnership.invalidateAndRun {
            PluginRepository.setLocalPluginSearchPaused(true)
            retired = detachSourceJob()
        }
        retired?.cancel()
    }

    /**
     * Stops source loading only while [expectedGeneration] still owns the active request.
     * Detach exact job/state under the generation lock, then cancel outside.
     */
    fun stopSourcesLoading(expectedGeneration: Long) {
        var retired: Job? = null
        sourceSearchOwnership.stopIfOwned(expectedGeneration) {
            PluginRepository.setLocalPluginSearchPaused(true)
            retired = detachSourceJob()
        }
        retired?.cancel()
    }

    fun pauseSearchForPlayback() {
        stopSourcesLoading()
        var retired: Job? = null
        episodeSearchOwnership.invalidateAndRun { retired = detachEpisodeStreamsJob() }
        retired?.cancel()
    }

    private fun detachSourceJob(): Job? {
        val job = sourceJob
        sourceJob = null
        sourceRequestKey = null
        _sourceState.update { current ->
            current.copy(
                requestToken = null,
                isAnyLoading = false,
                groups = current.groups.map { group ->
                    if (group.isLoading) group.copy(isLoading = false) else group
                },
            )
        }
        return job
    }

    private fun detachEpisodeStreamsJob(): Job? {
        val job = episodeStreamsJob
        episodeStreamsJob = null
        // Keep completed results keyed to the exact admitted current owner; a pending
        // request no longer owns its generation even before its lazy worker is installed.
        if (_episodeStreamsState.value.isAnyLoading) episodeStreamsRequestKey = null
        _episodeStreamsState.update { current ->
            current.copy(
                requestToken = null,
                isAnyLoading = false,
                groups = if (current.isAnyLoading) current.groups.map { group ->
                    if (group.isLoading) group.copy(isLoading = false) else group
                } else current.groups,
            )
        }
        return job
    }

    fun selectSourceFilter(addonId: String?) {
        _sourceState.update { it.copy(selectedFilter = addonId) }
    }

    fun selectEpisodeStreamsFilter(addonId: String?) {
        _episodeStreamsState.update { it.copy(selectedFilter = addonId) }
    }

    fun clearEpisodeStreams() {
        var retired: Job? = null
        episodeSearchOwnership.invalidateAndRun {
            PluginRepository.setLocalPluginSearchPaused(true)
            retired = episodeStreamsJob
            episodeStreamsJob = null
            episodeStreamsRequestKey = null
            _episodeStreamsState.value = StreamsUiState()
        }
        retired?.cancel()
    }

    fun clearAll() {
        var retired: Job? = null
        sourceSearchOwnership.invalidateAndRun {
            PluginRepository.setLocalPluginSearchPaused(true)
            retired = sourceJob
            sourceJob = null
            sourceRequestKey = null
            _sourceState.value = StreamsUiState()
        }
        retired?.cancel()
        clearEpisodeStreams()
    }

    private fun fetchStreams(
        type: String,
        videoId: String,
        season: Int?,
        episode: Int?,
        forceRefresh: Boolean,
        parentMetaId: String?,
        parentMetaType: String?,
        ownedSearch: OwnedStreamSearch?,
        stateFlow: MutableStateFlow<StreamsUiState>,
        requestKeyHolder: () -> LocalStreamRequestKey?,
        setRequestKey: (LocalStreamRequestKey?) -> Unit,
        jobHolder: () -> Job?,
        setJob: (Job?) -> Unit,
        ownership: SourceSearchOwnership,
        searchScope: CoroutineScope = scope,
    ): Long? {
        // Missing/retired local authority is not permission to read a replacement profile.
        ownedSearch ?: return null
        if (!ownedSearch.authority.isCurrent()) return null
        val pluginUiState = if (AppFeaturePolicy.pluginsEnabled) {
            PluginRepository.initialize()
            PluginRepository.uiState.value
        } else {
            PluginsUiState(pluginsEnabled = false)
        }
        ServerRepository.ensureLoaded()
        if (UsenetRepository.isSupported) UsenetRepository.ensureLoaded()
        if (!ownedSearch.authority.isCurrent()) return null
        val requestKey = LocalStreamRequestKey(
            ownedSearch.authority.key, streamSearchMediaKey(type, videoId, season, episode, parentMetaId, parentMetaType),
            pluginUiState.groupStreamsByRepository,
            configuration = currentLocalStreamConfiguration(type, pluginUiState),
        )
        val expectedSourceVersion = checkNotNull(requestKey.configuration)
        fun configurationCurrent(): Boolean = isCurrentLocalStreamConfiguration(type, expectedSourceVersion)
        if (!configurationCurrent()) return null
        val admission = ownership.runIfCurrent(ownedSearch.authority, ::configurationCurrent) {
                val current = stateFlow.value
                if (!forceRefresh && requestKeyHolder() == requestKey &&
                    (current.groups.isNotEmpty() || current.emptyStateReason != null || current.isAnyLoading)
                ) return@runIfCurrent null
                val generation = ownership.begin()
                val requestToken = "player:${requestSequence.incrementAndGet()}"
                val retiredJob = jobHolder()
                setRequestKey(requestKey)
                setJob(null)
                stateFlow.value = StreamsUiState(requestToken = requestToken)
                // Current implementation is a local pause flag (no provider/native operation).
                PluginRepository.setLocalPluginSearchPaused(false)
                Triple(generation, requestToken, retiredJob)
        } ?: return null
        val (generation, requestToken, retiredJob) = admission
        retiredJob?.cancel()
        fun retireCurrentRequest() {
            val retired = ownership.withLock {
                if (!ownership.owns(generation) || stateFlow.value.requestToken != requestToken) return@withLock null
                ownership.invalidate()
                val job = jobHolder()
                setJob(null)
                setRequestKey(null)
                stateFlow.value = StreamsUiState(requestToken = requestToken,
                    emptyStateReason = com.nuvio.app.features.streams.StreamsEmptyStateReason.StreamFetchFailed)
                job
            }
            retired?.cancel()
        }
        fun publish(next: StreamsUiState): Boolean {
            val published = ownership.runIfCurrent(ownedSearch.authority, ::configurationCurrent) {
                if (!ownership.owns(generation) || stateFlow.value.requestToken != requestToken) false
                else { stateFlow.value = next; true }
            } == true
            if (!published) retireCurrentRequest()
            return published
        }
        if (!ownedSearch.authority.isCurrent() || !configurationCurrent()) {
            retireCurrentRequest()
            return generation
        }

        InAppLogger.info(
            "Streams/PlayerStreamsRepository",
            "Loading player streams type=$type id=$videoId season=${season ?: -1} episode=${episode ?: -1} force=$forceRefresh",
        )

        val streamBadgeRules = StreamBadgeSettingsRepository.snapshot()
        val embeddedStreams = MetaDetailsRepository.findEmbeddedStreams(videoId)
        if (embeddedStreams.isNotEmpty() && ownedSearch.authority.isCurrent()) {
            log.d { "Using ${embeddedStreams.size} embedded streams for type=$type id=$videoId" }
            InAppLogger.info("Streams/PlayerStreamsRepository", "Using embedded streams count=${embeddedStreams.size} type=$type id=$videoId")
            val group = AddonStreamGroup(
                addonName = embeddedStreams.first().addonName,
                addonId = "embedded",
                streams = embeddedStreams,
                isLoading = false,
            )
            val presentedGroup = StreamBadgePresentation.apply(
                groups = listOf(group),
                rules = streamBadgeRules,
            ).firstOrNull() ?: group
            publish(StreamsUiState(
                requestToken = requestToken,
                groups = listOf(presentedGroup),
                activeAddonIds = setOf("embedded"),
                isAnyLoading = false,
            ))
            return generation
        }

        if (!ownedSearch.authority.isCurrent() || !configurationCurrent()) {
            retireCurrentRequest()
            return generation
        }

        val isNativeServerRequest = ServerStreams.isNativeRequest(videoId)
        val serverSources = ServerStreams.sources(type, videoId, season, episode, forceRefresh)
        val preferredGroupIds = serverSources.filter { it.preferred }.mapTo(mutableSetOf()) { it.addonId }
        val installedAddons = if (isNativeServerRequest) emptyList() else AddonRepository.uiState.value.addons.enabledAddons()
        PlayerSettingsRepository.ensureLoaded()
        val playerSettings = PlayerSettingsRepository.uiState.value
        val debridSettings = DebridSettingsRepository.snapshot()
        val pluginScrapers = if (AppFeaturePolicy.pluginsEnabled && !isNativeServerRequest) {
            pluginUiState.scrapers.filter { pluginUiState.pluginsEnabled && it.enabled && it.supportsType(type) }
        } else {
            emptyList()
        }
        val pluginProviderGroups = pluginScrapers.toPluginProviderGroups(
            repositories = pluginUiState.repositories,
            groupByRepository = pluginUiState.groupStreamsByRepository,
        )
        val usenetSource = if (AppFeaturePolicy.usenetEnabled && !isNativeServerRequest) {
            UsenetStreamSource.create(type, videoId, season, episode, parentMetaId)
        } else {
            null
        }

        if (installedAddons.isEmpty() && pluginProviderGroups.isEmpty() && serverSources.isEmpty() && usenetSource == null) {
            InAppLogger.warn("Streams/PlayerStreamsRepository", "No stream addons or plugin scrapers installed for type=$type id=$videoId")
            publish(StreamsUiState(
                requestToken = requestToken,
                isAnyLoading = false,
                emptyStateReason = com.nuvio.app.features.streams.StreamsEmptyStateReason.NoAddonsInstalled,
            ))
            return generation
        }

        val streamAddons = installedAddons
            .mapNotNull { addon ->
                val manifest = addon.manifest ?: return@mapNotNull null
                if (!manifest.supportsStream(type, videoId)) return@mapNotNull null

                InstalledStreamAddonTarget(
                    addonName = addon.displayTitle.ifBlank { manifest.name },
                    addonId = addon.streamAddonInstanceId(manifest.id),
                    manifest = manifest,
                    manifestUrl = addon.manifestUrl,
                    presentationToken = addon.streamSearchPresentationToken,
                )
            }

        InAppLogger.info(
            "Streams/PlayerStreamsRepository",
            "Found addons=${streamAddons.size} pluginGroups=${pluginProviderGroups.size} pluginScrapers=${pluginScrapers.size} " +
                "for type=$type id=$videoId",
        )

        if (streamAddons.isEmpty() && pluginProviderGroups.isEmpty() && serverSources.isEmpty() && usenetSource == null) {
            InAppLogger.warn("Streams/PlayerStreamsRepository", "No compatible stream addon/plugin for type=$type id=$videoId")
            publish(StreamsUiState(
                requestToken = requestToken,
                isAnyLoading = false,
                emptyStateReason = com.nuvio.app.features.streams.StreamsEmptyStateReason.NoCompatibleAddons,
            ))
            return generation
        }

        val searchTargets = StreamSearchTargets(
            type = type,
            videoId = videoId,
            season = season,
            episode = episode,
            streamAddons = streamAddons,
            serverSources = serverSources,
            pluginProviderGroups = pluginProviderGroups,
            usenetSource = usenetSource,
            parentMetaId = parentMetaId,
            parentMetaType = parentMetaType,
            sourceVersion = expectedSourceVersion,
            configurationChanges = streamSourceConfigurationChanges(),
            isConfigurationCurrent = ::configurationCurrent,
        )
        val installedAddonOrder = BuiltInUsenetOrder.sourceOrder(
            addonNames = streamAddons.map { it.addonName },
            addonUrls = streamAddons.map { it.manifestUrl },
            usenetName = usenetSource?.addonName,
            addonsAbove = UsenetRepository.sources().addonsAbove,
        )
        val initialGroups = StreamAutoPlaySelector.orderAddonStreams(streamAddons.map { addon ->
            AddonStreamGroup(
                addonName = addon.addonName,
                addonId = addon.addonId,
                streams = emptyList(),
                isLoading = true,
            )
        } + pluginProviderGroups.map { providerGroup ->
            AddonStreamGroup(
                addonName = providerGroup.addonName,
                addonId = providerGroup.addonId,
                streams = emptyList(),
                isLoading = true,
            )
        } + serverSources.map { it.loadingGroup() } + listOfNotNull(usenetSource?.loadingGroup()), installedAddonOrder, preferredGroupIds)
        val isInitiallyLoading = initialGroups.any { it.isLoading }
        if (!publish(StreamsUiState(
            requestToken = requestToken,
            groups = initialGroups,
            activeAddonIds = initialGroups.map { it.addonId }.toSet() + listOfNotNull(usenetSource?.addonId),
            isAnyLoading = isInitiallyLoading,
        ))) return generation

        val job = searchScope.launch(start = CoroutineStart.LAZY) {
            fun isOwnerCurrent(): Boolean = stateFlow.value.requestToken == requestToken && ownedSearch.authority.isCurrent() && configurationCurrent()
            fun updateOwnedState(transform: (StreamsUiState) -> StreamsUiState) {
                ownedSearch.authority.readIfCurrent {
                    if (configurationCurrent()) stateFlow.updateForPlayerStreamRequest(requestToken, ::configurationCurrent, transform)
                }
            }
            if (!isOwnerCurrent()) {
                retireCurrentRequest()
                return@launch
            }
            val installedAddonIds = streamAddons.map { it.addonId }.toSet()
            val installedAddonNames = installedAddonOrder.toSet()
            val pluginRemainingByAddonId = pluginProviderGroups
                .associate { it.addonId to it.scrapers.size }
                .toMutableMap()
            val pluginFirstErrorByAddonId = mutableMapOf<String, String>()

            fun presentStreamGroup(group: AddonStreamGroup): AddonStreamGroup {
                val arrangedGroup = UsenetPlayback.arrangeOutcomes(group)
                val badgeGroup = StreamBadgePresentation.apply(
                    groups = listOf(arrangedGroup),
                    rules = streamBadgeRules,
                ).firstOrNull() ?: group
                return DebridStreamPresentation.apply(
                    groups = listOf(UsenetPlayback.arrangeOutcomes(badgeGroup)),
                    settings = debridSettings,
                ).firstOrNull() ?: badgeGroup
            }

            fun publishStreamGroup(group: AddonStreamGroup) {
                updateOwnedState { current ->
                    val updated = StreamAutoPlaySelector.orderAddonStreams(
                        groups = current.groups.map { currentGroup ->
                            if (currentGroup.addonId == group.addonId) group else currentGroup
                        },
                        installedOrder = installedAddonOrder,
                        preferredGroupIds = preferredGroupIds,
                    )
                    val anyLoading = updated.any { it.isLoading }
                    current.copy(
                        groups = updated,
                        isAnyLoading = anyLoading,
                        emptyStateReason = updated.toEmptyStateReason(anyLoading),
                    )
                }
            }

            StreamSearchSessions.search(
                owner = ownedSearch,
                targets = searchTargets,
                forceRefresh = forceRefresh,
                allowPluginScrapingDuringPlayback = true,
            ).collect { completion ->
                if (!isOwnerCurrent()) return@collect
                when (completion) {
                    is StreamLoadCompletion.Addon -> {
                        publishStreamGroup(presentStreamGroup(completion.group))
                    }

                    is StreamLoadCompletion.PluginScraper -> {
                        val remaining = (pluginRemainingByAddonId[completion.addonId] ?: 1) - 1
                        pluginRemainingByAddonId[completion.addonId] = remaining.coerceAtLeast(0)
                        if (!completion.error.isNullOrBlank() && pluginFirstErrorByAddonId[completion.addonId].isNullOrBlank()) {
                            pluginFirstErrorByAddonId[completion.addonId] = completion.error
                        }

                        updateOwnedState { current ->
                            val updated = StreamAutoPlaySelector.orderAddonStreams(
                                groups = current.groups.map { group ->
                                    if (group.addonId != completion.addonId) {
                                        group
                                    } else {
                                        val mergedStreams = group.streams.mergeScraperStreams(
                                            StreamBadgePresentation.applyToStreams(completion.streams, streamBadgeRules),
                                        )
                                        val stillLoading = remaining > 0
                                        val finalError = if (mergedStreams.isEmpty() && !stillLoading) {
                                            pluginFirstErrorByAddonId[completion.addonId]
                                        } else {
                                            null
                                        }
                                        group.copy(
                                            streams = mergedStreams,
                                            isLoading = stillLoading,
                                            error = finalError,
                                        )
                                    }
                                },
                                installedOrder = installedAddonOrder,
                                preferredGroupIds = preferredGroupIds,
                            )
                            val anyLoading = updated.any { it.isLoading }
                            current.copy(
                                groups = updated,
                                isAnyLoading = anyLoading,
                                emptyStateReason = updated.toEmptyStateReason(anyLoading),
                            )
                        }
                    }
                }
            }

            if (!isOwnerCurrent()) {
                retireCurrentRequest()
                return@launch
            }
            // A search dropped before it finished leaves its remaining sources without a result.
            updateOwnedState { it.withoutPendingGroups() }

            val completed = stateFlow.value.takeIf { it.requestToken == requestToken } ?: return@launch
            InAppLogger.info(
                "Streams/PlayerStreamsRepository",
                "Finished loading player streams type=$type id=$videoId groups=${completed.groups.size} streams=${completed.groups.sumOf { it.streams.size }}",
            )
            launch prepareStreams@ {
                if (!isOwnerCurrent()) return@prepareStreams
                val preparationState = stateFlow.value.takeIf { it.requestToken == requestToken }
                    ?: return@prepareStreams
                DirectDebridStreamPreparer.prepare(
                    streams = preparationState.groups
                        .filter { it.addonId in installedAddonIds }
                        .flatMap { it.streams },
                    season = season,
                    episode = episode,
                    playerSettings = playerSettings,
                    installedAddonNames = installedAddonNames,
                ) { original, prepared ->
                    updateOwnedState { current ->
                        current.copy(
                            groups = DirectDebridStreamPreparer.replacePreparedStream(
                                groups = current.groups,
                                original = original,
                                prepared = prepared,
                                eligibleGroupIds = installedAddonIds,
                            ),
                        )
                    }
                }
            }
        }
        val installed = ownership.runIfCurrent(ownedSearch.authority, ::configurationCurrent) {
            if (!ownership.owns(generation) || stateFlow.value.requestToken != requestToken) false
            else { setJob(job); true }
        } == true
        if (installed) job.start() else { job.cancel(); retireCurrentRequest() }
        return generation
    }
}
private data class PlayerInstalledStreamAddonTarget(
    val addonName: String,
    val addonId: String,
    val manifest: com.nuvio.app.features.addons.AddonManifest,
)

private fun StreamsUiState.streamDiagnostics(): String {
    val streamCount = groups.sumOf { it.streams.size }
    val loadingCount = groups.count { it.isLoading }
    val errorCount = groups.count { !it.error.isNullOrBlank() }
    val sampleGroups = groups.take(4).joinToString(prefix = "[", postfix = "]") { group ->
        buildString {
            append(group.addonName)
            append(':')
            append(group.streams.size)
            if (group.isLoading) append(":loading")
            if (!group.error.isNullOrBlank()) append(":error")
        }
    }
    val suffix = if (groups.size > 4) "+${groups.size - 4}" else ""
    return "groups=${groups.size} streams=$streamCount isAnyLoading=$isAnyLoading " +
        "loadingGroups=$loadingCount errorGroups=$errorCount empty=${emptyStateReason ?: "none"} " +
        "sample=$sampleGroups$suffix"
}

private fun com.nuvio.app.features.addons.ManagedAddon.streamAddonInstanceId(manifestId: String): String =
    "addon:$manifestId:$manifestUrl"

