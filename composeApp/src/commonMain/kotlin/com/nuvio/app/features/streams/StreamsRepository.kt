package com.nuvio.app.features.streams

import co.touchlab.kermit.Logger
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.debrid.DirectDebridStreamPreparer
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DebridStreamPresentation
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.DownloadSubtitles
import com.nuvio.app.features.downloads.displayTitle
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.plugins.PluginsUiState
import com.nuvio.app.features.servers.ServerStreams
import com.nuvio.app.features.servers.ServerRepository
import com.nuvio.app.features.usenet.BuiltInUsenetOrder
import com.nuvio.app.features.usenet.UsenetPlayback
import com.nuvio.app.features.usenet.UsenetRepository
import com.nuvio.app.features.usenet.UsenetStreamSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import com.nuvio.app.features.player.SourceSearchOwnership
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*

object StreamsRepository {
    private val log = Logger.withTag("StreamsRepo")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(StreamsUiState())
    val uiState: StateFlow<StreamsUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null
    private var activeRequestKey: LocalStreamRequestKey? = null
    private var activeRequestAuthority: StreamSearchAuthority? = null
    private val activeLoadToken = MutableStateFlow<Any?>(null)
    internal val requestAttempt: StateFlow<Any?> = activeLoadToken.asStateFlow()
    private val loadOwnership = SourceSearchOwnership()

    init {
        scope.launch {
            UsenetPlayback.outcomeChanges.drop(1).collect {
                _uiState.update { current ->
                    val groups = UsenetPlayback.arrangeOutcomes(current.groups)
                    if (groups === current.groups) current else current.copy(groups = groups)
                }
            }
        }
    }

    fun requestToken(
        type: String,
        videoId: String,
        season: Int? = null,
        episode: Int? = null,
        manualSelection: Boolean = false,
        parentMetaId: String? = null,
        parentMetaType: String? = type,
    ): String = streamSearchRequestToken(
        streamSearchMediaKey(type, videoId, season, episode, parentMetaId, parentMetaType), manualSelection,
    )

    fun load(
        type: String,
        videoId: String,
        parentMetaId: String? = null,
        season: Int? = null,
        episode: Int? = null,
        manualSelection: Boolean = false,
        downloadedProviderLabel: String = "Downloaded",
        runtimeMinutes: Int? = null,
        parentMetaType: String? = type,
        streamSearchLaunchId: Long? = null,
    ) {
        load(
            type = type,
            videoId = videoId,
            parentMetaId = parentMetaId,
            season = season,
            episode = episode,
            manualSelection = manualSelection,
            downloadedProviderLabel = downloadedProviderLabel,
            forceRefresh = false,
            runtimeMinutes = runtimeMinutes,
            parentMetaType = parentMetaType,
            streamSearchLaunchId = streamSearchLaunchId,
        )
    }

    fun reload(
        type: String,
        videoId: String,
        parentMetaId: String? = null,
        season: Int? = null,
        episode: Int? = null,
        manualSelection: Boolean = false,
        downloadedProviderLabel: String = "Downloaded",
        runtimeMinutes: Int? = null,
        parentMetaType: String? = type,
        streamSearchLaunchId: Long? = null,
    ) {
        load(
            type = type,
            videoId = videoId,
            parentMetaId = parentMetaId,
            season = season,
            episode = episode,
            manualSelection = manualSelection,
            downloadedProviderLabel = downloadedProviderLabel,
            forceRefresh = true,
            runtimeMinutes = runtimeMinutes,
            parentMetaType = parentMetaType,
            streamSearchLaunchId = streamSearchLaunchId,
        )
    }

