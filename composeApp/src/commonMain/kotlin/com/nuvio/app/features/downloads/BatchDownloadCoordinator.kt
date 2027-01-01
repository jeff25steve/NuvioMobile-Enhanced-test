package com.nuvio.app.features.downloads

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.userId
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileSettingsOwner
import com.nuvio.app.features.debrid.DebridStreamFacts
import com.nuvio.app.features.debrid.DebridStreamMetadata
import com.nuvio.app.features.debrid.DebridStreamPreferences
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.findEmbeddedStreamsForMeta
import com.nuvio.app.features.details.normalizeSeasonNumber
import com.nuvio.app.features.details.seasonSortKey
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamSourceLoader
import com.nuvio.app.features.streams.StreamSourcePrefillSelector
import com.nuvio.app.features.streams.runCatchingUnlessCancelled
import com.nuvio.app.features.watched.releasedEpisodesForSeason
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.buildPlaybackVideoId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore

enum class EpisodePlanStatus {
    AlreadyDownloaded,
    AlreadyInProgress,
    Loading,
    Ready,
    NoSourceFound,
}

data class PlannedEpisodeItem(
    val episode: MetaVideo,
    val status: EpisodePlanStatus,
    val streamCandidate: StreamItem? = null,
    val allAvailableStreams: List<StreamItem> = emptyList(),
    val resolutionLabel: String? = null,
    val sizeBytes: Long? = null,
)

sealed interface BatchDialogStep {
    data object EpisodeSelection : BatchDialogStep
    data class SourceSelection(val seasonIndex: Int) : BatchDialogStep
}

data class PlannedSeasonEpisodes(
    val season: Int,
    val episodes: List<PlannedEpisodeItem> = emptyList(),
    val isPlanning: Boolean = false,
) {
    val readyToDownloadCount: Int
        get() = episodes.count { it.status == EpisodePlanStatus.Ready && it.streamCandidate != null }
}

data class BatchDownloadPlan(
    val meta: MetaDetails,
    val availableSeasons: List<Int> = emptyList(),
    val episodesBySeason: Map<Int, List<MetaVideo>> = emptyMap(),
    val selectedEpisodeKeys: Set<String> = emptySet(),
    val step: BatchDialogStep = BatchDialogStep.EpisodeSelection,
    /** Seasons with a selected episode, whose sources are picked one season per step. */
    val seasonsToSource: List<Int> = availableSeasons,
    /** The season whose episodes the picker currently lists. */
    val visibleSeason: Int = availableSeasons.firstOrNull() ?: 0,
    val seasonPlans: Map<Int, PlannedSeasonEpisodes> = emptyMap(),
    val isSingleTitle: Boolean = false,
    /** Session identity survives immutable plan copies, but not closing and reopening a dialog. */
    internal val planInstance: Any = Any(),
) {
    val totalSelectedCount: Int
        get() = selectedEpisodeKeys.size

    fun isSeasonSelected(season: Int): Boolean =
        episodesBySeason[season].orEmpty().any { it.batchKey(season) in selectedEpisodeKeys }

}

internal fun updateBatchSeasonPlan(
    current: BatchDownloadPlan?,
    expected: BatchDownloadPlan,
    season: Int,
    transform: (PlannedSeasonEpisodes?) -> PlannedSeasonEpisodes?,
): BatchDownloadPlan? {
    if (current == null || current.planInstance !== expected.planInstance || current.meta.id != expected.meta.id) return current
    val previous = current.seasonPlans[season]
    val updated = transform(previous) ?: return current
    if (updated === previous) return current
    return current.copy(seasonPlans = current.seasonPlans + (season to updated))
}

/** Result of [BatchDownloadCoordinator.queuePlan]. */
enum class BatchQueueResult {
    Queued,
    NothingToQueue,
    PlanChanged,
}

fun batchEpisodeKey(season: Int, episode: Int?): String = "${season}_${episode ?: 0}"

fun MetaVideo.batchKey(season: Int): String = batchEpisodeKey(season, episode)

