package com.nuvio.app.features.library

import com.nuvio.app.core.memory.PlaybackActivity
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import com.nuvio.app.core.i18n.localizedMonthName
import com.nuvio.app.core.time.parseEpisodeReleaseLocalDate
import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watched.WatchedClock
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingEnrichmentCache
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.AddonsUiState
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.hasPendingEnabledManifests
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*

/** Only the Saved title header needs an opaque backing beneath its fading scrim. */

/**
 * Incremental deterministic fingerprint: avoids materializing a second string proportional
 * to the size of the library, and remains stable when section ordering changes.
 */
internal fun libraryReleaseCalendarCacheKey(
    profileId: Int,
    monthKeys: Collection<String>,
    items: List<LibraryItem>,
): String {
    var hash = -3750763034362895579L
    fun append(value: String) {
        value.forEach { character ->
            hash = (hash xor character.code.toLong()) * 1099511628211L
        }
        hash = (hash xor 255L) * 1099511628211L
    }
    fun itemHash(item: LibraryItem): Long {
        var value = -3750763034362895579L
        fun add(part: String) {
            part.forEach { character -> value = (value xor character.code.toLong()) * 1099511628211L }
            value = (value xor 255L) * 1099511628211L
        }
        add(item.type.trim().lowercase())
        add(item.id.trim())
        add(item.releaseInfo.orEmpty())
        add(item.name)
        add(item.banner.orEmpty())
        add(item.poster.orEmpty())
        return value
    }
    val sortedMonths = monthKeys.distinct().sorted()
    append(profileId.toString())
    append(sortedMonths.size.toString())
    sortedMonths.forEach(::append)
    append(items.size.toString())
    // Commutative aggregation preserves order independence without sorting the full library.
    var itemHashSum = 0L
    var itemHashXor = 0L
    items.forEach { item ->
        val fingerprint = itemHash(item)
        itemHashSum += fingerprint
        itemHashXor = itemHashXor xor fingerprint
    }
    append(itemHashSum.toString(16))
    append(itemHashXor.toString(16))
    return "$profileId:${sortedMonths.joinToString(",")}:${items.size}:${hash.toString(16)}"
}

/**
 * Shared glass container for the live release-calendar dialog and Studio preview.
 * Keeping geometry, tint, blur, fallback and surface settings in one place prevents the preview
 * from drifting away from the actual popup.
 */
internal data class LibraryCalendarEvent(
    val key: String,
    val date: LibraryCalendarDate,
    val rawReleaseInfo: String,
    val item: LibraryItem,
    val title: String,
    val subtitle: String? = null,
    val imageUrl: String? = null,
    val sortTitle: String = title,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeThumbnailUrl: String? = null,
    val episodeVideoId: String? = null,
    val blurArtwork: Boolean = false,
)

internal data class LibraryCalendarSelection(
    val month: LibraryCalendarMonth,
    val dateIso: String,
)

internal data class LibraryCalendarDate(
    val year: Int,
    val month: Int,
    val day: Int,
) {
    val iso: String = "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
}

internal data class LibraryCalendarMonth(
    val year: Int,
    val month: Int,
) {
    val key: String = "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}"
    val displayTitle: String = "${localizedMonthName(month)} $year"

    fun previous(): LibraryCalendarMonth =
        if (month == 1) LibraryCalendarMonth(year - 1, 12) else copy(month = month - 1)

    fun next(): LibraryCalendarMonth =
        if (month == 12) LibraryCalendarMonth(year + 1, 1) else copy(month = month + 1)
}

internal fun shouldClearLibraryCalendarWarmingState(
    currentCacheKey: String?,
    requestedCacheKey: String,
    isWarming: Boolean,
    fullWarmInProgress: Boolean,
    otherMonthJobsInProgress: Boolean = false,
): Boolean = currentCacheKey == requestedCacheKey &&
    isWarming &&
    !fullWarmInProgress &&
    !otherMonthJobsInProgress

internal fun shouldUseLibraryReleaseCalendarSnapshot(
    requestedCacheKey: String,
    snapshotCacheKey: String?,
): Boolean = snapshotCacheKey == requestedCacheKey

internal fun shouldApplyLibraryCalendarWarmResult(
    requestedCacheKey: String,
    currentCacheKey: String,
    requestedGeneration: Long,
    currentGeneration: Long,
): Boolean = requestedCacheKey == currentCacheKey && requestedGeneration == currentGeneration

internal data class LibraryReleaseCalendarCacheState(
    val cacheKey: String? = null,
    val events: List<LibraryCalendarEvent> = emptyList(),
    val isWarming: Boolean = false,
    val isReady: Boolean = false,
    val loadedMonthKeys: Set<String> = emptySet(),
    val builtOnIsoDate: String? = null,
    val addonSignature: String? = null,
    val failedSeriesKeys: Set<String> = emptySet(),
)

internal data class LibraryReleaseCalendarPremiereState(
    val profileId: Int? = null,
    val cacheKey: String? = null,
    val events: List<LibraryCalendarEvent> = emptyList(),
    val candidateIds: Set<String> = emptySet(),
    val seriesWithEpisodes: Set<String> = emptySet(),
    val failedSeriesKeys: Set<String> = emptySet(),
    val retryAtEpochMs: Long? = null,
    val retryAttemptCount: Int = 0,
    val builtOnIsoDate: String? = null,
    val addonSignature: String? = null,
    val isWarming: Boolean = false,
)

internal object LibraryReleaseCalendarCache {
    private val retryDelaysMs = longArrayOf(60_000L, 5L * 60_000L, 15L * 60_000L)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(LibraryReleaseCalendarCacheState())
    private val _premiereState = MutableStateFlow(LibraryReleaseCalendarPremiereState())
    val premiereState: StateFlow<LibraryReleaseCalendarPremiereState> = _premiereState.asStateFlow()
    private var premiereJob: Job? = null
    private var premiereJobKey: String? = null
    private val persistenceMutex = Mutex()
    val state: StateFlow<LibraryReleaseCalendarCacheState> = _state.asStateFlow()

    private var lastItems: List<LibraryItem> = emptyList()
    private var lastLibraryItems: List<LibraryItem> = emptyList()
    private var warmGeneration = 0L
    private var warmJob: Job? = null
    private var warmJobKey: String? = null
    private val monthJobs = mutableMapOf<String, Job>()
    private var lastForcedRefreshAtEpochMs = 0L
    private var lastRetryAtEpochMs = 0L
    private val seriesRefetchedAtEpochMs = mutableMapOf<String, Long>()
    private var retryJob: Job? = null
    private var retryAttempt = 0
    private var addonWatcher: Job? = null

