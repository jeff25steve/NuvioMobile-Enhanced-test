package com.nuvio.app.features.watched

import com.nuvio.app.core.time.parseZonedIsoDateTimeToEpochMs
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tracking.TrackingAttributedItem
import com.nuvio.app.features.watching.domain.WatchingContentRef
import com.nuvio.app.features.watching.domain.watchedKey
import kotlinx.serialization.Serializable

@Serializable
data class WatchedItem(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val releaseInfo: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val videoId: String? = null,
    override val trackingProviderId: String? = null,
    override val trackingProviderItemId: String? = null,
    override val trackingSourceUrl: String? = null,
    val markedAtEpochMs: Long,
) : TrackingAttributedItem {
    override val trackingContentId: String
        get() = id
}

data class WatchedUiState(
    val items: List<WatchedItem> = emptyList(),
    val watchedKeys: Set<String> = emptySet(),
    val isLoaded: Boolean = false,
    val hasLoadedRemoteItems: Boolean = false,
)

fun MetaPreview.toWatchedItem(markedAtEpochMs: Long): WatchedItem =
    WatchedItem(
        id = id,
        type = type,
        name = name,
        poster = poster,
        releaseInfo = releaseInfo,
        markedAtEpochMs = markedAtEpochMs,
    )

val WatchedItem.isEpisode: Boolean
    get() = season != null && episode != null

internal fun WatchedItem.normalizedMarkedAt(): WatchedItem {
    val normalized = normalizeWatchedMarkedAtEpochMs(markedAtEpochMs)
    return if (normalized == markedAtEpochMs) this else copy(markedAtEpochMs = normalized)
}

internal fun Collection<WatchedItem>.normalizedAndSortedByNewestMarkedAt(): List<WatchedItem> {
    val normalizedItems = ArrayList<WatchedItem>(size)
    for (item in this) normalizedItems += item.normalizedMarkedAt()
    normalizedItems.sortByDescending { it.markedAtEpochMs }
    return normalizedItems
}

internal fun normalizeWatchedMarkedAtEpochMs(value: Long): Long {
    if (value !in CompactWatchedTimestampMin..CompactWatchedTimestampMax) return value

    val raw = value.toString().padStart(14, '0')
    val year = raw.substring(0, 4).toIntOrNull() ?: return value
    val month = raw.substring(4, 6).toIntOrNull() ?: return value
    val day = raw.substring(6, 8).toIntOrNull() ?: return value
    val hour = raw.substring(8, 10).toIntOrNull() ?: return value
    val minute = raw.substring(10, 12).toIntOrNull() ?: return value
    val second = raw.substring(12, 14).toIntOrNull() ?: return value

    if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) {
        return value
    }

    val iso = buildString {
        append(year.toString().padStart(4, '0'))
        append('-')
        append(month.toString().padStart(2, '0'))
        append('-')
        append(day.toString().padStart(2, '0'))
        append('T')
        append(hour.toString().padStart(2, '0'))
        append(':')
        append(minute.toString().padStart(2, '0'))
        append(':')
        append(second.toString().padStart(2, '0'))
        append('Z')
    }
    return parseZonedIsoDateTimeToEpochMs(iso) ?: value
}

fun watchedItemKey(
    type: String,
    id: String,
    season: Int? = null,
    episode: Int? = null,
): String = watchedKey(
    content = WatchingContentRef(type = type, id = id),
    seasonNumber = season,
    episodeNumber = episode,
)

// Shared, read-only sets retain the provider alias order for lookups and key projections.
private val MovieAliases = buildSet {
    add("movie")
    add("film")
}

private val SeriesAliases = buildSet {
    add("series")
    add("show")
    add("tv")
    add("tvshow")
    add("anime")
}

internal fun watchedItemTypeAliases(type: String): Set<String> = when (type.trim().lowercase()) {
    in MovieAliases -> MovieAliases
    in SeriesAliases -> SeriesAliases
    else -> setOf(type.trim())
}

internal fun String.isSeriesLikePosterType(): Boolean = trim().lowercase() in SeriesAliases

/** For one-off badge checks, generate only the keys needed to reach the first match. */
internal fun Set<String>.containsWatchedItem(
    type: String,
    id: String,
    season: Int? = null,
    episode: Int? = null,
): Boolean = isNotEmpty() && watchedItemTypeAliases(type).any { alias ->
    watchedItemKey(alias, id, season, episode) in this
}

internal fun watchedItemKeys(
    type: String,
    id: String,
    season: Int? = null,
    episode: Int? = null,
): Set<String> = watchedItemTypeAliases(type).mapTo(linkedSetOf()) { alias ->
    watchedItemKey(
        type = alias,
        id = id,
        season = season,
        episode = episode,
    )
}

private const val CompactWatchedTimestampMin = 19000101000000L
private const val CompactWatchedTimestampMax = 29991231235959L