/** Returns the existing non-failed download for this logical episode. */
private fun List<DownloadItem>.downloadFor(logicalKey: String): DownloadItem? =
    firstOrNull { it.logicalContentKey == logicalKey && it.status != DownloadStatus.Failed }

private fun batchEpisodeLogicalKey(metaId: String, episode: MetaVideo, season: Int): String =
    buildLogicalKey(
        parentMetaId = metaId,
        seasonNumber = episode.episode?.let { episode.season ?: season },
        episodeNumber = episode.episode,
    )

private fun findEpisodeDownload(downloads: List<DownloadItem>, metaId: String, episode: MetaVideo, season: Int): DownloadItem? =
    downloads.downloadFor(batchEpisodeLogicalKey(metaId, episode, season))

fun isBatchEpisodeDownloaded(
    currentDownloads: List<DownloadItem>,
    metaId: String,
    episode: MetaVideo,
    season: Int,
): Boolean = findEpisodeDownload(currentDownloads, metaId, episode, season)
    .let { it?.status == DownloadStatus.Completed }

internal fun isBatchEpisodeUnavailable(currentDownloads: List<DownloadItem>, metaId: String, episode: MetaVideo, season: Int): Boolean =
    findEpisodeDownload(currentDownloads, metaId, episode, season) != null

/** Short quality label for a stream, e.g. "1080p" or "WEB-DL"; null when nothing is known. */
internal fun DebridStreamFacts.qualityBadge(): String? =
    resolution.label.takeUnless { it == "Unknown" }
        ?: quality.name.replace("_", "-").takeUnless { it == "UNKNOWN" }

/** The ids needed to load and download one planned episode (or a movie). */
internal data class BatchEpisodeTarget(
    val season: Int?,
    val episode: Int?,
    val streamVideoId: String,
) {
    val isSingleTitle: Boolean get() = episode == null
}

internal fun MetaDetails.batchTargetFor(video: MetaVideo, planSeason: Int): BatchEpisodeTarget {
    val episode = video.episode
        ?: return BatchEpisodeTarget(
            season = null,
            episode = null,
            streamVideoId = video.id.takeIf { it.isNotBlank() } ?: id,
        )
    val season = video.season ?: planSeason
    val streamVideoId = video.id.takeIf { it.isNotBlank() } ?: buildPlaybackVideoId(
        parentMetaId = id,
        seasonNumber = season,
        episodeNumber = episode,
    )
    return BatchEpisodeTarget(season = season, episode = episode, streamVideoId = streamVideoId)
}

/** Local settings revision also revokes a same-index profile selection. No credentials. */
internal class BatchSourcePlanIdentity private constructor(
    private val owner: BatchSourceOwnerStamp,
    private val settingsOwner: ProfileSettingsOwner,
) {
    fun isCurrent(): Boolean {
        val index = ProfileRepository.activeProfileId
        val currentSettingsOwner = ProfileRepository.captureProfileSettingsOwner(index) ?: return false
        if (currentSettingsOwner != settingsOwner) return false
        return owner.matches(
            profileIndex = index,
            profileId = ProfileRepository.state.value.profiles.firstOrNull { it.profileIndex == index }?.id,
            userId = AuthRepository.state.value.userId,
            settingsRevision = currentSettingsOwner.revision,
        )
    }

    companion object {
        fun capture(): BatchSourcePlanIdentity? {
            val index = ProfileRepository.activeProfileId
            val settingsOwner = ProfileRepository.captureProfileSettingsOwner(index) ?: return null
            return BatchSourcePlanIdentity(BatchSourceOwnerStamp(
                profileIndex = index,
                profileId = ProfileRepository.state.value.profiles.firstOrNull { it.profileIndex == index }?.id,
                userId = AuthRepository.state.value.userId,
                settingsRevision = settingsOwner.revision,
            ), settingsOwner).takeIf { it.isCurrent() }
        }
    }
}