    fun cacheKeyFor(items: List<LibraryItem>): String =
        cacheKeyForResolved(resolveTargetItems(items))

    private fun cacheKeyForResolved(items: List<LibraryItem>): String =
        libraryReleaseCalendarCacheKey(
            profileId = ProfileRepository.activeProfileId,
            monthKeys = libraryCalendarWarmMonthKeys(),
            items = items,
        )

    private fun resolveTargetItems(libraryItems: List<LibraryItem>): List<LibraryItem> {
        WatchProgressRepository.ensureLoaded()
        WatchedRepository.ensureLoaded()
        val progress = WatchProgressRepository.uiState.value.entries
        val watched = WatchedRepository.uiState.value.items
        val source = WatchProgressRepository.activeSourceState.value
        val upcomingIds = ContinueWatchingEnrichmentCache
            .getNextUpSnapshot(ProfileRepository.activeProfileId, source)
            .asSequence()
            .filterNot { it.hasAired }
            .mapTo(HashSet()) { it.contentId }
        return libraryReleaseCalendarTargetItems(
            library = libraryItems,
            progress = progress,
            watched = watched,
            nowEpochMs = WatchedClock.nowEpochMs(),
            isDropped = WatchProgressRepository::isDroppedShow,
            upcomingIds = upcomingIds,
            siblings = WatchProgressRepository.showIdSiblings(),
        )
    }

    suspend fun warm(items: List<LibraryItem>) {
        lastLibraryItems = items
        val targets = resolveTargetItems(items)
        if (targets.isEmpty()) {
            lastItems = emptyList()
            warmGeneration += 1
            warmJob?.cancelAndJoin()
            warmJob = null
            warmJobKey = null
            monthJobs.values.toList().forEach { it.cancelAndJoin() }
            monthJobs.clear()
            resetRetry()
            _state.value = LibraryReleaseCalendarCacheState()
            return
        }
        lastItems = targets
        ensureAddonWatcher()
        requestWarm(targets)?.join()
    }

