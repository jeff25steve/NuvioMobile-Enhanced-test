package com.nuvio.app.features.home

import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import com.nuvio.app.features.library.LibraryCalendarEvent
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.buildContinueWatchingEpisodeSubtitle
import com.nuvio.app.features.watchprogress.nextUpDismissKey

internal const val LIBRARY_PREMIERE_LEAD_MS = 7L * 24L * 60L * 60L * 1_000L
internal const val LIBRARY_PREMIERE_WINDOW_MS = 60L * 24L * 60L * 60L * 1_000L
internal const val LIBRARY_PREMIERE_REFRESH_DELAY_MS = 5_000L
internal const val LIBRARY_PREMIERE_RECHECK_MARGIN_MS = 1_000L
internal const val LIBRARY_PREMIERE_RECHECK_MAX_WAIT_MS = 6L * 60L * 60L * 1_000L

internal fun libraryPremiereItems(
    events: List<LibraryCalendarEvent>,
    nowMs: Long,
    dismissedNextUpKeys: Set<String>,
    showUnairedNextUp: Boolean,
): Map<String, Pair<Long, ContinueWatchingItem>> = events.asSequence()
    .filter { it.seasonNumber == 1 && it.episodeNumber == 1 }
    .mapNotNull { event ->
        val releasedAt = parseEpisodeReleaseEpochMs(event.rawReleaseInfo) ?: return@mapNotNull null
        val hasAired = releasedAt <= nowMs
        val inWindow = if (hasAired) {
            nowMs - releasedAt <= LIBRARY_PREMIERE_WINDOW_MS
        } else {
            showUnairedNextUp && releasedAt - nowMs <= LIBRARY_PREMIERE_LEAD_MS
        }
        if (!inWindow || nextUpDismissKey(event.item.id, 1, 0) in dismissedNextUpKeys) {
            return@mapNotNull null
        }
        // Calendar event titles name the series. Episode rows (including persisted rows)
        // carry the episode title after the calendar's fixed S1E1 prefix.
        val episodeTitle = event.subtitle
            ?.takeIf { it.startsWith("S1E1 - ") }
            ?.removePrefix("S1E1 - ")
            ?.trim()
            ?.takeIf(String::isNotBlank)
        val item = ContinueWatchingItem(
            parentMetaId = event.item.id,
            parentMetaType = event.item.type,
            videoId = event.episodeVideoId ?: return@mapNotNull null,
            title = event.item.name,
            subtitle = buildContinueWatchingEpisodeSubtitle(
                seasonNumber = 1,
                episodeNumber = 1,
                episodeTitle = episodeTitle,
            ),
            imageUrl = event.episodeThumbnailUrl ?: event.item.banner ?: event.item.poster,
            logo = event.item.logo,
            poster = event.item.poster,
            background = event.item.banner,
            seasonNumber = 1,
            episodeNumber = 1,
            episodeTitle = episodeTitle,
            episodeThumbnail = event.episodeThumbnailUrl,
            released = event.rawReleaseInfo,
            isNextUp = true,
            nextUpSeedSeasonNumber = 1,
            nextUpSeedEpisodeNumber = 0,
            resumePositionMs = 0L,
            durationMs = 0L,
            progressFraction = 0f,
            isReleaseAlert = hasAired,
            isPremiere = true,
        )
        event.item.id to ((if (hasAired) releasedAt else 0L) to item)
    }
    // A duplicate provider row that is expired or unplayable must not reserve the show ID.
    // Preserve the first eligible row, as before when every row is valid.
    .distinctBy { it.first }
    .toMap()

internal fun Map<String, Pair<Long, ContinueWatchingItem>>.withLibraryPremieres(
    premieres: Map<String, Pair<Long, ContinueWatchingItem>>,
): Map<String, Pair<Long, ContinueWatchingItem>> {
    val added = premieres.filterKeys { it !in this }
    return if (added.isEmpty()) this else this + added
}

internal fun nextLibraryPremiereChangeMs(
    events: List<LibraryCalendarEvent>,
    nowMs: Long,
): Long? = events.asSequence()
    .filter { it.seasonNumber == 1 && it.episodeNumber == 1 }
    .mapNotNull { parseEpisodeReleaseEpochMs(it.rawReleaseInfo) }
    .flatMap { releasedAt ->
        sequenceOf(
            releasedAt - LIBRARY_PREMIERE_LEAD_MS,
            releasedAt,
            releasedAt + LIBRARY_PREMIERE_WINDOW_MS,
        )
    }
    .filter { it > nowMs }
    .minOrNull()