/**
 * Plans and queues downloads from the batch download dialog: several episodes of a series,
 * or a single title such as a movie.
 */
object BatchDownloadCoordinator {
    /** How many episodes may look up sources at once, across all seasons of the open plan. */
    private const val SOURCE_LOAD_PARALLELISM = 2
    private const val SOURCE_LOAD_TIMEOUT_MS = 30_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _activePlan = MutableStateFlow<BatchDownloadPlan?>(null)
    val activePlan: StateFlow<BatchDownloadPlan?> = _activePlan.asStateFlow()

    /**
     * Shared by every season's source lookups: each lookup queries every installed addon and
     * debrid service, so a large season must not fan out into hundreds of parallel requests.
     */
    private val sourceLoadPermits = Semaphore(SOURCE_LOAD_PARALLELISM)

    /** Parent of the open plan's source loading; cancelled when the plan closes. */
    private var planJob: Job? = null

    fun openPlan(
        meta: MetaDetails,
        season: Int = 1,
    ) {
        closePlan()
        val planIdentity = BatchSourcePlanIdentity.capture() ?: return
        planJob = SupervisorJob(scope.coroutineContext[Job])

        val isMovie = meta.type.equals("movie", ignoreCase = true)
        val hasEpisodes = meta.videos.any { it.season != null || it.episode != null }
        val isSingleTitle = isMovie || !hasEpisodes || meta.videos.count { it.episode != null } <= 1

        if (isSingleTitle) {
            val singleVideo = meta.videos.firstOrNull { it.episode != null }
                ?: meta.videos.firstOrNull()
                ?: MetaVideo(
                    id = meta.id,
                    title = meta.name,
                    thumbnail = meta.background ?: meta.poster,
                    season = null,
                    episode = null,
                )
            val targetSeason = singleVideo.season ?: season
            _activePlan.value = BatchDownloadPlan(
                meta = meta,
                availableSeasons = listOf(targetSeason),
                episodesBySeason = mapOf(targetSeason to listOf(singleVideo)),
                selectedEpisodeKeys = setOf(batchEpisodeKey(targetSeason, singleVideo.episode)),
                step = BatchDialogStep.SourceSelection(seasonIndex = 0),
                seasonsToSource = listOf(targetSeason),
                visibleSeason = targetSeason,
                isSingleTitle = true,
                planInstance = planIdentity,
            )
            loadSourcesForSeason(targetSeason)
            return
        }

        val allSeasonNumbers = meta.videos
            .mapNotNull { it.season }
            .distinct()
            .sortedBy(::seasonSortKey)
            .ifEmpty { listOf(season) }

        val todayIsoDate = CurrentDateProvider.todayIsoDate()
        val episodesBySeason = allSeasonNumbers.associateWith { s ->
            meta.releasedEpisodesForSeason(s, todayIsoDate)
                .filter { it.episode != null }
                .distinctBy { Pair(normalizeSeasonNumber(it.season), it.episode) }
                .sortedBy { it.episode }
        }

        _activePlan.value = BatchDownloadPlan(
            meta = meta,
            availableSeasons = allSeasonNumbers,
            episodesBySeason = episodesBySeason,
            seasonsToSource = allSeasonNumbers,
            visibleSeason = if (season in allSeasonNumbers) season else allSeasonNumbers.first(),
            planInstance = planIdentity,
        )
    }

    fun showSeason(season: Int) {
        _activePlan.update { it?.copy(visibleSeason = season) }
    }

    fun toggleEpisodeSelection(season: Int, episodeNumber: Int) {
        val key = batchEpisodeKey(season, episodeNumber)
        _activePlan.update { current ->
            current?.copy(
                selectedEpisodeKeys = if (key in current.selectedEpisodeKeys) {
                    current.selectedEpisodeKeys - key
                } else {
                    current.selectedEpisodeKeys + key
                },
            )
        }
    }

    fun selectAllForSeason(season: Int) {
        updateSeasonSelection(season) { _, isUnavailable -> !isUnavailable }
    }

