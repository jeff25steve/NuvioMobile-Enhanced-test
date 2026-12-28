package com.nuvio.app.features.details

import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watched.normalizeWatchedMarkedAtEpochMs
import com.nuvio.app.features.watched.watchedItemKey
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watching.domain.WatchingCompletedEpisode
import com.nuvio.app.features.watching.domain.WatchingContentRef
import com.nuvio.app.features.watching.domain.WatchingProgressRecord
import com.nuvio.app.features.watching.domain.WatchingReleasedEpisode
import com.nuvio.app.features.watching.domain.WatchingSeriesPrimaryAction
import com.nuvio.app.features.watching.domain.WatchingWatchedRecord
import com.nuvio.app.features.watching.domain.buildPlaybackVideoId
import com.nuvio.app.features.watching.domain.decideSeriesPrimaryAction
import com.nuvio.app.features.watching.domain.isReleasedBy
import com.nuvio.app.features.watching.domain.latestCompletedSeriesEpisode
import com.nuvio.app.features.watching.domain.playLabel
import com.nuvio.app.features.watching.domain.resumeBeforeEpisodeLookup
import com.nuvio.app.features.watching.domain.resumeLabel
import com.nuvio.app.features.watching.domain.shouldSurfaceNextEpisode
import com.nuvio.app.features.watching.domain.upNextLabel

internal fun MetaDetails.sortedPlayableEpisodes(): List<MetaVideo> =
    videos
        .filter { it.season != null || it.episode != null }
        .sortedWith(metaVideoSeasonEpisodeComparator)

internal fun List<MetaVideo>.filterUnavailableFutureSeasons(
    todayIsoDate: String,
): List<MetaVideo> {
    val unavailableSeasons = groupBy { episode -> normalizeSeasonNumber(episode.season) }
        .filter { (seasonNumber, episodes) ->
            if (seasonNumber <= 0) return@filter false
            val firstNumber = episodes.minOfOrNull { it.episode ?: Int.MAX_VALUE }
                ?: return@filter false
            // Providers can describe one logical premiere with several playback
            // variants. One unavailable row must not hide an eligible variant.
            episodes.none { episode ->
                (episode.episode ?: Int.MAX_VALUE) == firstNumber && episode.isReleasedBy(todayIsoDate)
            }
        }
        .keys

    return if (unavailableSeasons.isEmpty()) {
        this
    } else {
        filter { episode -> normalizeSeasonNumber(episode.season) !in unavailableSeasons }
    }
}

internal fun MetaDetails.firstPlayableEpisode(): MetaVideo? =
    sortedPlayableEpisodes().firstOrNull()

internal fun MetaDetails.firstReleasedPlayableEpisode(todayIsoDate: String): MetaVideo? =
    sortedPlayableEpisodes().firstOrNull { video ->
        video.isReleasedBy(todayIsoDate)
    }

internal fun MetaDetails.nextReleasedEpisodeAfter(
    completedEntry: WatchProgressEntry,
    todayIsoDate: String,
): MetaVideo? =
    nextReleasedEpisodeAfter(
        seasonNumber = completedEntry.seasonNumber,
        episodeNumber = completedEntry.episodeNumber,
        todayIsoDate = todayIsoDate,
    )

internal fun MetaDetails.nextReleasedEpisodeAfter(
    seasonNumber: Int?,
    episodeNumber: Int?,
    todayIsoDate: String,
): MetaVideo? {
    return nextReleasedEpisodeAfter(
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        todayIsoDate = todayIsoDate,
        showUnairedNextUp = false,
    )
}

internal fun MetaDetails.nextReleasedEpisodeAfter(
    seasonNumber: Int?,
    episodeNumber: Int?,
    todayIsoDate: String,
    showUnairedNextUp: Boolean,
): MetaVideo? {
    val sortedEpisodes = sortedPlayableEpisodes()
    val content = WatchingContentRef(type = type, id = id)
    fun playbackId(episode: MetaVideo): String =
        buildPlaybackVideoId(content, episode.season, episode.episode, episode.id)

    val watchedVideoId = buildPlaybackVideoId(content, seasonNumber, episodeNumber)
    var watchedIndex = sortedEpisodes.indexOfFirst { playbackId(it) == watchedVideoId }

    // Fallback: if the seed wasn't found by season+episode (anime with absolute
    // numbering on Trakt vs multi-season on addon), try global index matching.
    if (watchedIndex < 0 && seasonNumber != null && episodeNumber != null) {
        val mainEpisodes = sortedEpisodes
            .filter { episode -> normalizeSeasonNumber(episode.season) > 0 }
            .distinctBy(::playbackId)
        val addonSeasons = mainEpisodes.mapTo(mutableSetOf()) { episode ->
            normalizeSeasonNumber(episode.season)
        }
        if (seasonNumber == 1 && addonSeasons.size > 1 && episodeNumber > 0) {
            val globalIndex = episodeNumber - 1
            if (globalIndex in mainEpisodes.indices) {
                watchedIndex = sortedEpisodes.indexOf(mainEpisodes[globalIndex])
            }
        }
    }

    if (watchedIndex < 0) return null

    val watchedEpisode = sortedEpisodes[watchedIndex]
    val watchedEpisodeSeason = watchedEpisode.season
    val resolvedWatchedVideoId = playbackId(watchedEpisode)
    val candidates = sortedEpisodes
        .drop(watchedIndex + 1)
        .filter { episode ->
            playbackId(episode) != resolvedWatchedVideoId && shouldSurfaceNextEpisode(
                watchedSeasonNumber = watchedEpisodeSeason,
                candidateSeasonNumber = episode.season,
                todayIsoDate = todayIsoDate,
                releasedDate = episode.released,
                showUnairedNextUp = showUnairedNextUp,
                available = episode.available,
            )
        }
    return candidates.firstOrNull { normalizeSeasonNumber(it.season) > 0 }
}