    suspend fun warmPremiereTargets(
        libraryItems: List<LibraryItem>,
        progress: List<com.nuvio.app.features.watchprogress.WatchProgressEntry>,
        watched: List<com.nuvio.app.features.watched.WatchedItem>,
        hiddenIds: Set<String> = emptySet(),
    ) {
        val profileId = ProfileRepository.activeProfileId
        val targets = libraryReleaseCalendarPremiereTargetItems(
            library = libraryItems,
            progress = progress,
            watched = watched,
            isDropped = WatchProgressRepository::isDroppedShow,
            hiddenIds = hiddenIds,
            siblings = WatchProgressRepository.showIdSiblings(),
        )
        if (targets.isEmpty()) {
            premiereJob?.cancelAndJoin()
            premiereJob = null
            premiereJobKey = null
            _premiereState.value = LibraryReleaseCalendarPremiereState(profileId = profileId)
            return
        }

        val targetMonthKeys = libraryCalendarPremiereMonthKeys()
        val cacheKey = libraryReleaseCalendarCacheKey(profileId, targetMonthKeys, targets)
        if (premiereJob?.isActive == true && premiereJobKey == cacheKey) {
            premiereJob?.join()
            return
        }
        premiereJob?.cancelAndJoin()
        premiereJobKey = cacheKey

        val job = scope.launch {
            awaitLibraryAddonsSettled()
            if (profileId != ProfileRepository.activeProfileId) return@launch
            val today = CurrentDateProvider.todayIsoDate()
            val now = WatchedClock.nowEpochMs()
            val signature = currentLibraryAddonSignature(AddonRepository.uiState.value)
            val previous = _premiereState.value.takeIf { it.profileId == profileId }
                ?: LibraryReleaseCalendarPremiereState(profileId = profileId)
            val candidateIds = targets.mapTo(LinkedHashSet()) { it.librarySeriesKey() }
            val retainedEvents = previous.events.filter { it.item.librarySeriesKey() in candidateIds }

            val activeFailedSeriesKeys = previous.failedSeriesKeys.intersect(candidateIds)
            val retryIsDue = activeFailedSeriesKeys.isNotEmpty() &&
                (previous.retryAtEpochMs == null || now >= previous.retryAtEpochMs)
            if (
                previous.cacheKey == cacheKey &&
                previous.builtOnIsoDate == today &&
                previous.addonSignature == signature &&
                !retryIsDue
            ) {
                _premiereState.value = previous.copy(
                    events = retainedEvents,
                    candidateIds = candidateIds,
                    isWarming = false,
                )
                return@launch
            }

            val addonsChanged = previous.addonSignature != null && previous.addonSignature != signature
            val eventsBySeries = retainedEvents.groupBy { it.item.librarySeriesKey() }
            val dueTargets = targets.filter { item ->
                val key = item.librarySeriesKey()
                addonsChanged ||
                    key !in previous.candidateIds ||
                    (key in activeFailedSeriesKeys && retryIsDue) ||
                    needsLibraryPremiereCheck(
                        events = eventsBySeries[key].orEmpty(),
                        hadAnyEpisodes = key in previous.seriesWithEpisodes,
                        nowEpochMs = now,
                    )
            }

            if (dueTargets.isEmpty()) {
                _premiereState.value = LibraryReleaseCalendarPremiereState(
                    profileId = profileId,
                    cacheKey = cacheKey,
                    events = retainedEvents.sortedLibraryCalendarEvents(),
                    candidateIds = candidateIds,
                    seriesWithEpisodes = previous.seriesWithEpisodes.intersect(candidateIds),
                    failedSeriesKeys = activeFailedSeriesKeys,
                    retryAtEpochMs = previous.retryAtEpochMs.takeIf { activeFailedSeriesKeys.isNotEmpty() },
                    retryAttemptCount = previous.retryAttemptCount.takeIf { activeFailedSeriesKeys.isNotEmpty() } ?: 0,
                    builtOnIsoDate = today,
                    addonSignature = signature,
                )
                return@launch
            }

            _premiereState.value = previous.copy(
                profileId = profileId,
                cacheKey = cacheKey,
                events = retainedEvents.sortedLibraryCalendarEvents(),
                candidateIds = candidateIds,
                isWarming = true,
            )
            val dueKeys = dueTargets.mapTo(HashSet()) { it.librarySeriesKey() }
            try {
                val result = buildLibraryReleaseCalendarEvents(
                    items = dueTargets,
                    targetMonthKeys = targetMonthKeys,
                    onlySeriesKeys = dueKeys,
                    bypassMetaCacheFor = { true },
                )
                if (profileId != ProfileRepository.activeProfileId || premiereJobKey != cacheKey) return@launch
                val latest = _premiereState.value
                val mergedEvents = (
                    latest.events.filterNot { it.item.librarySeriesKey() in dueKeys } + result.events
                ).filter { it.item.librarySeriesKey() in candidateIds }.sortedLibraryCalendarEvents()
                val seriesWithEpisodes = (
                    latest.seriesWithEpisodes - dueKeys
                ) + result.events.map { it.item.librarySeriesKey() }
                val failedSeriesKeys = ((latest.failedSeriesKeys - dueKeys) + result.failedSeriesKeys)
                    .intersect(candidateIds)
                val retryAttemptCount = if (failedSeriesKeys.isEmpty()) 0 else previous.retryAttemptCount + 1
                _premiereState.value = LibraryReleaseCalendarPremiereState(
                    profileId = profileId,
                    cacheKey = cacheKey,
                    events = mergedEvents,
                    candidateIds = candidateIds,
                    seriesWithEpisodes = seriesWithEpisodes,
                    failedSeriesKeys = failedSeriesKeys,
                    retryAtEpochMs = if (failedSeriesKeys.isEmpty()) null else {
                        now + libraryPremiereRetryDelayMs(retryAttemptCount)
                    },
                    retryAttemptCount = retryAttemptCount,
                    builtOnIsoDate = today,
                    addonSignature = signature,
                    isWarming = false,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                val latest = _premiereState.value
                val failedSeriesKeys = (latest.failedSeriesKeys + dueKeys).intersect(candidateIds)
                val retryAttemptCount = latest.retryAttemptCount + 1
                _premiereState.value = latest.copy(
                    failedSeriesKeys = failedSeriesKeys,
                    retryAtEpochMs = now + libraryPremiereRetryDelayMs(retryAttemptCount),
                    retryAttemptCount = retryAttemptCount,
                    builtOnIsoDate = today,
                    addonSignature = signature,
                    isWarming = false,
                )
            }
        }
        premiereJob = job
        job.join()
        if (premiereJob === job) {
            premiereJob = null
            premiereJobKey = null
        }
    }


    suspend fun expireAll() {
        val items = lastLibraryItems.takeIf { it.isNotEmpty() } ?: run {
            LibraryRepository.ensureLoaded()
            LibraryRepository.uiState.value.items.also { lastLibraryItems = it }
        }
        if (items.isEmpty()) return
        lastForcedRefreshAtEpochMs = 0L
        lastRetryAtEpochMs = 0L
        seriesRefetchedAtEpochMs.clear()
        forceRefresh(items)
    }

    suspend fun forceRefresh(items: List<LibraryItem>) {
        lastLibraryItems = items
        val targets = resolveTargetItems(items)
        if (targets.isEmpty()) return
        lastItems = targets
        ensureAddonWatcher()
        // A refresh requested during an ordinary warm must run after that warm completes;
        // returning here silently discarded the user's explicit refresh request.
        warmJob?.takeIf { it.isActive }?.join()
        val now = WatchedClock.nowEpochMs()
        if (now - lastForcedRefreshAtEpochMs < LIBRARY_CALENDAR_FORCE_REFRESH_COOLDOWN_MS) return
        lastForcedRefreshAtEpochMs = now
        monthJobs.values.toList().forEach { it.cancel() }
        monthJobs.clear()
        resetRetry()
        val cacheKey = cacheKeyForResolved(targets)
        val generation = ++warmGeneration
        warmJobKey = cacheKey
        val job = scope.launch { runWarm(targets, cacheKey, generation, forceFull = true) }
        warmJob = job
        job.join()
    }

    suspend fun clearAndRebuild() {
        warmGeneration += 1
        warmJob?.cancelAndJoin()
        warmJob = null
        warmJobKey = null
        monthJobs.values.toList().forEach { it.cancelAndJoin() }
        monthJobs.clear()
        premiereJob?.cancelAndJoin()
        premiereJob = null
        premiereJobKey = null
        _premiereState.value = LibraryReleaseCalendarPremiereState()
        resetRetry()
        seriesRefetchedAtEpochMs.clear()
        lastForcedRefreshAtEpochMs = 0L
        lastRetryAtEpochMs = 0L
        _state.value = LibraryReleaseCalendarCacheState()
        withContext(Dispatchers.Default) { LibraryReleaseScheduleStorage.savePayload("") }
        lastLibraryItems.takeIf { it.isNotEmpty() }?.let { libraryItems ->
            val targets = resolveTargetItems(libraryItems)
            lastItems = targets
            targets.takeIf { it.isNotEmpty() }?.let(::requestWarm)
        }
    }

    suspend fun retryFailed(items: List<LibraryItem>) {
        lastLibraryItems = items
        val targets = resolveTargetItems(items)
        if (targets.isEmpty()) return
        lastItems = targets
        val now = WatchedClock.nowEpochMs()
        if (now - lastRetryAtEpochMs < LIBRARY_CALENDAR_RETRY_COOLDOWN_MS) return
        lastRetryAtEpochMs = now
        resetRetry()
        requestWarm(targets)?.join()
    }

    private fun shouldBypassMetaCacheOnForce(
        item: LibraryItem,
        failedSeriesKeys: Set<String>,
        seriesWithUpcomingEpisodes: Set<String>,
        now: Long,
    ): Boolean {
        val key = item.librarySeriesKey()
        if (key in failedSeriesKeys || key in seriesWithUpcomingEpisodes) return true
        val refetchedAt = seriesRefetchedAtEpochMs[key] ?: return true
        return now - refetchedAt >= LIBRARY_CALENDAR_FORCE_REUSE_WINDOW_MS
    }

    fun refreshIfStale() {
        val items = lastItems.takeIf { it.isNotEmpty() } ?: return
        requestWarm(items)
    }

    suspend fun ensureMonth(items: List<LibraryItem>, monthKey: String) {
        lastLibraryItems = items
        val targets = resolveTargetItems(items)
        if (targets.isEmpty()) return
        lastItems = targets
        val cacheKey = cacheKeyForResolved(targets)
        val initial = _state.value
        if (initial.cacheKey != cacheKey) {
            requestWarm(targets)?.join()
        } else {
            warmJob?.takeIf { it.isActive && warmJobKey == cacheKey }?.join()
        }
        val current = _state.value
        if (cacheKeyForResolved(resolveTargetItems(lastLibraryItems)) != cacheKey || current.cacheKey != cacheKey || monthKey in current.loadedMonthKeys) return
        monthJobs[monthKey]?.takeIf { it.isActive }?.let { return it.join() }
        val requestedGeneration = warmGeneration
        val job = scope.launch {
            val initial = _state.value
            if (
                initial.cacheKey != cacheKey ||
                warmGeneration != requestedGeneration ||
                cacheKeyForResolved(resolveTargetItems(lastLibraryItems)) != cacheKey
            ) return@launch
            _state.value = initial.copy(isWarming = true)
            try {
                val result = buildLibraryReleaseCalendarEvents(
                    items = items,
                    targetMonthKeys = setOf(monthKey),
                    onSeriesProgress = { progress ->
                        val latest = _state.value
                        if (
                            latest.cacheKey == cacheKey &&
                            warmGeneration == requestedGeneration &&
                            cacheKeyForResolved(resolveTargetItems(lastLibraryItems)) == cacheKey
                        ) {
                            _state.value = latest.copy(
                                events = mergeLibraryCalendarSeriesProgress(
                                    currentEvents = latest.events,
                                    progress = progress,
                                    targetMonthKeys = setOf(monthKey),
                                ),
                            )
                        }
                    },
                )
                val latest = _state.value
                if (
                    latest.cacheKey == cacheKey &&
                    warmGeneration == requestedGeneration &&
                    cacheKeyForResolved(resolveTargetItems(lastLibraryItems)) == cacheKey
                ) {
                    _state.value = latest.copy(
                        events = (latest.events + result.events).sortedLibraryCalendarEvents(),
                        loadedMonthKeys = if (result.failedSeriesKeys.isEmpty()) {
                            latest.loadedMonthKeys + monthKey
                        } else {
                            latest.loadedMonthKeys
                        },
                    )
                    val snapshot = _state.value
                    persist(snapshot) {
                        _state.value == snapshot &&
                            warmGeneration == requestedGeneration &&
                            cacheKeyForResolved(resolveTargetItems(lastLibraryItems)) == cacheKey
                    }
                }
            } finally {
                val latest = _state.value
                if (
                    shouldClearLibraryCalendarWarmingState(
                        currentCacheKey = latest.cacheKey,
                        requestedCacheKey = cacheKey,
                        isWarming = latest.isWarming,
                        fullWarmInProgress = warmJob?.isActive == true,
                        otherMonthJobsInProgress = monthJobs.any { (activeMonthKey, activeJob) ->
                            activeMonthKey != monthKey && activeJob.isActive
                        },
                    )
                ) {
                    _state.value = latest.copy(isWarming = false)
                }
            }
        }
        monthJobs[monthKey] = job
        job.invokeOnCompletion {
            if (monthJobs[monthKey] === job) monthJobs.remove(monthKey)
        }
        // The cache owns this work. Cancelling a screen-level waiter must not remove the
        // in-flight job from the deduplication map while it continues populating the cache.
        job.join()
    }

    private fun isFresh(state: LibraryReleaseCalendarCacheState, cacheKey: String, signature: String): Boolean =
        state.cacheKey == cacheKey &&
            state.isReady &&
            state.failedSeriesKeys.isEmpty() &&
            state.builtOnIsoDate == CurrentDateProvider.todayIsoDate() &&
            state.addonSignature == signature

    private fun requestWarm(items: List<LibraryItem>): Job? {
        val cacheKey = cacheKeyForResolved(items)
        if (isFresh(_state.value, cacheKey, currentLibraryAddonSignature(AddonRepository.uiState.value))) return null
        warmJob?.takeIf { job -> job.isActive && warmJobKey == cacheKey }?.let { return it }
        warmJob?.cancel()
        monthJobs.values.toList().forEach { it.cancel() }
        monthJobs.clear()
        val generation = ++warmGeneration
        warmJobKey = cacheKey
        return scope.launch { runWarm(items, cacheKey, generation) }.also { warmJob = it }
    }

    private suspend fun runWarm(
        items: List<LibraryItem>,
        cacheKey: String,
        generation: Long,
        forceFull: Boolean = false,
    ) {
        val today = CurrentDateProvider.todayIsoDate()
        val targetMonthKeys = libraryCalendarWarmMonthKeys()
        val inMemory = _state.value.takeIf { it.cacheKey == cacheKey }
        _state.value = LibraryReleaseCalendarCacheState(
            cacheKey = cacheKey,
            events = (inMemory?.events.orEmpty().filter { event -> event.key.startsWith("episode:") } +
                buildLibraryReleaseCalendarFallbackEvents(items)).sortedLibraryCalendarEvents(),
            isWarming = true,
            loadedMonthKeys = inMemory?.loadedMonthKeys.orEmpty(),
            builtOnIsoDate = inMemory?.builtOnIsoDate,
            addonSignature = inMemory?.addonSignature,
            failedSeriesKeys = inMemory?.failedSeriesKeys.orEmpty(),
            isReady = inMemory?.isReady == true,
        )

        try {
            val persisted = if (inMemory == null) {
                withContext(Dispatchers.Default) { LibraryReleaseSchedulePersistence.load(items) }
            } else {
                null
            }
            if (!isCurrentWarm(items, cacheKey, generation)) return
            val matchingPersisted = persisted?.takeIf { restored ->
                shouldUseLibraryReleaseCalendarSnapshot(cacheKey, restored.cacheKey)
            }
            val previousEvents = inMemory?.events ?: matchingPersisted?.events
                ?: buildLibraryReleaseCalendarFallbackEvents(items)
            _state.value = _state.value.copy(
                events = (previousEvents.filter { event -> event.key.startsWith("episode:") } +
                    buildLibraryReleaseCalendarFallbackEvents(items)).sortedLibraryCalendarEvents(),
            )

            awaitLibraryAddonsSettled()
            if (!isCurrentWarm(items, cacheKey, generation)) return
            val signature = currentLibraryAddonSignature(AddonRepository.uiState.value)
            val previousBuild = inMemory?.takeIf { it.isReady }
                ?: matchingPersisted?.let { restored ->
                    LibraryReleaseCalendarCacheState(
                        cacheKey = cacheKey,
                        events = restored.events,
                        isReady = true,
                        loadedMonthKeys = restored.loadedMonthKeys,
                        builtOnIsoDate = restored.savedOnIsoDate,
                        addonSignature = restored.addonSignature,
                        failedSeriesKeys = restored.failedSeriesKeys,
                    )
                }

            if (!forceFull && previousBuild != null && isFresh(previousBuild, cacheKey, signature)) {
                _state.value = previousBuild
                resetRetry()
                return
            }

            val sameBuildContext = !forceFull &&
                previousBuild != null &&
                previousBuild.builtOnIsoDate == today &&
                previousBuild.addonSignature == signature &&
                previousBuild.loadedMonthKeys.containsAll(targetMonthKeys)
            val next = if (sameBuildContext && previousBuild != null) {
                val retried = previousBuild.failedSeriesKeys
                val result = buildLibraryReleaseCalendarEvents(
                    items = items,
                    targetMonthKeys = targetMonthKeys,
                    onlySeriesKeys = retried,
                    onSeriesProgress = { progress ->
                        if (isCurrentWarm(items, cacheKey, generation)) {
                            val latest = _state.value
                            if (latest.cacheKey == cacheKey) {
                                _state.value = latest.copy(
                                    events = mergeLibraryCalendarSeriesProgress(
                                        currentEvents = latest.events,
                                        progress = progress,
                                        targetMonthKeys = targetMonthKeys,
                                    ),
                                )
                            }
                        }
                    },
                )
                val recovered = retried - result.failedSeriesKeys
                previousBuild.copy(
                    events = (previousBuild.events.filterNot { event ->
                        event.key.startsWith("episode:") && event.item.librarySeriesKey() in recovered
                    } + result.events).withoutSupersededFallbacks(targetMonthKeys),
                    failedSeriesKeys = result.failedSeriesKeys,
                )
            } else {
                val addonsChanged =
                    previousBuild?.addonSignature != null && previousBuild.addonSignature != signature
                val now = WatchedClock.nowEpochMs()
                val previouslyFailed = previousBuild?.failedSeriesKeys.orEmpty()
                val seriesWithUpcomingEpisodes = previousEvents
                    .filter { event -> event.key.startsWith("episode:") && event.date.iso >= today }
                    .map { event -> event.item.librarySeriesKey() }
                    .toSet()
                val bypassMetaCacheFor: (LibraryItem) -> Boolean = when {
                    addonsChanged -> { _ -> true }
                    forceFull -> { item ->
                        shouldBypassMetaCacheOnForce(item, previouslyFailed, seriesWithUpcomingEpisodes, now)
                    }
                    else -> { _ -> false }
                }
                val result = buildLibraryReleaseCalendarEvents(
                    items = items,
                    targetMonthKeys = targetMonthKeys,
                    bypassMetaCacheFor = bypassMetaCacheFor,
                    onSeriesProgress = { progress ->
                        if (isCurrentWarm(items, cacheKey, generation)) {
                            val latest = _state.value
                            if (latest.cacheKey == cacheKey) {
                                _state.value = latest.copy(
                                    events = mergeLibraryCalendarSeriesProgress(
                                        currentEvents = latest.events,
                                        progress = progress,
                                        targetMonthKeys = targetMonthKeys,
                                    ),
                                )
                            }
                        }
                    },
                )
                if (forceFull || addonsChanged) {
                    items.filter { item ->
                        item.isLibrarySeries() &&
                            item.librarySeriesKey() !in result.failedSeriesKeys &&
                            bypassMetaCacheFor(item)
                    }.forEach { item -> seriesRefetchedAtEpochMs[item.librarySeriesKey()] = now }
                }
                val preserved = previousEvents.filter { event ->
                    event.key.startsWith("episode:") &&
                        event.item.librarySeriesKey() in result.failedSeriesKeys &&
                        event.date.iso.take(7) in targetMonthKeys
                }
                LibraryReleaseCalendarCacheState(
                    cacheKey = cacheKey,
                    events = (result.events + preserved).sortedLibraryCalendarEvents(),
                    isReady = true,
                    loadedMonthKeys = targetMonthKeys,
                    builtOnIsoDate = today,
                    addonSignature = signature,
                    failedSeriesKeys = result.failedSeriesKeys,
                )
            }

            if (!isCurrentWarm(items, cacheKey, generation)) return
            _state.value = next
            persist(next) {
                isCurrentWarm(items, cacheKey, generation) && _state.value == next
            }
            if (next.failedSeriesKeys.isEmpty()) resetRetry() else scheduleRetry()
        } finally {
            if (
                isCurrentWarm(items, cacheKey, generation) &&
                _state.value.cacheKey == cacheKey &&
                _state.value.isWarming
            ) {
                _state.value = _state.value.copy(isWarming = false)
            }
        }
    }

    private fun isCurrentWarm(
        items: List<LibraryItem>,
        cacheKey: String,
        generation: Long,
    ): Boolean = shouldApplyLibraryCalendarWarmResult(
        requestedCacheKey = cacheKey,
        currentCacheKey = cacheKeyForResolved(resolveTargetItems(lastLibraryItems)),
        requestedGeneration = generation,
        currentGeneration = warmGeneration,
    )

    private suspend fun persist(
        snapshot: LibraryReleaseCalendarCacheState,
        shouldPersist: () -> Boolean = { true },
    ) {
        persistenceMutex.lock()
        try {
            if (!shouldPersist()) return
            withContext(Dispatchers.Default) { LibraryReleaseSchedulePersistence.save(snapshot) }
        } finally {
            persistenceMutex.unlock()
        }
    }

    private fun scheduleRetry() {
        if (retryJob?.isActive == true) return
        val delayMs = retryDelaysMs.getOrNull(retryAttempt) ?: return
        retryAttempt += 1
        retryJob = scope.launch {
            delay(delayMs)
            refreshIfStale()
        }
    }

    private fun resetRetry() {
        retryAttempt = 0
        retryJob?.cancel()
        retryJob = null
    }

    private fun ensureAddonWatcher() {
        if (addonWatcher?.isActive == true) return
        addonWatcher = scope.launch {
            AddonRepository.uiState
                .map { addonState ->
                    if (addonState.addons.hasPendingEnabledManifests()) null else currentLibraryAddonSignature(addonState)
                }
                .distinctUntilChanged()
                .drop(1)
                .collect { signature ->
                    if (signature == null) return@collect
                    if (_state.value.addonSignature != signature) {
                        resetRetry()
                        refreshIfStale()
                    }
                }
        }
    }
}

private fun currentLibraryAddonSignature(state: AddonsUiState): String =
    state.addons
        .enabledAddons()
        .filter { addon -> addon.manifest?.resources?.any { resource -> resource.name == "meta" } == true }
        .map { addon -> addon.manifestUrl }
        .sorted()
        .joinToString(separator = "|")

private suspend fun awaitLibraryAddonsSettled() {
    AddonRepository.initialize()
    withTimeoutOrNull(LIBRARY_CALENDAR_ADDON_SETTLE_TIMEOUT_MS) {
        AddonRepository.uiState.first { state -> !state.addons.hasPendingEnabledManifests() }
    }
}

private const val LIBRARY_CALENDAR_ADDON_SETTLE_TIMEOUT_MS = 15_000L
private const val LIBRARY_CALENDAR_FETCH_CONCURRENCY = 4
private const val LIBRARY_CALENDAR_FORCE_REFRESH_COOLDOWN_MS = 5L * 60_000L
private const val LIBRARY_CALENDAR_RETRY_COOLDOWN_MS = 30_000L

internal fun libraryPremiereRetryDelayMs(attemptCount: Int): Long {
    val exponent = (attemptCount - 1).coerceIn(0, 10)
    val multiplier = 1L shl exponent
    return (LIBRARY_CALENDAR_RETRY_COOLDOWN_MS * multiplier)
        .coerceAtMost(6L * 60L * 60L * 1_000L)
}
private const val LIBRARY_CALENDAR_FORCE_REUSE_WINDOW_MS = 60L * 60_000L

internal fun LibraryItem.librarySeriesKey(): String = "${type.lowercase()}:$id"

internal fun List<LibraryCalendarEvent>.deduplicatedLibraryCalendarEvents(): List<LibraryCalendarEvent> {
    return distinctBy { event ->
        val isAnime = event.item.type.equals("anime", ignoreCase = true) ||
            event.item.mediaCategory.equals("anime", ignoreCase = true)
        val season = event.seasonNumber
        val episode = event.episodeNumber
        if (!isAnime || season == null || episode == null) {
            "event:${event.key}"
        } else {
            val identity = listOf(
                event.item.name.trim().lowercase(),
                season.toString(),
                episode.toString(),
                event.rawReleaseInfo.trim(),
            ).joinToString("|")
            "anime:$identity"
        }
    }
}

internal fun List<LibraryCalendarEvent>.sortedLibraryCalendarEvents(): List<LibraryCalendarEvent> =
    deduplicatedLibraryCalendarEvents()
        .sortedWith(compareBy<LibraryCalendarEvent> { it.date.iso }.thenBy { it.sortTitle.lowercase() })

internal fun List<LibraryCalendarEvent>.withoutSupersededFallbacks(
    targetMonthKeys: Set<String>,
): List<LibraryCalendarEvent> {
    // A series can have an episode in one refreshed month and still need its
    // item-level fallback in another target month. Suppress fallbacks per
    // (series, month), not for the whole series across every target month.
    val seriesMonthsWithEpisodes = filter { it.key.startsWith("episode:") }
        .map { event -> event.item.librarySeriesKey() to event.date.iso.take(7) }
        .filter { (_, monthKey) -> monthKey in targetMonthKeys }
        .toSet()
    return filterNot { event ->
        !event.key.startsWith("episode:") &&
            event.date.iso.take(7) in targetMonthKeys &&
            event.item.isLibrarySeries() &&
            (event.item.librarySeriesKey() to event.date.iso.take(7)) in seriesMonthsWithEpisodes
    }.sortedLibraryCalendarEvents()
}

internal fun refreshLibraryReleaseScheduleIfStale() {
    LibraryReleaseCalendarCache.refreshIfStale()
}

internal suspend fun clearLibraryReleaseScheduleCache() {
    LibraryReleaseCalendarCache.clearAndRebuild()
}

internal suspend fun expireLibraryReleaseSchedule() {
    LibraryReleaseCalendarCache.expireAll()
}

internal suspend fun forceRefreshLibraryReleaseSchedule(items: List<LibraryItem>) {
    LibraryReleaseCalendarCache.forceRefresh(items)
}

private fun libraryCalendarWarmMonthKeys(): Set<String> {
    val currentMonth = initialLibraryCalendarMonth()
    return setOf(
        currentMonth.previous().key,
        currentMonth.key,
        currentMonth.next().key,
    )
}

private fun libraryCalendarPremiereMonthKeys(): Set<String> {
    val currentMonth = initialLibraryCalendarMonth()
    return setOf(
        currentMonth.previous().previous().key,
        currentMonth.previous().key,
        currentMonth.key,
        currentMonth.next().key,
    )
}

private fun needsLibraryPremiereCheck(
    events: List<LibraryCalendarEvent>,
    hadAnyEpisodes: Boolean,
    nowEpochMs: Long,
): Boolean {
    if (events.isEmpty() && !hadAnyEpisodes) return true
    val premiere = events.firstOrNull { it.seasonNumber == 1 && it.episodeNumber == 1 }
        ?: return !hadAnyEpisodes
    val releasedAt = parseEpisodeReleaseEpochMs(premiere.rawReleaseInfo) ?: return true
    return releasedAt > nowEpochMs - (60L * 24L * 60L * 60L * 1_000L)
}

private class LibraryCalendarBuildResult(
    val events: List<LibraryCalendarEvent>,
    val failedSeriesKeys: Set<String>,
)

private suspend fun buildLibraryReleaseCalendarEvents(
    items: List<LibraryItem>,
    targetMonthKeys: Set<String>,
    onlySeriesKeys: Set<String>? = null,
    bypassMetaCacheFor: (LibraryItem) -> Boolean = { false },
    onSeriesProgress: ((LibraryCalendarSeriesProgress) -> Unit)? = null,
): LibraryCalendarBuildResult {
    val fallbackEvents = if (onlySeriesKeys == null) buildLibraryReleaseCalendarFallbackEvents(items) else emptyList()
    val episodes = buildLibraryEpisodeCalendarEvents(
        items = items,
        targetMonthKeys = targetMonthKeys,
        onlySeriesKeys = onlySeriesKeys,
        bypassMetaCacheFor = bypassMetaCacheFor,
        onSeriesProgress = onSeriesProgress,
    )
    return LibraryCalendarBuildResult(
        events = (episodes.events + fallbackEvents).withoutSupersededFallbacks(targetMonthKeys),
        failedSeriesKeys = episodes.failedSeriesKeys,
    )
}

internal fun buildLibraryReleaseCalendarFallbackEvents(items: List<LibraryItem>): List<LibraryCalendarEvent> =
    items
        .asSequence()
        .mapNotNull { item ->
            val rawReleaseInfo = item.releaseInfo?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val date = parseLibraryCalendarDate(rawReleaseInfo) ?: return@mapNotNull null
            LibraryCalendarEvent(
                key = "item:${item.type}:${item.id}:${date.iso}",
                date = date,
                rawReleaseInfo = rawReleaseInfo,
                item = item,
                title = item.name,
                imageUrl = item.banner ?: item.poster,
                sortTitle = item.name,
            )
        }
        .sortedWith(compareBy<LibraryCalendarEvent> { it.date.iso }.thenBy { it.item.name.lowercase() })
        .toList()

private suspend fun buildLibraryEpisodeCalendarEvents(
    items: List<LibraryItem>,
    targetMonthKeys: Set<String>,
    onlySeriesKeys: Set<String>?,
    bypassMetaCacheFor: (LibraryItem) -> Boolean,
    onSeriesProgress: ((LibraryCalendarSeriesProgress) -> Unit)? = null,
): LibraryCalendarBuildResult {
    val seriesItems = items
        .filter(LibraryItem::isLibrarySeries)
        .filter { item -> onlySeriesKeys == null || item.librarySeriesKey() in onlySeriesKeys }
        .distinctBy { item -> item.librarySeriesKey() }
    val events = mutableListOf<LibraryCalendarEvent>()
    val failed = mutableSetOf<String>()

    libraryCalendarSeriesFetchResults(
        items = seriesItems,
        maxConcurrent = LIBRARY_CALENDAR_FETCH_CONCURRENCY,
    ) { item ->
        PlaybackActivity.awaitIdle()
        MetaDetailsRepository.fetch(
            item.type,
            item.id,
            useCache = !bypassMetaCacheFor(item),
        )
    }.collect { (item, fetchResult) ->
        val details = fetchResult.getOrNull()
        if (fetchResult.isFailure || details == null) {
            failed += item.librarySeriesKey()
            onSeriesProgress?.invoke(LibraryCalendarSeriesProgress(item = item, events = null))
            return@collect
        }

        val seriesEvents = details.videos
            .mapNotNull { video -> video.toLibraryCalendarEvent(item) }
            .filter { event -> event.date.iso.take(7) in targetMonthKeys }
        events += seriesEvents
        onSeriesProgress?.invoke(LibraryCalendarSeriesProgress(item = item, events = seriesEvents))
    }

    return LibraryCalendarBuildResult(events = events, failedSeriesKeys = failed)
}

private fun MetaVideo.toLibraryCalendarEvent(item: LibraryItem): LibraryCalendarEvent? {
    val rawReleaseInfo = released?.takeIf { it.isNotBlank() } ?: return null
    val date = parseEpisodeReleaseLocalDate(rawReleaseInfo)
        ?.let(::parseLibraryCalendarDate)
        ?: parseLibraryCalendarDate(rawReleaseInfo)
        ?: return null
    val seasonNumber = season?.takeIf { it > 0 }
    val episodeNumber = episode?.takeIf { it > 0 }
    val episodeLabel = when {
        seasonNumber != null && episodeNumber != null -> "S${seasonNumber}E${episodeNumber}"
        episodeNumber != null -> "E$episodeNumber"
        else -> null
    }
    val subtitle = listOfNotNull(episodeLabel, title.takeIf { it.isNotBlank() })
        .joinToString(" - ")
        .takeIf { it.isNotBlank() }
    return LibraryCalendarEvent(
        key = "episode:${item.type}:${item.id}:${season ?: 0}:${episode ?: id}:${date.iso}",
        date = date,
        rawReleaseInfo = rawReleaseInfo,
        item = item,
        title = item.name,
        subtitle = subtitle,
        imageUrl = thumbnail ?: item.banner ?: item.poster,
        sortTitle = "${item.name} ${season ?: 0} ${episode ?: 0} $title",
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        episodeThumbnailUrl = thumbnail,
        episodeVideoId = id,
    )
}

internal fun LibraryItem.isLibrarySeries(): Boolean =
    type.equals("series", ignoreCase = true) ||
        type.equals("tv", ignoreCase = true) ||
        type.equals("show", ignoreCase = true) ||
        type.equals("tvshow", ignoreCase = true) ||
        type.equals("anime", ignoreCase = true)

internal fun parseLibraryCalendarDate(raw: String?): LibraryCalendarDate? {
    val datePart = raw
        ?.trim()
        ?.substringBefore('T')
        ?.takeIf { it.length == 10 }
        ?: return null
    val parts = datePart.split('-')
    if (parts.size != 3) return null
    val year = parts[0].toIntOrNull()?.takeIf { it in 1000..9999 } ?: return null
    val month = parts[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
    val day = parts[2].toIntOrNull()?.takeIf { it in 1..daysInLibraryCalendarMonth(year, month) } ?: return null
    return LibraryCalendarDate(year, month, day)
}

internal fun initialLibraryCalendarMonth(): LibraryCalendarMonth {
    val today = parseLibraryCalendarDate(CurrentDateProvider.todayIsoDate())
        ?: LibraryCalendarDate(1970, 1, 1)
    return LibraryCalendarMonth(today.year, today.month)
}

private fun defaultLibraryCalendarSelectedDate(
    monthEvents: List<LibraryCalendarEvent>,
    month: LibraryCalendarMonth,
    todayIso: String,
): String? {
    val isCurrentMonth = todayIso.take(7) == month.key
    return monthEvents
        .firstOrNull { event -> !isCurrentMonth || event.date.iso >= todayIso }
        ?.date
        ?.iso
        ?: monthEvents.firstOrNull()?.date?.iso
}

internal fun defaultLibraryCalendarSelection(
    events: List<LibraryCalendarEvent>,
    month: LibraryCalendarMonth,
    todayIso: String,
): LibraryCalendarSelection {
    val monthEvents = events
        .filter { event -> event.date.year == month.year && event.date.month == month.month }
        .sortedWith(compareBy<LibraryCalendarEvent> { it.date.iso }.thenBy { it.sortTitle.lowercase() })
    return LibraryCalendarSelection(
        month = month,
        dateIso = defaultLibraryCalendarSelectedDate(monthEvents, month, todayIso)
            ?: LibraryCalendarDate(month.year, month.month, 1).iso,
    )
}

internal fun displayLibraryCalendarEventDate(date: LibraryCalendarDate): String =
    "${localizedMonthName(date.month)} ${date.day}, ${date.year}"

internal fun libraryCalendarCells(month: LibraryCalendarMonth): List<LibraryCalendarDate?> {
    val firstDayOffset = firstLibraryCalendarWeekdayOffset(month.year, month.month)
    val days = daysInLibraryCalendarMonth(month.year, month.month)
    val cells = MutableList<LibraryCalendarDate?>(firstDayOffset) { null }
    for (day in 1..days) {
        cells += LibraryCalendarDate(month.year, month.month, day)
    }
    while (cells.size < 42) {
        cells += null
    }
    return cells
}

private fun firstLibraryCalendarWeekdayOffset(year: Int, month: Int): Int {
    val epochDay = isoEpochDay(LibraryCalendarDate(year, month, 1).iso)
    val raw = (epochDay + 3L) % 7L
    return if (raw < 0L) (raw + 7L).toInt() else raw.toInt()
}

private fun daysInLibraryCalendarMonth(year: Int, month: Int): Int =
    when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if (isLibraryCalendarLeapYear(year)) 29 else 28
        else -> 30
    }

private fun isLibraryCalendarLeapYear(year: Int): Boolean =
    (year % 4 == 0 && year % 100 != 0) || year % 400 == 0

private fun isoEpochDay(date: String): Long {
    val year = date.substring(0, 4).toLong()
    val month = date.substring(5, 7).toLong()
    val day = date.substring(8, 10).toLong()

    val adjustedYear = year - if (month <= 2L) 1L else 0L
    val era = if (adjustedYear >= 0L) adjustedYear / 400L else (adjustedYear - 399L) / 400L
    val yearOfEra = adjustedYear - era * 400L
    val adjustedMonth = month + if (month > 2L) -3L else 9L
    val dayOfYear = (153L * adjustedMonth + 2L) / 5L + day - 1L
    val dayOfEra = yearOfEra * 365L + yearOfEra / 4L - yearOfEra / 100L + dayOfYear
    return era * 146_097L + dayOfEra - 719_468L
}


internal data class LibraryUpcomingEpisode(
    val key: String,
    val item: LibraryItem,
    val dateIso: String,
    val subtitle: String?,
    val imageUrl: String?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
)

internal suspend fun warmLibraryReleaseSchedule(items: List<LibraryItem>) {
    LibraryReleaseCalendarCache.warm(items)
}

internal fun libraryUpcomingEpisodesFlow(days: Int = 7): Flow<List<LibraryUpcomingEpisode>> =
    LibraryReleaseCalendarCache.state.map { state -> state.events.upcomingEpisodes(days) }

private fun List<LibraryCalendarEvent>.upcomingEpisodes(days: Int): List<LibraryUpcomingEpisode> {
    val today = parseLibraryCalendarDate(CurrentDateProvider.todayIsoDate()) ?: return emptyList()
    val windowIsoDates = (0 until days).map { offset -> libraryCalendarDatePlusDays(today, offset).iso }.toSet()
    return asSequence()
        .filter { event -> event.key.startsWith("episode:") && event.date.iso in windowIsoDates }
        .distinctBy { it.key }
        .sortedWith(compareBy<LibraryCalendarEvent> { it.date.iso }.thenBy { it.sortTitle.lowercase() })
        .map { event ->
            LibraryUpcomingEpisode(
                key = event.key,
                item = event.item,
                dateIso = event.date.iso,
                subtitle = event.subtitle,
                imageUrl = event.imageUrl,
                seasonNumber = event.seasonNumber,
                episodeNumber = event.episodeNumber,
            )
        }
        .toList()
}

@Serializable
private data class StoredLibraryCalendarEvent(
    val key: String,
    val dateIso: String,
    val rawReleaseInfo: String,
    val itemType: String,
    val itemId: String,
    val title: String,
    val subtitle: String? = null,
    val imageUrl: String? = null,
    val sortTitle: String,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeThumbnailUrl: String? = null,
    val episodeVideoId: String? = null,
)

@Serializable
private data class StoredLibraryReleaseSchedule(
    val cacheKey: String,
    val savedOnIsoDate: String,
    val addonSignature: String? = null,
    val failedSeriesKeys: Set<String> = emptySet(),
    val loadedMonthKeys: Set<String> = emptySet(),
    val events: List<StoredLibraryCalendarEvent> = emptyList(),
)

private class RestoredLibraryReleaseSchedule(
    val cacheKey: String,
    val savedOnIsoDate: String,
    val addonSignature: String?,
    val failedSeriesKeys: Set<String>,
    val loadedMonthKeys: Set<String>,
    val events: List<LibraryCalendarEvent>,
)

private object LibraryReleaseSchedulePersistence {
    private val json = Json { ignoreUnknownKeys = true }