    fun selectUnwatchedForSeason(
        season: Int,
        isEpisodeWatched: (MetaVideo) -> Boolean,
    ) {
        updateSeasonSelection(season) { episode, isUnavailable ->
            !isUnavailable && !isEpisodeWatched(episode)
        }
    }

    fun deselectAllForSeason(season: Int) {
        updateSeasonSelection(season) { _, _ -> false }
    }

    /** Sets each episode of [season] selected or not according to [shouldSelect]. */
    private fun updateSeasonSelection(
        season: Int,
        shouldSelect: (episode: MetaVideo, isUnavailable: Boolean) -> Boolean,
    ) {
        DownloadsRepository.ensureLoaded()
        val currentDownloads = DownloadsRepository.uiState.value.items
        _activePlan.update { current ->
            if (current == null) return@update null
            val keys = current.selectedEpisodeKeys.toMutableSet()
            val episodes = current.episodesBySeason[season].orEmpty()
            val statuses = batchDownloadStatuses(
                currentDownloads,
                episodes.filter { it.episode != null }.mapTo(mutableSetOf()) {
                    batchEpisodeLogicalKey(current.meta.id, it, season)
                },
                parentMetaType = current.meta.type,
                parentMetaId = current.meta.id,
            )
            for (episode in episodes) {
                val key = batchEpisodeKey(season, episode.episode ?: continue)
                val unavailable = batchEpisodeLogicalKey(current.meta.id, episode, season) in statuses
                if (shouldSelect(episode, unavailable)) keys += key else keys -= key
            }
            current.copy(selectedEpisodeKeys = keys)
        }
    }

    fun continueToSourceSelection() {
        val plan = _activePlan.value ?: return
        val seasonsToSource = plan.availableSeasons.filter(plan::isSeasonSelected)
        if (seasonsToSource.isEmpty()) return

        _activePlan.update {
            it?.copy(
                seasonsToSource = seasonsToSource,
                step = BatchDialogStep.SourceSelection(seasonIndex = 0),
            )
        }
        loadSourcesForSeason(seasonsToSource.first())
    }

    private fun loadSourcesForSeason(season: Int, expected: BatchDownloadPlan? = null) {
        val plan = _activePlan.value ?: return
        if (expected != null && plan.planInstance !== expected.planInstance) return
        val parentJob = planJob ?: return
        val owner = plan.planInstance as? BatchSourcePlanIdentity ?: return
        if (!owner.isCurrent()) {
            if (_activePlan.value?.planInstance === plan.planInstance) closePlan()
            return
        }
        val existingPlan = plan.seasonPlans[season]
        if (existingPlan?.isPlanning == true) return

        DownloadsRepository.ensureLoaded()
        val currentDownloads = DownloadsRepository.uiState.value.items
        val previousItems = existingPlan?.episodes.orEmpty().associateBy { it.episode }
        val initialItems = buildInitialPlannedItems(plan, season, currentDownloads, previousItems)
        if (initialItems.isEmpty()) return
        val episodesToLoad = initialItems.filter { it.status == EpisodePlanStatus.Loading }.map { it.episode }
        updateSeasonPlan(plan, season) {
            PlannedSeasonEpisodes(season = season, episodes = initialItems, isPlanning = episodesToLoad.isNotEmpty())
        }
        if (episodesToLoad.isEmpty()) return

        launchSourceLoading(plan, parentJob, owner, season, episodesToLoad)
    }

