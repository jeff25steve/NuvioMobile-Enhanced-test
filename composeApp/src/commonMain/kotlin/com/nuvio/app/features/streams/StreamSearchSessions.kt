package com.nuvio.app.features.streams

import co.touchlab.kermit.Logger
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.memory.PlaybackActivity
import com.nuvio.app.features.addons.buildAddonResourceUrl
import com.nuvio.app.features.addons.fetchAddonResponseText
import com.nuvio.app.features.debrid.LocalDebridAvailabilityService
import com.nuvio.app.features.debrid.DebridServiceCredential
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.plugins.PluginScraperLimiter
import com.nuvio.app.features.plugins.pluginContentId
import com.nuvio.app.features.servers.ServerStreamSource
import com.nuvio.app.features.usenet.UsenetStreamSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.merge
import com.nuvio.app.features.plugins.pluginSettingsSearchRevision
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.streams_failed_to_load_scraper
import org.jetbrains.compose.resources.getString

/** The addons, servers and plugin scrapers one search queries. */
internal class StreamSearchTargets(
    val type: String,
    val videoId: String,
    val season: Int?,
    val episode: Int?,
    val streamAddons: List<InstalledStreamAddonTarget>,
    val serverSources: List<ServerStreamSource>,
    val pluginProviderGroups: List<PluginProviderGroup>,
    /** The built-in Usenet search, when it is set up and can search this title. */
    val usenetSource: UsenetStreamSource? = null,
    val parentMetaId: String? = null,
    val parentMetaType: String? = type,
    val sourceVersion: StreamSearchSourceConfiguration? = null,
    val configurationChanges: Flow<Unit> = emptyFlow(),
    val isConfigurationCurrent: () -> Boolean = { true },
) {
    val mediaKey = streamSearchMediaKey(type, videoId, season, episode, parentMetaId, parentMetaType)
    val totalTasks: Int
        get() = streamAddons.size + serverSources.size + pluginProviderGroups.sumOf { it.scrapers.size } +
            (if (usenetSource != null) 1 else 0)

    /** Exact source snapshots; cache keys retain only opaque tokens and local server IDs. */
    val sourceConfiguration = StreamSearchSourceConfiguration(
        addonTokens = streamAddons.flatMap { listOfNotNull(it.manifest.streamSearchToken, it.presentationToken) },
        serverIds = serverSources.map { it.addonId },
        serverRevision = serverSources.firstOrNull()?.sourceRevision ?: 0,
        pluginGroups = pluginProviderGroups.map { group ->
            StreamSearchPluginGroupIdentity(
                grouped = group.addonId.startsWith("plugin-repo:"),
                scraperTokens = group.scrapers.map { it.streamSearchToken },
                presentationToken = group.presentationToken,
            )
        },
        usenetToken = usenetSource?.streamSearchToken,
        pluginSettingsToken = if (pluginProviderGroups.isEmpty()) null
            else sourceVersion?.pluginSettingsToken ?: pluginSettingsSearchRevision.current,
    )
}

/**
 * Keeps source searches alive independently of the screens that show them, so the stream screen,
 * the player's sources panel and the next-episode search share one search per title and episode.
 * A search in progress is joined, and a finished one is reused for a short time. Results are
 * memory-only because addon links may expire.
 */
internal object StreamSearchSessions {
    private const val COMPLETED_TTL_MS = 15 * 60 * 1_000L
    private const val MAX_SESSIONS = 12

    private val log = Logger.withTag("StreamSearchSessions")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private val sessions = LinkedHashMap<StreamSearchKey, Session>()
    // Shared across sessions so rapid title/episode changes cannot multiply plugin runtime pressure.
    private val pluginScraperLimiter = PluginScraperLimiter()

    private class Session(
        val totalTasks: Int,
        val authority: StreamSearchAuthority,
        val sourceVersion: StreamSearchSourceConfiguration?,
        val configurationCurrent: () -> Boolean,
    ) {
        val progress = MutableStateFlow(StreamSearchProgress())
        var job: Job? = null
        var completedAtMs: Long? = null
    }