    fun save(state: LibraryReleaseCalendarCacheState) {
        val cacheKey = state.cacheKey ?: return
        runCatching {
            val payload = StoredLibraryReleaseSchedule(
                cacheKey = cacheKey,
                savedOnIsoDate = state.builtOnIsoDate ?: CurrentDateProvider.todayIsoDate(),
                addonSignature = state.addonSignature,
                failedSeriesKeys = state.failedSeriesKeys,
                loadedMonthKeys = state.loadedMonthKeys,
                events = state.events.map { event ->
                    StoredLibraryCalendarEvent(
                        key = event.key,
                        dateIso = event.date.iso,
                        rawReleaseInfo = event.rawReleaseInfo,
                        itemType = event.item.type,
                        itemId = event.item.id,
                        title = event.title,
                        subtitle = event.subtitle,
                        imageUrl = event.imageUrl,
                        sortTitle = event.sortTitle,
                        seasonNumber = event.seasonNumber,
                        episodeNumber = event.episodeNumber,
                        episodeThumbnailUrl = event.episodeThumbnailUrl,
                        episodeVideoId = event.episodeVideoId,
                    )
                },
            )
            LibraryReleaseScheduleStorage.savePayload(json.encodeToString(StoredLibraryReleaseSchedule.serializer(), payload))
        }
    }