    private fun buildInitialPlannedItems(
        plan: BatchDownloadPlan,
        season: Int,
        currentDownloads: List<DownloadItem>,
        previousItems: Map<MetaVideo, PlannedEpisodeItem>,
    ): List<PlannedEpisodeItem> {
        val episodes = plan.episodesBySeason[season].orEmpty().filter { episode ->
            plan.isSingleTitle || episode.batchKey(season) in plan.selectedEpisodeKeys
        }
        val statuses = batchDownloadStatuses(
            currentDownloads,
            episodes.mapTo(mutableSetOf()) { batchEpisodeLogicalKey(plan.meta.id, it, season) },
            parentMetaType = plan.meta.type,
            parentMetaId = plan.meta.id,
        )
        return episodes.map { episode ->
            val status = statuses[batchEpisodeLogicalKey(plan.meta.id, episode, season)]
            val previous = previousItems[episode]
            when {
                status == DownloadStatus.Completed -> PlannedEpisodeItem(episode, EpisodePlanStatus.AlreadyDownloaded)
                status != null -> PlannedEpisodeItem(episode, EpisodePlanStatus.AlreadyInProgress)
                previous != null -> previous
                else -> PlannedEpisodeItem(episode, EpisodePlanStatus.Loading)
            }
        }
    }

    private fun launchSourceLoading(
        plan: BatchDownloadPlan,
        parentJob: Job,
        owner: BatchSourcePlanIdentity,
        season: Int,
        episodesToLoad: List<MetaVideo>,
    ) {
        scope.launch(parentJob) {
            val preferredResolution = DownloadsSettingsRepository.preferredResolution.value
            val isCurrent = {
                parentJob.isActive && _activePlan.value?.planInstance === plan.planInstance && owner.isCurrent()
            }
            forEachBoundedBatchSource(
                episodesToLoad,
                SOURCE_LOAD_PARALLELISM,
                sourceLoadPermits,
                Dispatchers.Default,
                isCurrent,
            ) { episode ->
                try {
                    val target = plan.meta.batchTargetFor(episode, season)
                    val streams = runCatchingUnlessCancelled {
                        val embeddedStreams = findEmbeddedStreamsForMeta(plan.meta, target.streamVideoId)
                        if (!isCurrent()) emptyList() else StreamSourceLoader.loadStreams(
                            type = plan.meta.type,
                            videoId = target.streamVideoId,
                            season = target.season,
                            episode = target.episode,
                            embeddedStreams = embeddedStreams,
                            timeoutMs = SOURCE_LOAD_TIMEOUT_MS,
                        )
                    }.getOrElse { emptyList() }
                    if (!isCurrent()) return@forEachBoundedBatchSource
                    val selection = StreamSourcePrefillSelector.selectForBatch(streams, preferredResolution)

                    if (isCurrent()) updateEpisode(plan, season, episode) { item ->
                        if (item.status == EpisodePlanStatus.AlreadyDownloaded) item
                        else if (selection == null) {
                            item.copy(allAvailableStreams = streams, status = EpisodePlanStatus.NoSourceFound)
                        } else {
                            item.withSelectedStream(selection.stream, selection.facts, selection.sizeBytes)
                                .copy(allAvailableStreams = streams)
                        }
                    }
                } finally {
                    if (isCurrent()) updateEpisode(plan, season, episode) { item ->
                        if (item.status == EpisodePlanStatus.Loading) item.copy(status = EpisodePlanStatus.NoSourceFound) else item
                    }
                }
            }
            if (!isCurrent()) {
                if (_activePlan.value?.planInstance === plan.planInstance && !owner.isCurrent()) closePlan()
                return@launch
            }
            updateSeasonPlan(plan, season) { it?.copy(isPlanning = false) }
            // Re-run only the same open plan to include episodes selected during loading.
            loadSourcesForSeason(season, expected = plan)
        }
    }

    fun overrideEpisodeStream(season: Int, episode: MetaVideo, stream: StreamItem) {
        val plan = _activePlan.value ?: return
        val facts = DebridStreamMetadata.facts(stream, DebridStreamPreferences())
        updateEpisode(plan, season, episode) {
            it.withSelectedStream(stream, facts, StreamSourcePrefillSelector.sizeBytes(stream))
        }
    }

    private fun PlannedEpisodeItem.withSelectedStream(stream: StreamItem, facts: DebridStreamFacts, sizeBytes: Long? = null) = copy(
        streamCandidate = stream,
        resolutionLabel = facts.qualityBadge(),
        sizeBytes = sizeBytes ?: StreamSourcePrefillSelector.sizeBytes(stream),
        status = EpisodePlanStatus.Ready,
    )