internal data class SeriesPrimaryAction(
    val label: String,
    val videoId: String,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val episodeTitle: String?,
    val episodeThumbnail: String?,
    val resumePositionMs: Long?,
    /** Restarting a finished series; Continue Watching ignores these instead of offering them. */
    val isWatchAgain: Boolean = false,
)

internal fun MetaDetails.seriesPrimaryAction(
    entries: List<WatchProgressEntry>,
    watchedItems: List<WatchedItem>,
    todayIsoDate: String,
    preferFurthestEpisode: Boolean = true,
    showUnairedNextUp: Boolean = false,
    watchedKeys: Set<String> = emptySet(),
    allowRewatch: Boolean = false,
    rewatchSeasonNumber: Int? = null,
    rewatchEpisodeNumber: Int? = null,
    rewatchMarkedAtEpochMs: Long = 0L,
): SeriesPrimaryAction? {
    val content = WatchingContentRef(type = type, id = id)
    return seriesPrimaryAction(
        content = content,
        entries = entries,
        watchedItems = watchedItems.filter { it.type.equals(type, ignoreCase = true) && it.id.equals(id, ignoreCase = true) },
        watchedKeys = watchedKeys,
        todayIsoDate = todayIsoDate,
        preferFurthestEpisode = preferFurthestEpisode,
        showUnairedNextUp = showUnairedNextUp,
        allowRewatch = allowRewatch,
        rewatchSeasonNumber = rewatchSeasonNumber,
        rewatchEpisodeNumber = rewatchEpisodeNumber,
        rewatchMarkedAtEpochMs = rewatchMarkedAtEpochMs,
    )
}

internal fun MetaDetails.seriesPrimaryAction(
    content: WatchingContentRef,
    entries: List<WatchProgressEntry>,
    watchedItems: List<WatchedItem>,
    todayIsoDate: String,
    preferFurthestEpisode: Boolean = true,
    showUnairedNextUp: Boolean = false,
    allowRewatch: Boolean = false,
    rewatchSeasonNumber: Int? = null,
    rewatchEpisodeNumber: Int? = null,
    rewatchMarkedAtEpochMs: Long = 0L,
    watchedKeys: Set<String> = emptySet(),
): SeriesPrimaryAction? {
    // Resume and rewatch accept trimmed series IDs and type aliases. Exclusions
    // use the original ID and case-insensitive type, even for an aliased catalogue.
    val contentId = content.id.trim()
    val excludedSeasons = hashSetOf<Int>()
    val progress = entries.mapNotNull { entry ->
        if (entry.parentMetaId.trim() != contentId) return@mapNotNull null
        if (entry.parentMetaId == content.id && entry.parentMetaType.equals(content.type, ignoreCase = true)) {
            excludedSeasons.addAll(entry.excludedNextUpSeasons)
        }
        entry.toDomainProgressRecord()
    }
    val watched = watchedItems.mapNotNullTo(mutableListOf()) { item ->
        if (item.id.trim() == contentId) item.toDomainWatchedRecord() else null
    }
    if (rewatchSeasonNumber == null || rewatchEpisodeNumber == null) {
        resumeBeforeEpisodeLookup(content, progress, watched)?.let { return it.toLegacySeriesPrimaryAction() }
    }

    val existingKeys = if (watchedKeys.isEmpty()) null else watchedItems.mapTo(hashSetOf()) {
        watchedItemKey(it.type, it.id, it.season, it.episode)
    }
    // Even excluded seasons contribute watched markers. Collect them in catalogue
    // order while preparing the eligible episodes for the full decision.
    val episodes = videos.mapNotNull { video ->
        val season = video.season
        val episode = video.episode
        if (existingKeys != null && season != null && episode != null &&
            watchedItemKey(type, id, season, episode) !in existingKeys &&
            WatchingState.isEpisodeWatched(watchedKeys, type, id, video)
        ) {
            watched += WatchingWatchedRecord(content, season, episode, markedAtEpochMs = 0L)
        }
        if (season in excludedSeasons) null else video.toDomainReleasedEpisode()
    }
    return decideSeriesPrimaryAction(
        content = content,
        episodes = episodes,
        progressRecords = progress,
        watchedRecords = watched,
        todayIsoDate = todayIsoDate,
        preferFurthestEpisode = preferFurthestEpisode,
        showUnairedNextUp = showUnairedNextUp,
        defaultVideoId = defaultVideoId,
        allowRewatch = allowRewatch,
        rewatchSeasonNumber = rewatchSeasonNumber,
        rewatchEpisodeNumber = rewatchEpisodeNumber,
        rewatchMarkedAtEpochMs = rewatchMarkedAtEpochMs,
    )?.toLegacySeriesPrimaryAction()
}

