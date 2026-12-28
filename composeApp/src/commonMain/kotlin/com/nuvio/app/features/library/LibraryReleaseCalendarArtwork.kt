package com.nuvio.app.features.library

import com.nuvio.app.features.simkl.SimklAnimeWatchedFallback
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

private fun LibraryCalendarEvent.seriesArtworkUrl(): String? =
    item.banner?.takeIf(String::isNotBlank) ?: item.poster?.takeIf(String::isNotBlank)

internal fun libraryCalendarArtworkUrl(
    event: LibraryCalendarEvent,
    useEpisodeThumbnails: Boolean,
): String? {
    val seriesArtwork = event.seriesArtworkUrl()
    val thumbnail = event.episodeThumbnailUrl?.takeIf(String::isNotBlank)
    return if (useEpisodeThumbnails) thumbnail ?: seriesArtwork else seriesArtwork ?: thumbnail
}

internal fun shouldBlurLibraryCalendarArtwork(
    event: LibraryCalendarEvent,
    blurUnwatchedEpisodes: Boolean,
    useEpisodeThumbnails: Boolean,
    isWatched: Boolean,
): Boolean =
    blurUnwatchedEpisodes &&
        !event.episodeThumbnailUrl.isNullOrBlank() &&
        (useEpisodeThumbnails || event.seriesArtworkUrl() == null) &&
        !isWatched

/**
 * Artwork is the only consumer of episode watched state in the calendar display.
 * Do not materialize completion history or consult the anime fallback unless
 * the selected image can actually be blurred.
 */
internal fun projectLibraryCalendarDisplayEvents(
    events: List<LibraryCalendarEvent>,
    useEpisodeThumbnails: Boolean,
    blurUnwatchedEpisodes: Boolean,
    watchedKeys: Set<String>,
    completedEpisodeKeys: Lazy<Set<String>>,
    animeWatched: (String, Int) -> Boolean = SimklAnimeWatchedFallback::isWatched,
): List<LibraryCalendarEvent> = events.map { event ->
    val blurArtwork = shouldBlurLibraryCalendarArtwork(
        event = event,
        blurUnwatchedEpisodes = blurUnwatchedEpisodes,
        useEpisodeThumbnails = useEpisodeThumbnails,
        isWatched = false,
    ) && !isLibraryCalendarEpisodeWatched(
        event = event,
        watchedKeys = watchedKeys,
        completedEpisodeKeys = completedEpisodeKeys.value,
        animeWatched = animeWatched,
    )
    event.copy(
        imageUrl = libraryCalendarArtworkUrl(event, useEpisodeThumbnails),
        blurArtwork = blurArtwork,
    )
}