    /**
     * Emits every result of the search for [targets], first the ones that already arrived and
     * then new ones, and completes when the search ends. A new search starts only when none is
     * held for the same request or [forceRefresh] is set.
     */
    fun search(
        owner: OwnedStreamSearch,
        targets: StreamSearchTargets,
        forceRefresh: Boolean,
        allowPluginScrapingDuringPlayback: Boolean = false,
    ): Flow<StreamLoadCompletion> = flow {
        if (!targets.isConfigurationCurrent()) return@flow
        val key = owner.authority.keyFor(targets.mediaKey, targets.sourceConfiguration) ?: return@flow
        val session = acquire(key, owner, targets, forceRefresh, allowPluginScrapingDuringPlayback) ?: return@flow
        emitAll(session.progress.completionsForCollector().takeWhile { owner.authority.isCurrent() && targets.isConfigurationCurrent() })
    }

    /**
     * Releases completed, cached searches when the app is under memory pressure. Active searches
     * remain alive so a playback screen can still join them without restarting source requests.
     */
    fun releaseIdleSessions() {
        scope.launch {
            val retired = mutex.withLock {
                val detached = ArrayList<Session>()
                val iterator = sessions.entries.iterator()
                while (iterator.hasNext()) {
                    val session = iterator.next().value
                    if (session.progress.value.isComplete) {
                        iterator.remove()
                        session.invalidateLocked(detached)
                    }
                }
                detached
            }
            retired.forEach { it.job?.cancel() }
        }
    }

    /** Drops every held search, for example after the source setup or the profile changed. */
    suspend fun clear() {
        val retired = mutex.withLock {
            val detached = ArrayList<Session>()
            sessions.values.forEach { it.invalidateLocked(detached) }
            sessions.clear()
            detached
        }
        retired.forEach { it.job?.cancel() }
    }

    private suspend fun acquire(
        key: StreamSearchKey,
        owner: OwnedStreamSearch,
        targets: StreamSearchTargets,
        forceRefresh: Boolean,
        allowPluginScrapingDuringPlayback: Boolean,
    ): Session? {
        if (!owner.authority.isCurrent() || !targets.isConfigurationCurrent()) return null
        retireStaleSessions()
        if (!owner.authority.isCurrent() || !targets.isConfigurationCurrent()) return null
        var created: Session? = null
        val retired = ArrayList<Session>()
        val selected = mutex.withLock {
            // Source revision checks read immutable local snapshots only, never owner locks.
            if (!targets.isConfigurationCurrent()) return@withLock null
            removeExpiredLocked(retired)
            if (forceRefresh) {
                sessions.remove(key)?.invalidateLocked(retired)
            } else {
                val existing = sessions[key]
                if (existing != null) {
                    if (allowPluginScrapingDuringPlayback) {
                        existing.progress.update { it.copy(allowPluginScrapingDuringPlayback = true) }
                        if (shouldRestartStreamSearchForPlayer(
                                allowPluginScrapingDuringPlayback = true,
                                pluginWorkSkipped = existing.progress.value.pluginWorkSkipped,
                            )
                        ) {
                            sessions.remove(key)?.invalidateLocked(retired)
                        } else {
                            log.d { "Joining current player source search" }
                            return@withLock existing
                        }
                    } else {
                        log.d { "Joining current source search" }
                        return@withLock existing
                    }
                }
            }
            Session(targets.totalTasks, owner.authority, targets.sourceVersion, targets.isConfigurationCurrent).also { session ->
                if (allowPluginScrapingDuringPlayback) {
                    session.progress.update { it.copy(allowPluginScrapingDuringPlayback = true) }
                }
                session.job = scope.launch(start = CoroutineStart.LAZY) {
                    var completedNormally = false
                    try {
                        if (!owner.authority.isCurrent() || !targets.isConfigurationCurrent()) return@launch
                        coroutineScope {
                            val worker = launch {
                                coroutineScope {
                                    launchStreamSearchTasks(
                                        targets = targets,
                                        owner = owner.authority,
                                        cacheCheckCredential = owner.cacheCheckCredential,
                                        forceRefresh = forceRefresh,
                                        pluginScraperLimiter = pluginScraperLimiter,
                                        allowPluginScrapingDuringPlayback = { session.progress.value.allowPluginScrapingDuringPlayback },
                                        awaitPlayerPriority = {
                                            session.progress.first { it.allowPluginScrapingDuringPlayback }
                                        },
                                        skipPlugins = {
                                            mutex.withLock {
                                                val progress = session.progress.value
                                                val skip = shouldSkipPluginScraperSearch(
                                                    playbackActive = PlaybackActivity.isActive,
                                                    allowPluginScrapingDuringPlayback = progress.allowPluginScrapingDuringPlayback,
                                                )
                                                if (skip) {
                                                    session.progress.update { it.copy(pluginWorkSkipped = true) }
                                                }
                                                skip
                                            }
                                        },
                                    ) { completion ->
                                        if (owner.authority.isCurrent() && targets.isConfigurationCurrent()) session.progress.update { it.append(completion) }
                                    }
                                }
                            }
                            val ownerWatch = launch {
                                merge(owner.authority.changes, targets.configurationChanges).collect {
                                    if (!owner.authority.isCurrent() || !targets.isConfigurationCurrent()) worker.cancel()
                                }
                            }
                            try {
                                worker.join()
                                if (worker.isCancelled) throw CancellationException("Stream search owner retired")
                            } finally {
                                ownerWatch.cancel()
                            }
                        }
                        completedNormally = owner.authority.isCurrent() && targets.isConfigurationCurrent()
                    } finally {
                        complete(key, session, completedNormally)
                    }
                }
                sessions[key] = session
                trimLocked(key.authority, targets.sourceVersion, retired)
                created = session
            }
        }
        return withContext(NonCancellable) {
            retired.forEach { it.job?.cancel() }
            if (selected == null) return@withContext null
            if (selected.progress.value.invalidated || !owner.authority.isCurrent() || !targets.isConfigurationCurrent()) {
                retire(key, selected)
                null
            } else {
                created?.job?.start()
                selected
            }
        }
    }