    private fun load(
        type: String,
        videoId: String,
        parentMetaId: String?,
        season: Int?,
        episode: Int?,
        manualSelection: Boolean,
        downloadedProviderLabel: String,
        forceRefresh: Boolean,
        runtimeMinutes: Int?,
        parentMetaType: String?,
        streamSearchLaunchId: Long?,
    ) {
        val mediaKey = streamSearchMediaKey(type, videoId, season, episode, parentMetaId, parentMetaType)
        val launchEntry = streamSearchLaunchId?.let(StreamLaunchStore::getWithDiskCacheOwner)
        val launchMatches = streamSearchLaunchId == null || launchEntry?.launch?.let { launch ->
            val launched = streamSearchMediaKey(
                launch.type, launch.videoId, launch.seasonNumber, launch.episodeNumber,
                launch.parentMetaId ?: launch.videoId, launch.parentMetaType ?: launch.type,
            )
            launched.copy(videoId = mediaKey.videoId) == mediaKey
        } == true
        val launchOwner = launchEntry?.metadataOwner
        if (!launchMatches) return
        val ownedSearch = if (streamSearchLaunchId == null) captureOwnedStreamSearch()
            else captureOwnedStreamSearchForOwner(launchOwner)
        ownedSearch ?: return
        if (!ownedSearch.authority.isCurrent()) return
        val pluginUiState = if (AppFeaturePolicy.pluginsEnabled) {
            PluginRepository.initialize()
            PluginRepository.uiState.value
        } else {
            PluginsUiState(pluginsEnabled = false)
        }
        val requestToken = requestToken(
            type = type,
            videoId = videoId,
            season = season,
            episode = episode,
            manualSelection = manualSelection,
            parentMetaId = parentMetaId,
            parentMetaType = parentMetaType,
        )
        ServerRepository.ensureLoaded()
        if (UsenetRepository.isSupported) UsenetRepository.ensureLoaded()
        if (!ownedSearch.authority.isCurrent()) return
        val requestKey = LocalStreamRequestKey(
            ownedSearch.authority.key, mediaKey, pluginUiState.groupStreamsByRepository, manualSelection,
            configuration = currentLocalStreamConfiguration(type, pluginUiState),
        )
        val expectedSourceVersion = checkNotNull(requestKey.configuration)
        fun configurationCurrent(): Boolean = isCurrentLocalStreamConfiguration(type, expectedSourceVersion)
        if (!configurationCurrent()) return
        val loadToken = Any()
        val admission = loadOwnership.runIfCurrent(ownedSearch.authority, ::configurationCurrent) {
                val currentState = _uiState.value
                if (!forceRefresh && activeRequestKey == requestKey &&
                    (currentState.groups.isNotEmpty() || currentState.emptyStateReason != null || currentState.isAnyLoading)
                ) return@runIfCurrent null
                val retiredJob = activeJob
                activeRequestKey = requestKey
                activeRequestAuthority = ownedSearch.authority
                activeLoadToken.value = loadToken
                activeJob = null
                _uiState.value = StreamsUiState(requestToken = requestToken)
                PluginRepository.setLocalPluginSearchPaused(false)
                retiredJob to Unit
        } ?: return
        admission.first?.cancel()
        fun retireCurrentRequest() {
            val retired = loadOwnership.withLock {
                if (!activeLoadToken.compareAndSet(loadToken, null)) return@withLock null
                val job = activeJob
                activeJob = null
                activeRequestKey = null
                activeRequestAuthority = null
                _uiState.value = StreamsUiState(requestToken = requestToken, autoPlayDecided = true,
                    emptyStateReason = StreamsEmptyStateReason.StreamFetchFailed)
                job
            }
            retired?.cancel()
        }
        fun publish(next: StreamsUiState): Boolean {
            val published = loadOwnership.runIfCurrent(ownedSearch.authority, ::configurationCurrent) {
                if (activeLoadToken.value !== loadToken) false else { _uiState.value = next; true }
            } == true
            if (!published) retireCurrentRequest()
            return published
        }
        if (!ownedSearch.authority.isCurrent() || !configurationCurrent()) {
            retireCurrentRequest()
            return
        }

        PlayerSettingsRepository.ensureLoaded()
        val playerSettings = PlayerSettingsRepository.uiState.value
        val debridSettings = DebridSettingsRepository.snapshot()
        val streamBadgeRules = StreamBadgeSettingsRepository.snapshot()
        InAppLogger.info(
            "Streams/StreamsRepository",
            "Loading streams type=$type id=$videoId season=${season ?: -1} episode=${episode ?: -1} " +
                "manual=$manualSelection force=$forceRefresh",
        )
        val autoPlayMode = playerSettings.streamAutoPlayMode
        val smartSettings = SmartStreamSettingsRepository.state.value
        val smartAutoPlay = !manualSelection && smartSettings.autoPlay
        val smartDevice = if (smartAutoPlay) currentSmartDeviceProfile() else null
        val isAutoPlayEnabled = smartAutoPlay || (
            !manualSelection && autoPlayMode != StreamAutoPlayMode.MANUAL &&
                !(autoPlayMode == StreamAutoPlayMode.REGEX_MATCH &&
                    !StreamAutoPlayPolicy.isRegexSelectionConfigured(playerSettings.streamAutoPlayRegex))
            )

        // Look up persisted binge group when both settings are enabled
        val persistedBingeGroup = if (
            !manualSelection && playerSettings.streamAutoPlayPreferBingeGroup &&
            playerSettings.streamAutoPlayReuseBingeGroup
        ) {
            parentMetaId?.let { BingeGroupCacheRepository.get(it) }
        } else null
        val persistedFilename = if (persistedBingeGroup != null) {
            parentMetaId?.let { BingeGroupCacheRepository.getFilename(it) }
        } else null
        val persistedInfoHash = if (persistedBingeGroup != null) {
            parentMetaId?.let { BingeGroupCacheRepository.getInfoHash(it) }
        } else null

        // Enable direct auto-play flow if normal auto-play is enabled,
        // OR if we have a persisted binge group in MANUAL mode
        val bingeGroupDirectFlow = !manualSelection &&
            persistedBingeGroup != null &&
            autoPlayMode == StreamAutoPlayMode.MANUAL
        val isDirectAutoPlayFlow = isAutoPlayEnabled || bingeGroupDirectFlow
        val autoPlaySourcePolicy = if (isDirectAutoPlayFlow) {
            SmartAutoPlaySourcePolicy.capture(debridSettings.activeResolverProviderId)
        } else null

        if (isDirectAutoPlayFlow) {
            if (!publish(StreamsUiState(
                requestToken = requestToken,
                isDirectAutoPlayFlow = true,
                autoPlayDecided = true,
                showDirectAutoPlayOverlay = true,
            ))) return
        }

        if (!ownedSearch.authority.isCurrent() || !configurationCurrent()) { retireCurrentRequest(); return }
        val downloadedGroup = findDownloadedStreamGroup(type, videoId, parentMetaId, season, episode, downloadedProviderLabel)
        if (!ownedSearch.authority.isCurrent() || !configurationCurrent()) { retireCurrentRequest(); return }
        val embeddedStreams = MetaDetailsRepository.findEmbeddedStreams(videoId)
        if (embeddedStreams.isNotEmpty() && ownedSearch.authority.isCurrent()) {
            log.d { "Using ${embeddedStreams.size} embedded streams for type=$type id=$videoId" }
            InAppLogger.info("Streams/StreamsRepository", "Using embedded streams count=${embeddedStreams.size} type=$type id=$videoId")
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
            val finalGroups = listOfNotNull(downloadedGroup, presentedGroup)
            publish(StreamsUiState(
                requestToken = requestToken,
                groups = finalGroups,
                autoPlayDecided = true,
                activeAddonIds = finalGroups.map { it.addonId }.toSet(),
                isAnyLoading = false,
            ))
            return
        }

        if (!ownedSearch.authority.isCurrent() || !configurationCurrent()) { retireCurrentRequest(); return }

        val isNativeServerRequest = ServerStreams.isNativeRequest(videoId)
        val serverSources = ServerStreams.sources(type, videoId, season, episode, forceRefresh)
        val preferredGroupIds = serverSources.filter { it.preferred }.mapTo(mutableSetOf()) { it.addonId }
        val installedAddons = if (isNativeServerRequest) emptyList() else AddonRepository.uiState.value.addons.enabledAddons()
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

        fun showOnlyDownloadedOrEmpty(reason: StreamsEmptyStateReason, logMessage: String) {
            if (!ownedSearch.authority.isCurrent() || !configurationCurrent()) { retireCurrentRequest(); return }
            publish(if (downloadedGroup != null) {
                StreamsUiState(
                    requestToken = requestToken,
                    groups = listOf(downloadedGroup),
                    activeAddonIds = setOf(DOWNLOADED_ADDON_ID),
                    isAnyLoading = false,
                    autoPlayDecided = true,
                )
            } else {
                InAppLogger.warn("Streams/StreamsRepository", logMessage)
                StreamsUiState(
                    requestToken = requestToken,
                    isAnyLoading = false,
                    emptyStateReason = reason,
                    autoPlayDecided = true,
                )
            })
        }

        if (installedAddons.isEmpty() && pluginProviderGroups.isEmpty() && serverSources.isEmpty() && usenetSource == null) {
            showOnlyDownloadedOrEmpty(
                StreamsEmptyStateReason.NoAddonsInstalled,
                "No stream addons or plugin scrapers installed for type=$type id=$videoId",
            )
            return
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

        log.d { "Found ${streamAddons.size} addons for stream type=$type id=$videoId" }
        InAppLogger.info(
            "Streams/StreamsRepository",
            "Found addons=${streamAddons.size} pluginGroups=${pluginProviderGroups.size} pluginScrapers=${pluginScrapers.size} " +
                "for type=$type id=$videoId",
        )

        if (streamAddons.isEmpty() && pluginProviderGroups.isEmpty() && serverSources.isEmpty() && usenetSource == null) {
            showOnlyDownloadedOrEmpty(
                StreamsEmptyStateReason.NoCompatibleAddons,
                "No compatible stream addon/plugin for type=$type id=$videoId",
            )
            return
        }

        // Initialise loading placeholders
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
        val groupOrder = StreamGroupOrder(installedAddonOrder, preferredGroupIds)
        val placeholderGroups = groupOrder.order(streamAddons.map { addon ->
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
        } + serverSources.map { it.loadingGroup() } + listOfNotNull(usenetSource?.loadingGroup()))
        val initialGroups = listOfNotNull(downloadedGroup) + placeholderGroups
        val isInitiallyLoading = initialGroups.any { it.isLoading }
        if (!publish(StreamsUiState(
            requestToken = requestToken,
            groups = initialGroups,
            activeAddonIds = initialGroups.map { it.addonId }.toSet() + listOfNotNull(usenetSource?.addonId),
            isAnyLoading = isInitiallyLoading,
            emptyStateReason = null,
            isDirectAutoPlayFlow = isDirectAutoPlayFlow,
            autoPlayDecided = true,
            showDirectAutoPlayOverlay = isDirectAutoPlayFlow,
        ))) return

        val job = scope.launch(start = CoroutineStart.LAZY) {
            fun isActiveSearch(): Boolean =
                activeLoadToken.value === loadToken && ownedSearch.authority.isCurrent() && configurationCurrent()
            if (!isActiveSearch()) {
                retireCurrentRequest()
                return@launch
            }
            fun updateOwnedState(transform: (StreamsUiState) -> StreamsUiState) {
                loadOwnership.runIfCurrent(ownedSearch.authority, ::configurationCurrent) {
                    if (activeLoadToken.value === loadToken) _uiState.update { current ->
                        if (!configurationCurrent()) current else transform(current).takeIf { configurationCurrent() } ?: current
                    }
                }
            }
            val pluginRemainingByAddonId = pluginProviderGroups
                .associate { it.addonId to it.scrapers.size }
                .toMutableMap()
            val pluginFirstErrorByAddonId = mutableMapOf<String, String>()
                pluginProviderGroups.sumOf { it.scrapers.size } +
                serverSources.size

            val expectedFilename = if (isDirectAutoPlayFlow) {
                persistedFilename?.let { FilenameEpisodeMatcher.target(it, season, episode) }
            } else null
            val installedAddonNames = installedAddonOrder.toSet()
            val installedAddonIds = streamAddons.map { it.addonId }.toSet()
            val autoPlayAddonIds = installedAddonIds + listOfNotNull(usenetSource?.addonId)
            var autoSelectTriggered = false
            var timeoutElapsed = false
            fun smartRanking(
                streams: List<StreamItem> = _uiState.value.groups.flatMap { it.streams },
                bestOnly: Boolean = false,
                target: SmartTarget? = null,
            ): SmartAutoPlayRanking? = smartDevice?.let { device ->
                SmartStreamRanking.rankForAutoPlay(
                    streams = streams,
                    bestOnly = bestOnly,
                    target = target ?: SmartStreamRanking.target(device, smartSettings),
                    settings = smartSettings,
                    device = device,
                    debridEnabled = debridSettings.canResolvePlayableLinks,
                    isEpisode = season != null && episode != null,
                    preferredBingeGroup = persistedBingeGroup,
                    runtimeMinutes = runtimeMinutes,
                    sourcePolicy = autoPlaySourcePolicy,
                )
            }

            val preview = if (smartAutoPlay) SmartAutoPlayPreview { rows, target ->
                smartRanking(rows, bestOnly = true, target = target)?.ranked?.firstOrNull()
            } else null

            fun smartEvaluation(ranking: SmartAutoPlayRanking): StreamAutoPlayEvaluation {
                val ready = ranking.ranked.map { it.stream }
                return StreamAutoPlayEvaluation(stream = ready.firstOrNull(), readyStreams = ready)
            }

            fun evaluateAutoPlay(
                bingeGroupOnly: Boolean = false,
                groups: List<AddonStreamGroup> = _uiState.value.groups,
            ): StreamAutoPlayEvaluation =
                if (smartAutoPlay && !bingeGroupOnly) {
                    smartRanking()?.let(::smartEvaluation) ?: StreamAutoPlayEvaluation()
                } else StreamAutoPlaySelector.evaluateAutoPlay(
                    firstOnly = false,
                    streams = groups.asSequence().flatMap { it.streams },
                    mode = autoPlayMode,
                    regexPattern = playerSettings.streamAutoPlayRegex,
                    source = playerSettings.streamAutoPlaySource,
                    installedAddonNames = installedAddonNames,
                    installedAddonIds = autoPlayAddonIds,
                    selectedAddons = playerSettings.streamAutoPlaySelectedAddons,
                    selectedPlugins = playerSettings.streamAutoPlaySelectedPlugins,
                    preferredBingeGroup = persistedBingeGroup,
                    preferBingeGroupInSelection = persistedBingeGroup != null,
                    bingeGroupOnly = bingeGroupOnly,
                    debridEnabled = debridSettings.canResolvePlayableLinks,
                    activeResolverProviderId = debridSettings.activeResolverProviderId,
                )

            fun settleAutoPlay(evaluation: StreamAutoPlayEvaluation) {
                if (!isActiveSearch() || autoSelectTriggered) return
                autoSelectTriggered = true
                updateOwnedState { current ->
                    if (evaluation.stream == null) {
                        current.copy(
                            autoPlayStream = null,
                            autoPlayCandidates = emptyList(),
                            isDirectAutoPlayFlow = false,
                            showDirectAutoPlayOverlay = false,
                        )
                    } else {
                        current.copy(
                            autoPlayStream = evaluation.stream,
                            autoPlayCandidates = evaluation.readyStreams,
                        )
                    }
                }
            }

            fun updateAutoPlayAfterStreamsChanged(
                collectorPreview: SmartAutoPlayPreview? = null,
                insertion: ScraperInsertion? = null,
            ) {
                if (!isActiveSearch() || !isDirectAutoPlayFlow || autoSelectTriggered) return

                if (persistedBingeGroup != null && !timeoutElapsed) {
                    val groups = _uiState.value.groups
                    val policy = autoPlaySourcePolicy ?: return
                    val debridEnabled = debridSettings.canResolvePlayableLinks
                    val canPrepare: (StreamItem) -> Boolean = { stream ->
                        policy.canPrepare(stream, debridEnabled)
                    }
                    val match = groups.preferredEpisodeStream(
                        persistedBingeGroup, expectedFilename, persistedInfoHash, canPrepare,
                    )
                    if (match != null) {
                        settleAutoPlay(StreamAutoPlayEvaluation(match, groups.flatMap { it.streams }.filter(canPrepare)))
                        return
                    }
                }

                if (smartAutoPlay) {
                    val snapshot = _uiState.value.groups
                    var total = 0
                    var loaded = 0
                    for (group in snapshot) {
                        if (group.isLocalDownload) continue
                        total++
                        if (!group.isLoading) loaded++
                    }
                    val allLoaded = loaded == total
                    val summaryOnly = !allLoaded && !timeoutElapsed
                    val ranking: SmartAutoPlayRanking?
                    val candidate: SmartStreamInfo?
                    if (summaryOnly && collectorPreview != null) {
                        val device = smartDevice ?: return
                        ranking = null
                        candidate = collectorPreview.bestInfo(
                            snapshot, SmartStreamRanking.target(device, smartSettings), insertion,
                        )
                    } else {
                        val evaluated = smartRanking(snapshot.flatMap { it.streams }, bestOnly = summaryOnly) ?: return
                        ranking = evaluated
                        candidate = evaluated.ranked.firstOrNull()?.info
                    }
                    updateOwnedState { current ->
                        current.copy(
                            smartAutoPlaySearch = SmartAutoPlaySearch(
                                loadedSources = loaded,
                                totalSources = total,
                                candidateSummary = candidate?.summary(instantLabel = null),
                            ),
                        )
                    }
                    if (ranking != null && !summaryOnly && (allLoaded || ranking.ranked.isNotEmpty())) {
                        settleAutoPlay(smartEvaluation(ranking))
                    }
                    return
                }

                val earlyEvaluation = when {
                    timeoutElapsed -> evaluateAutoPlay()
                    persistedBingeGroup != null -> evaluateAutoPlay(bingeGroupOnly = true)
                    else -> null
                }
                if (earlyEvaluation?.stream != null) {
                    settleAutoPlay(earlyEvaluation)
                    return
                }

                if (
                    _uiState.value.groups.areAutoPlaySourcesLoaded(
                        source = playerSettings.streamAutoPlaySource,
                        installedAddonIds = autoPlayAddonIds,
                    )
                ) {
                    settleAutoPlay(evaluateAutoPlay())
                }
            }

            fun presentStreamGroup(group: AddonStreamGroup): AddonStreamGroup {
                val arrangedGroup = UsenetPlayback.arrangeOutcomes(group)
                val badgeGroup = StreamBadgePresentation.apply(
                    groups = listOf(arrangedGroup),
                    rules = streamBadgeRules,
                ).firstOrNull() ?: group
                return DebridStreamPresentation.apply(
                    groups = listOf(badgeGroup),
                    settings = debridSettings,
                ).firstOrNull() ?: badgeGroup
            }

            fun publishAddonGroup(group: AddonStreamGroup) {
                updateOwnedState { current ->
                    val updated = groupOrder.order(
                        groups = current.groups.map { currentGroup ->
                            if (currentGroup.addonId == group.addonId) group else currentGroup
                        },
                    )
                    val anyLoading = updated.any { it.isLoading }
                    current.copy(
                        groups = updated,
                        isAnyLoading = anyLoading,
                        emptyStateReason = updated.toEmptyStateReason(anyLoading),
                    )
                }
                updateAutoPlayAfterStreamsChanged(preview)
            }

            updateAutoPlayAfterStreamsChanged(preview)

            val timeoutJob = if (smartAutoPlay) {
                val timeoutSeconds = playerSettings.streamAutoPlayTimeoutSeconds
                val maxWaitMs = when {
                    timeoutSeconds <= 0 -> 0L
                    timeoutSeconds == Int.MAX_VALUE -> SMART_AUTOPLAY_UNLIMITED_WAIT_MS
                    else -> timeoutSeconds * 1_000L
                }
                launch {
                    delay(maxWaitMs)
                    timeoutElapsed = true
                    updateAutoPlayAfterStreamsChanged()
                }
            } else if (isDirectAutoPlayFlow) {
                val timeoutSeconds = playerSettings.streamAutoPlayTimeoutSeconds
                val isUnlimitedTimeout = timeoutSeconds == Int.MAX_VALUE
                // Timeout semantics:
                // - 0 (instant): timeoutElapsed immediately, full select on each response
                // - 1-30 (bounded): wait the configured delay, then full select
                // - unlimited (Int.MAX_VALUE): timeoutElapsed immediately, full select on each response,
                //   with 60s hard fallback to stream picker
                if (timeoutSeconds <= 0 || isUnlimitedTimeout) {
                    timeoutElapsed = true
                    // For unlimited: launch a hard 60s fallback to dismiss overlay
                    if (isUnlimitedTimeout) {
                        launch {
                            delay(60_000L)
                            if (!autoSelectTriggered) {
                                settleAutoPlay(evaluateAutoPlay())
                            }
                        }
                    } else {
                        null
                    }
                } else {
                    // Bounded timeout (1-30s)
                    launch {
                        delay(timeoutSeconds * 1_000L)
                        timeoutElapsed = true
                        if (!autoSelectTriggered) {
                            val groups = _uiState.value.groups
                            if (groups.any { it.streams.isNotEmpty() }) {
                                val evaluation = evaluateAutoPlay(groups = groups)
                                if (shouldSettleTimedOutAutoPlay(
                                    evaluation, groups, playerSettings.streamAutoPlaySource,
                                    playerSettings.streamAutoPlaySelectedAddons,
                                )) {
                                    settleAutoPlay(evaluation)
                                }
                            }
                        }
                    }
                }
            } else {
                null
            }

            StreamSearchSessions.search(
                owner = ownedSearch,
                targets = searchTargets,
                forceRefresh = forceRefresh,
            ).collect { completion ->
                if (!isActiveSearch()) return@collect
                when (completion) {
                    is StreamLoadCompletion.Addon -> {
                        val result = completion.group
                        publishAddonGroup(presentStreamGroup(result))
                    }

                    is StreamLoadCompletion.PluginScraper -> {
                        var insertion: ScraperInsertion? = null
                        val remaining = (pluginRemainingByAddonId[completion.addonId] ?: 1) - 1
                        pluginRemainingByAddonId[completion.addonId] = remaining.coerceAtLeast(0)
                        if (!completion.error.isNullOrBlank() && pluginFirstErrorByAddonId[completion.addonId].isNullOrBlank()) {
                            pluginFirstErrorByAddonId[completion.addonId] = completion.error
                        }

                        updateOwnedState { current ->
                            val updated = groupOrder.order(
                                groups = current.groups.map { group ->
                                    if (group.addonId != completion.addonId) {
                                        group
                                    } else {
                                        val mergedStreams = group.streams.mergeScraperStreams(
                                            StreamBadgePresentation.applyToStreams(completion.streams, streamBadgeRules),
                                            onInsertion = if (preview == null) null else { change -> insertion = change },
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
                                beforeMerge = current.groups,
                                scraperRows = completion.streams,
                            )
                            val anyLoading = updated.any { it.isLoading }
                            current.copy(
                                groups = updated,
                                isAnyLoading = anyLoading,
                                emptyStateReason = updated.toEmptyStateReason(anyLoading),
                            )
                        }
                        updateAutoPlayAfterStreamsChanged(preview, insertion)
                    }

                }
            }

            if (!isActiveSearch()) {
                // No replacement owner's state was published by this retired attempt.
                retireCurrentRequest()
                timeoutJob?.cancel()
                return@launch
            }

            // A search dropped before it finished leaves its remaining sources without a result.
            updateOwnedState { it.withoutPendingGroups() }

            launch {
                if (!isActiveSearch()) return@launch
                DirectDebridStreamPreparer.prepare(
                    streams = _uiState.value.groups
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
                    updateAutoPlayAfterStreamsChanged()
                }
            }

            if (isDirectAutoPlayFlow && !autoSelectTriggered) {
                settleAutoPlay(evaluateAutoPlay())
            }
            InAppLogger.info(
                "Streams/StreamsRepository",
                "Finished loading streams type=$type id=$videoId groups=${_uiState.value.groups.size} streams=${_uiState.value.groups.sumOf { it.streams.size }}",
            )
            timeoutJob?.cancel()
        }
        val installed = loadOwnership.runIfCurrent(ownedSearch.authority, ::configurationCurrent) {
            if (activeLoadToken.value !== loadToken) false else { activeJob = job; true }
        } == true
        if (installed) job.start() else { job.cancel(); retireCurrentRequest() }
    }

    /** Capture once, before automatic preparation. Same-title force refresh gets a new identity. */
    internal fun captureAutoPlayRequest(requestToken: String, expectedAttempt: Any?): StreamSearchAttempt? =
        loadOwnership.withLock {
            val token = activeLoadToken.value ?: return@withLock null
            val state = _uiState.value
            if (token !== expectedAttempt || state.requestToken != requestToken) return@withLock null
            val key = activeRequestKey ?: return@withLock null
            val authority = activeRequestAuthority ?: return@withLock null
            val stream = state.autoPlayStream ?: return@withLock null
            StreamSearchAttempt(token, key, authority, requestToken, stream)
        }?.takeIf(::isCurrentRequest)

    /** Never recapture a replacement attempt after a suspending resolver returns. */
    internal fun isCurrentRequest(attempt: StreamSearchAttempt): Boolean {
        val configuration = attempt.key.configuration ?: return false
        return loadOwnership.runIfCurrent(attempt.authority, {
            isCurrentLocalStreamConfiguration(attempt.key.media.requestType, configuration)
        }) {
            attempt.matches(activeLoadToken.value, activeRequestKey, activeRequestAuthority, _uiState.value)
        } == true
    }

    fun selectFilter(addonId: String?) {
        _uiState.update { it.copy(selectedFilter = addonId) }
    }

    fun consumeAutoPlay() = loadOwnership.withLock {
        activeRequestKey = null
        activeRequestAuthority = null
        _uiState.update {
            it.copy(
                autoPlayStream = null,
                autoPlayCandidates = emptyList(),
                isDirectAutoPlayFlow = false,
                showDirectAutoPlayOverlay = false,
            )
        }
    }

    fun skipAutoPlayStream(stream: StreamItem): Boolean {
        var hasNext = false
        _uiState.update { current ->
            val failedIndex = current.autoPlayCandidates.indexOf(stream)
            val remaining = if (failedIndex >= 0) {
                current.autoPlayCandidates.drop(failedIndex + 1)
            } else {
                current.autoPlayCandidates.drop(1)
            }
            hasNext = remaining.isNotEmpty()
            current.copy(
                autoPlayStream = remaining.firstOrNull(),
                autoPlayCandidates = remaining,
                isDirectAutoPlayFlow = remaining.isNotEmpty(),
                showDirectAutoPlayOverlay = remaining.isNotEmpty(),
                overlayMessage = null,
            )
        }
        return hasNext
    }

    fun cancelLoading() {
        val retired = loadOwnership.withLock {
            PluginRepository.setLocalPluginSearchPaused(true)
            activeLoadToken.value = null
            val job = activeJob
            activeJob = null
            _uiState.update { current ->
                if (!current.isAnyLoading && current.groups.none { it.isLoading }) current
                else {
                    val updatedGroups = current.groups.map { group ->
                        if (group.isLoading) group.copy(isLoading = false) else group
                    }
                    current.copy(
                        groups = updatedGroups,
                        isAnyLoading = false,
                        emptyStateReason = if (updatedGroups.isEmpty()) current.emptyStateReason
                            else updatedGroups.toEmptyStateReason(anyLoading = false),
                    )
                }
            }
            job
        }
        retired?.cancel()
    }

    fun clear() {
        val retired = loadOwnership.withLock {
            PluginRepository.setLocalPluginSearchPaused(true)
            activeLoadToken.value = null
            val job = activeJob
            activeJob = null
            activeRequestKey = null
            activeRequestAuthority = null
            _uiState.value = StreamsUiState()
            job
        }
        retired?.cancel()
    }

    fun setOverlayVisible(visible: Boolean, message: String? = null) {
        _uiState.update { it.copy(showDirectAutoPlayOverlay = visible, overlayMessage = message) }
    }

    private fun findDownloadedStreamGroup(
        type: String,
        videoId: String,
        parentMetaId: String?,
        season: Int?,
        episode: Int?,
        downloadedProviderLabel: String,
    ): AddonStreamGroup? {
        DownloadsRepository.ensureLoaded()
        val downloadedItem = DownloadsRepository.findPlayableDownload(
            parentMetaId = parentMetaId ?: videoId,
            seasonNumber = season,
            episodeNumber = episode,
            videoId = videoId,
        ) ?: return null
        val localUri = DownloadsRepository.playableLocalFileUri(downloadedItem) ?: return null

        val streamItem = createDownloadedStreamItem(
            type = type,
            downloadedItem = downloadedItem,
            localUri = localUri,
            downloadedProviderLabel = downloadedProviderLabel,
        )
        return AddonStreamGroup(
            addonName = DOWNLOADED_ADDON_ID,
            addonId = DOWNLOADED_ADDON_ID,
            streams = listOf(streamItem),
            isLoading = false,
        )
    }
}

internal fun createDownloadedStreamItem(
    type: String,
    downloadedItem: com.nuvio.app.features.downloads.DownloadItem,
    localUri: String,
    downloadedProviderLabel: String,
): StreamItem {
    val streamTitle = downloadedItem.streamTitle.ifBlank { downloadedItem.displayTitle() }
    val streamSubtitle = downloadedItem.streamSubtitle
        ?: downloadedItem.providerName.takeIf { it.isNotBlank() }
    return StreamItem(
        name = streamTitle,
        title = downloadedItem.episodeTitle ?: downloadedItem.title,
        description = streamSubtitle,
        url = localUri,
        // StreamDestination forwards this name to the player as its provider label.
        addonName = downloadedProviderLabel,
        addonId = DOWNLOADED_ADDON_ID,
        streamType = type,
        behaviorHints = StreamBehaviorHints(
            videoSize = downloadedItem.totalBytes?.takeIf { it > 0L } ?: downloadedItem.downloadedBytes,
        ),
        externalSubtitles = DownloadSubtitles.localSubtitles(localUri),
    )
}

private const val SMART_AUTOPLAY_UNLIMITED_WAIT_MS = 60_000L
