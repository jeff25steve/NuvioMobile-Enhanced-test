package com.nuvio.app.features.library

import com.nuvio.app.features.watched.SimklAnimeWatchedFallback
import com.nuvio.app.features.watched.watchedItemKeys
import com.nuvio.app.features.watchprogress.WatchProgressEntry

internal fun completedLibraryCalendarEpisodeKeys(
    entries: List<WatchProgressEntry>,
): Set<String> = buildSet {
    entries.asSequence()
        .filter { it.isEffectivelyCompleted }
        .forEach { entry ->
            val season = entry.seasonNumber ?: return@forEach
            val episode = entry.episodeNumber ?: return@forEach
            addAll(watchedItemKeys(entry.parentMetaType, entry.parentMetaId, season, episode))
        }
}

internal fun isLibraryCalendarEpisodeWatched(
    event: LibraryCalendarEvent,
    watchedKeys: Set<String>,
    completedEpisodeKeys: Set<String>,
    animeWatched: (videoId: String, episode: Int) -> Boolean = SimklAnimeWatchedFallback::isWatched,
): Boolean {
    val season = event.seasonNumber ?: return false
    val episode = event.episodeNumber ?: return false
    val keys = watchedItemKeys(event.item.type, event.item.id, season, episode)
    if (keys.any(watchedKeys::contains) || keys.any(completedEpisodeKeys::contains)) return true
    val videoId = event.episodeVideoId ?: return false
    return animeWatched(videoId, episode)
}

internal fun libraryCalendarArtworkUrl(
    event: LibraryCalendarEvent,
    useEpisodeThumbnails: Boolean,
): String? {
    val seriesArtwork = event.item.banner ?: event.item.poster
    val thumbnail = event.episodeThumbnailUrl
    return if (useEpisodeThumbnails) thumbnail ?: seriesArtwork else seriesArtwork ?: thumbnail
}

internal fun shouldBlurLibraryCalendarArtwork(
    event: LibraryCalendarEvent,
    blurUnwatchedEpisodes: Boolean,
    useEpisodeThumbnails: Boolean,
    isWatched: Boolean,
): Boolean =
    blurUnwatchedEpisodes &&
        useEpisodeThumbnails &&
        !event.episodeThumbnailUrl.isNullOrBlank() &&
        !isWatched
