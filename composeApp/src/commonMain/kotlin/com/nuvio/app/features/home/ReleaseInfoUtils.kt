package com.nuvio.app.features.home

import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.time.isEpisodeReleaseAired

private val yearRegex = Regex("""\b(19|20)\d{2}\b""")

internal fun MetaPreview.isUnreleased(
    todayIsoDate: String,
    nowEpochMs: Long = EpisodeReleaseDatePlatform.nowEpochMs(),
): Boolean {
    rawReleaseDate
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { rawReleased ->
            isEpisodeReleaseAired(rawReleased, nowEpochMs)?.let { hasAired ->
                return !hasAired
            }
        }

    val info = releaseInfo ?: return false
    isEpisodeReleaseAired(info.trim(), nowEpochMs)?.let { hasAired ->
        return !hasAired
    }

    val releaseYear = yearRegex.find(info)?.value?.toIntOrNull() ?: return false
    val currentYear = todayIsoDate.take(4).toIntOrNull() ?: return false
    return releaseYear > currentYear
}

internal fun HomeCatalogSection.filterReleasedItems(
    todayIsoDate: String,
    nowEpochMs: Long = EpisodeReleaseDatePlatform.nowEpochMs(),
): HomeCatalogSection {
    val filteredItems = items.filterReleasedItems(todayIsoDate, nowEpochMs)
    return if (filteredItems.size == items.size) this else copy(items = filteredItems)
}

internal fun List<MetaPreview>.filterReleasedItems(
    todayIsoDate: String,
    nowEpochMs: Long = EpisodeReleaseDatePlatform.nowEpochMs(),
): List<MetaPreview> {
    // Most pages contain no future releases. Keep their original read-only list
    // and only allocate a destination once an item really needs removing.
    val firstHidden = indexOfFirst { it.isUnreleased(todayIsoDate, nowEpochMs) }
    if (firstHidden < 0) return this

    // Copy the known prefix without parsing its dates again. Use an iterator
    // so the remaining traversal is linear even for a non-random-access list.
    val visible = ArrayList<MetaPreview>(firstHidden)
    val source = iterator()
    repeat(firstHidden) { visible.add(source.next()) }
    source.next()
    while (source.hasNext()) {
        val item = source.next()
        if (!item.isUnreleased(todayIsoDate, nowEpochMs)) visible.add(item)
    }
    return visible
}