    private suspend fun complete(
        key: StreamSearchKey,
        session: Session,
        completedNormally: Boolean,
    ) = withContext(NonCancellable) {
        // Settle retention before waking terminal collectors: an immediate retry
        // must never join a completed empty or intentionally partial session.
        // Only bounded cache bookkeeping runs here, not any provider work.
        mutex.withLock {
            if (session.progress.value.invalidated || sessions[key] !== session) return@withLock
            val progress = session.progress.value
            val hasResults = progress.completions.any { completion ->
                when (completion) {
                    is StreamLoadCompletion.Addon -> completion.group.streams.isNotEmpty()
                    is StreamLoadCompletion.PluginScraper -> completion.streams.isNotEmpty()
                }
            }
            if (completedNormally && shouldCacheStreamSearchResults(hasResults, progress.pluginWorkSkipped)) {
                session.completedAtMs = epochMs()
            } else {
                sessions.remove(key)
            }
        }
        session.progress.update { it.copy(isComplete = true) }
    }

    private fun removeExpiredLocked(retired: MutableList<Session>) {
        val now = epochMs()
        val iterator = sessions.entries.iterator()
        while (iterator.hasNext()) {
            val session = iterator.next().value
            val completedAt = session.completedAtMs ?: continue
            if (now - completedAt >= COMPLETED_TTL_MS) {
                iterator.remove()
                session.invalidateLocked(retired)
            }
        }
    }

    /** A retired caller must never evict a replacement owner's live search. */
    private suspend fun retireStaleSessions() {
        val candidates = mutex.withLock { sessions.entries.map { it.key to it.value } }
        // Ownership gates may take account/profile locks, never while holding the session mutex.
        candidates.forEach { (key, session) ->
            if (!session.authority.isCurrent() || !session.configurationCurrent()) retire(key, session)
        }
    }

    private suspend fun retire(key: StreamSearchKey, session: Session) {
        val detached = mutex.withLock {
            if (sessions[key] !== session) false else {
                sessions.remove(key)
                session.progress.update { it.invalidate() }
                true
            }
        }
        if (detached) session.job?.cancel()
    }