internal fun MetaVideo.playLabel(): String =
    playLabel(seasonNumber = season, episodeNumber = episode)

/**
 * What the primary button says for a title that is not a series with a chosen episode.
 *
 * A watched film kept an ordinary Play label, so nothing on the screen told the user it had been
 * seen already and the button could not be told apart from a first viewing. It now offers the film
 * again. Unfinished progress still wins, because continuing is what the user wants then.
 */
internal fun movieLikePlayLabel(
    hasUnfinishedProgress: Boolean,
    isWatched: Boolean,
    resumeLabel: String,
    watchAgainLabel: String,
    playLabel: String,
): String = when {
    hasUnfinishedProgress -> resumeLabel
    isWatched -> watchAgainLabel
    else -> playLabel
}

internal fun MetaVideo.upNextLabel(): String =
    upNextLabel(seasonNumber = season, episodeNumber = episode)

internal fun WatchProgressEntry.resumeLabel(): String =
    resumeLabel(seasonNumber = seasonNumber, episodeNumber = episodeNumber)

internal fun MetaVideo.isReleasedBy(todayIsoDate: String): Boolean =
    isReleasedBy(
        todayIsoDate = todayIsoDate,
        releasedDate = released,
        available = available,
    )

internal data class CompletedSeriesEpisode(
    val seasonNumber: Int,
    val episodeNumber: Int,
    val markedAtEpochMs: Long,
)

internal fun latestCompletedSeriesEpisode(
    parentMetaId: String,
    parentMetaType: String,
    progressEntries: List<WatchProgressEntry>,
    watchedItems: List<WatchedItem>,
): CompletedSeriesEpisode? =
    latestCompletedSeriesEpisode(
        content = WatchingContentRef(type = parentMetaType, id = parentMetaId),
        progressRecords = progressEntries.map(WatchProgressEntry::toDomainProgressRecord),
        watchedRecords = watchedItems.map(WatchedItem::toDomainWatchedRecord),
    )?.toLegacyCompletedEpisode()

private fun MetaVideo.toDomainReleasedEpisode(): WatchingReleasedEpisode =
    WatchingReleasedEpisode(
        videoId = id,
        seasonNumber = season,
        episodeNumber = episode,
        title = title,
        thumbnail = thumbnail,
        releasedDate = released,
        available = available,
    )

private fun WatchProgressEntry.toDomainProgressRecord(): WatchingProgressRecord =
    WatchingProgressRecord(
        content = WatchingContentRef(type = parentMetaType, id = parentMetaId),
        videoId = videoId,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        lastUpdatedEpochMs = lastUpdatedEpochMs,
        lastPositionMs = lastPositionMs,
        isCompleted = isCompleted,
        episodeTitle = episodeTitle,
        episodeThumbnail = episodeThumbnail,
    )

private fun WatchedItem.toDomainWatchedRecord(): WatchingWatchedRecord =
    WatchingWatchedRecord(
        content = WatchingContentRef(type = type, id = id),
        seasonNumber = season,
        episodeNumber = episode,
        markedAtEpochMs = normalizeWatchedMarkedAtEpochMs(markedAtEpochMs),
    )

private fun WatchingSeriesPrimaryAction.toLegacySeriesPrimaryAction(): SeriesPrimaryAction =
    SeriesPrimaryAction(
        label = label,
        videoId = videoId,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        episodeTitle = episodeTitle,
        episodeThumbnail = episodeThumbnail,
        resumePositionMs = resumePositionMs,
        isWatchAgain = isWatchAgain,
    )

private fun WatchingCompletedEpisode.toLegacyCompletedEpisode(): CompletedSeriesEpisode =
    CompletedSeriesEpisode(
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        markedAtEpochMs = markedAtEpochMs,
    )