    fun load(items: List<LibraryItem>): RestoredLibraryReleaseSchedule? {
        val raw = LibraryReleaseScheduleStorage.loadPayload() ?: return null
        val stored = runCatching {
            json.decodeFromString(StoredLibraryReleaseSchedule.serializer(), raw)
        }.getOrNull() ?: return null
        val itemsByKey = items.associateBy { item -> "${item.type.lowercase()}:${item.id}" }
        val events = stored.events.mapNotNull { event ->
            val item = itemsByKey["${event.itemType.lowercase()}:${event.itemId}"] ?: return@mapNotNull null
            val date = parseLibraryCalendarDate(event.dateIso) ?: return@mapNotNull null
            LibraryCalendarEvent(
                key = event.key,
                date = date,
                rawReleaseInfo = event.rawReleaseInfo,
                item = item,
                title = event.title,
                subtitle = event.subtitle,
                imageUrl = event.imageUrl,
                sortTitle = event.sortTitle,
                seasonNumber = event.seasonNumber,
                episodeNumber = event.episodeNumber,
                episodeThumbnailUrl = event.episodeThumbnailUrl
                    ?: event.imageUrl?.takeIf { it != item.banner && it != item.poster },
                episodeVideoId = event.episodeVideoId,
            )
        }
        return RestoredLibraryReleaseSchedule(
            cacheKey = stored.cacheKey,
            savedOnIsoDate = stored.savedOnIsoDate,
            addonSignature = stored.addonSignature,
            failedSeriesKeys = stored.failedSeriesKeys,
            loadedMonthKeys = stored.loadedMonthKeys,
            events = events,
        )
    }
}

private fun libraryCalendarDatePlusDays(date: LibraryCalendarDate, days: Int): LibraryCalendarDate {
    var year = date.year
    var month = date.month
    var day = date.day + days
    while (day > daysInLibraryCalendarMonth(year, month)) {
        day -= daysInLibraryCalendarMonth(year, month)
        if (month == 12) {
            month = 1
            year += 1
        } else {
            month += 1
        }
    }
    return LibraryCalendarDate(year, month, day)
}