    private fun trimLocked(requested: StreamSearchAuthorityKey, sourceVersion: StreamSearchSourceConfiguration?, retired: MutableList<Session>) {
        while (sessions.size > MAX_SESSIONS) {
            // A stale admission may have crossed a profile transition while waiting
            // for the mutex. It may discard only its own oldest entry, never another
            // owner's held work. Stale other owners are retired by their own fence.
            val oldest = sessions.entries.firstOrNull { it.key.authority == requested && it.value.sourceVersion == sourceVersion } ?: return
            sessions.remove(oldest.key)
            oldest.value.invalidateLocked(retired)
        }
    }

    /** Fence publication with the map removal; run Job cancellation outside the mutex. */
    private fun Session.invalidateLocked(retired: MutableList<Session>) {
        progress.update { it.invalidate() }
        retired += this
    }
}

/** Queries every addon, server and plugin scraper of [targets] in parallel and reports each result. */
private fun CoroutineScope.launchStreamSearchTasks(
    targets: StreamSearchTargets,
    owner: StreamSearchAuthority,
    cacheCheckCredential: DebridServiceCredential?,
    forceRefresh: Boolean,
    pluginScraperLimiter: PluginScraperLimiter,
    allowPluginScrapingDuringPlayback: () -> Boolean,
    awaitPlayerPriority: suspend () -> Unit,
    skipPlugins: suspend () -> Boolean,
    onCompletion: (StreamLoadCompletion) -> Unit,
) {
    val log = Logger.withTag("StreamSearch")
    targets.streamAddons.forEach { addon ->
        launch {
            if (!owner.isCurrent() || !targets.isConfigurationCurrent()) return@launch
            val url = buildAddonResourceUrl(
                manifestUrl = addon.manifest.transportUrl,
                resource = "stream",
                type = targets.type,
                id = targets.videoId,
            )
            log.d { "Fetching streams from: $url" }
            InAppLogger.info(
                "Streams/AddonFetch",
                "Fetching streams addon=${addon.addonName} addonId=${addon.addonId} url=${InAppLogger.redactUrl(url)}",
            )
            val group = runCatchingUnlessCancelled {
                val payload = fetchAddonResponseText(url = url, forceRefresh = forceRefresh)
                StreamParser.parse(
                    payload = payload,
                    addonName = addon.addonName,
                    addonId = addon.addonId,
                    addonLogo = addon.manifest.logoUrl,
                )
            }.fold(
                onSuccess = { streams ->
                    log.d { "Got ${streams.size} streams from ${addon.addonName}" }
                    InAppLogger.info("Streams/AddonFetch", "Loaded streams addon=${addon.addonName} count=${streams.size}")
                    AddonStreamGroup(addon.addonName, addon.addonId, streams, isLoading = false)
                },
                onFailure = { error ->
                    log.w(error) { "Failed to fetch streams from ${addon.addonName}" }
                    InAppLogger.warn("Streams/AddonFetch", "Failed addon=${addon.addonName} error=${InAppLogger.throwableSummary(error)}")
                    AddonStreamGroup(addon.addonName, addon.addonId, emptyList(), isLoading = false, error = error.message)
                },
            )
            if (!owner.isCurrent() || !targets.isConfigurationCurrent()) return@launch
            val hasPending = LocalDebridAvailabilityService.hasPendingCacheCheckForAccount(
                listOf(group), setOf(group.addonId), cacheCheckCredential,
            )
            emitProgressiveAddonAvailability(
                group = group,
                hasPendingAvailability = hasPending,
                finishAvailability = {
                    if (!owner.isCurrent() || !targets.isConfigurationCurrent()) throw CancellationException("Stream search owner retired")
                    group.withDebridAvailability(cacheCheckCredential)
                },
                emit = onCompletion,
            )
        }
    }

    targets.serverSources.forEach { source ->
        launch {
            if (!owner.isCurrent() || !targets.isConfigurationCurrent()) return@launch
            onCompletion(StreamLoadCompletion.Addon(source.load()))
        }
    }

    targets.usenetSource?.let { source ->
        // Each update replaces the group; it stays loading until every indexer answered.
        launch {
            if (!owner.isCurrent() || !targets.isConfigurationCurrent()) return@launch
            source.search().collect { group -> onCompletion(StreamLoadCompletion.Addon(group)) }
        }
    }

    targets.pluginProviderGroups.forEach { providerGroup ->
        providerGroup.scrapers.forEach { scraper ->
            launch {
                if (!owner.isCurrent() || !targets.isConfigurationCurrent()) return@launch
                fun skippedCompletion() = StreamLoadCompletion.PluginScraper(
                    addonId = providerGroup.addonId,
                    streams = emptyList(),
                    error = null,
                )

                if (skipPlugins()) {
                    onCompletion(skippedCompletion())
                    return@launch
                }

                val completion = runAfterPlaybackIdle(
                    shouldPause = { PlaybackActivity.isActive && !allowPluginScrapingDuringPlayback() },
                    awaitIdle = { PlaybackActivity.awaitIdle() },
                    awaitPriority = awaitPlayerPriority,
                ) {
                    runPluginScraperIfAllowed(
                        shouldSkip = { skipPlugins() },
                        onSkipped = ::skippedCompletion,
                        withSlot = { block -> pluginScraperLimiter.withSlot { block() } },
                        execute = {
                            if (!owner.isCurrent() || !targets.isConfigurationCurrent()) throw CancellationException("Stream search owner retired")
                            InAppLogger.info(
                                "Streams/PluginFetch",
                                "Executing scraper=${scraper.name} provider=${providerGroup.addonName} type=${targets.type} id=${targets.videoId} season=${targets.season ?: -1} episode=${targets.episode ?: -1}",
                            )
                            PluginRepository.executeScraper(
                                scraper = scraper,
                                tmdbId = pluginContentId(
                                    videoId = targets.videoId,
                                    season = targets.season,
                                    episode = targets.episode,
                                ),
                                mediaType = targets.type,
                                season = targets.season,
                                episode = targets.episode,
                            ).fold(
                                onSuccess = { results ->
                                    InAppLogger.info("Streams/PluginFetch", "Scraper loaded scraper=${scraper.name} provider=${providerGroup.addonName} count=${results.size}")
                                    StreamLoadCompletion.PluginScraper(
                                        addonId = providerGroup.addonId,
                                        streams = results.map { result ->
                                            result.toStreamItem(
                                                scraper = scraper,
                                                addonName = providerGroup.addonName,
                                                addonId = providerGroup.addonId,
                                                includeScraperNameInSubtitle = false,
                                            )
                                        },
                                        error = null,
                                    )
                                },
                                onFailure = { error ->
                                    log.w(error) { "Plugin scraper failed: ${scraper.name}" }
                                    InAppLogger.warn("Streams/PluginFetch", "Scraper failed scraper=${scraper.name} provider=${providerGroup.addonName} error=${InAppLogger.throwableSummary(error)}")
                                    StreamLoadCompletion.PluginScraper(
                                        addonId = providerGroup.addonId,
                                        streams = emptyList(),
                                        error = error.message ?: getString(Res.string.streams_failed_to_load_scraper, scraper.name),
                                    )
                                },
                            )
                        },
                    )
                }
                onCompletion(completion)
            }
        }
    }
}

/**
 * Checks which torrents of an installed addon are cached with the debrid service, once per search
 * as on TV, so every screen joining the search gets the checked streams instead of asking again.
 * A failed check leaves the streams unchecked rather than ending the whole search.
 */
private suspend fun AddonStreamGroup.withDebridAvailability(account: DebridServiceCredential?): AddonStreamGroup {
    val eligibleGroupIds = setOf(addonId)
    val checking = LocalDebridAvailabilityService.markCheckingForAccount(listOf(this), eligibleGroupIds, account).firstOrNull() ?: this
    return runCatchingUnlessCancelled {
        LocalDebridAvailabilityService.annotateCachedAvailabilityForAccount(listOf(checking), eligibleGroupIds, account).firstOrNull()
    }.getOrNull() ?: this
}

/** Ends the loading state of sources a dropped search never reported. */
internal fun StreamsUiState.withoutPendingGroups(): StreamsUiState {
    if (groups.none { it.isLoading } && !isAnyLoading) return this
    val settled = groups.map { group -> if (group.isLoading) group.copy(isLoading = false) else group }
    return copy(
        groups = settled,
        isAnyLoading = false,
        emptyStateReason = settled.toEmptyStateReason(anyLoading = false),
    )
}