    /**
     * Updates a season only for the same open plan, including when a dialog is reopened
     * for the very same title before cancelled source callbacks have unwound.
     */
    private fun updateSeasonPlan(
        expected: BatchDownloadPlan,
        season: Int,
        transform: (PlannedSeasonEpisodes?) -> PlannedSeasonEpisodes?,
    ) {
        _activePlan.update { current -> updateBatchSeasonPlan(current, expected, season, transform) }
    }

    private fun updateEpisode(
        expected: BatchDownloadPlan,
        season: Int,
        episode: MetaVideo,
        transform: (PlannedEpisodeItem) -> PlannedEpisodeItem,
    ) {
        updateSeasonPlan(expected, season) { seasonPlan ->
            seasonPlan?.let {
                val episodes = updateBatchMatchingItems(it.episodes, { item -> item.episode == episode }, transform)
                if (episodes === it.episodes) it else it.copy(episodes = episodes)
            }
        }
    }

    fun goToSeasonIndex(index: Int) {
        val plan = _activePlan.value ?: return
        if (index !in plan.seasonsToSource.indices) return
        val season = plan.seasonsToSource[index]
        _activePlan.update { it?.copy(step = BatchDialogStep.SourceSelection(seasonIndex = index)) }
        loadSourcesForSeason(season)
    }

    fun goToEpisodeSelection() {
        _activePlan.update { it?.copy(step = BatchDialogStep.EpisodeSelection) }
    }

    /** A retired visible plan is not allowed to hand its sources to a replacement owner. */
    internal fun isPlanOwnerCurrent(plan: BatchDownloadPlan): Boolean =
        (plan.planInstance as? BatchSourcePlanIdentity)?.isCurrent() == true

    private fun admittedQueueOwner(plan: BatchDownloadPlan): BatchSourcePlanIdentity? {
        if (_activePlan.value?.planInstance !== plan.planInstance) return null
        val owner = plan.planInstance as? BatchSourcePlanIdentity
        if (owner?.isCurrent() == true) return owner
        closePlan()
        return null
    }

    /** Claims only the rendered immutable plan and its still-current ready owner. */
    fun queuePlan(expected: BatchDownloadPlan? = _activePlan.value): BatchQueueResult {
        val plan = expected ?: return BatchQueueResult.NothingToQueue
        val owner = admittedQueueOwner(plan) ?: return BatchQueueResult.PlanChanged
        val itemsToQueue = plan.seasonsToSource
            .flatMap { season ->
                plan.seasonPlans[season]?.episodes.orEmpty().mapNotNull { item ->
                    val key = item.episode.batchKey(season)
                    if (!plan.isSingleTitle && key !in plan.selectedEpisodeKeys) return@mapNotNull null
                    item.streamCandidate?.let { stream -> BatchQueueItem(season, item.episode, stream) }
                }
            }
            .sortedWith(compareBy({ it.episode.season ?: 0 }, { it.episode.episode ?: 0 }))

        val claimedJob = planJob
        if (admittedQueueOwner(plan) == null ||
            _activePlan.value !== plan || !_activePlan.compareAndSet(plan, null)
        ) return BatchQueueResult.PlanChanged
        claimedJob?.cancel()
        if (planJob === claimedJob) planJob = null
        if (!owner.isCurrent()) return BatchQueueResult.PlanChanged
        if (itemsToQueue.isEmpty()) return BatchQueueResult.NothingToQueue

        return if (BatchDownloadQueuer.queue(plan.meta, itemsToQueue, owner)) {
            BatchQueueResult.Queued
        } else BatchQueueResult.PlanChanged
    }

    fun closePlan() {
        planJob?.cancel()
        planJob = null
        _activePlan.value = null
    }

    fun clearLocalState() {
        closePlan()
        BatchDownloadQueuer.clearLocalState()
    }
}
