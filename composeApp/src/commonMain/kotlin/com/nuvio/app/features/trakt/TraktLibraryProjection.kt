package com.nuvio.app.features.trakt

import com.nuvio.app.features.library.LibraryItem

internal fun normalizeTraktLibraryType(type: String): String {
    val normalized = type.trim().lowercase()
    return when (normalized) {
        "movie", "film" -> "movie"
        "tv", "show", "series", "tvshow" -> "series"
        else -> normalized
    }
}

private fun contentKeyForNormalizedType(itemId: String, normalizedType: String): String {
    val parsed = parseTraktContentIds(itemId)
    val normalizedId = normalizeTraktContentId(parsed, fallback = itemId.trim())
    val stableId = normalizedId.ifBlank { itemId.trim() }
    return "$normalizedType:$stableId"
}

internal fun traktLibraryContentKey(itemId: String, itemType: String): String =
    contentKeyForNormalizedType(itemId, normalizeTraktLibraryType(itemType))

private inline fun forEachTraktLibraryKey(
    entry: LibraryItem,
    normalizedType: String,
    primaryKey: String,
    visit: (String) -> Unit,
) {
    visit(primaryKey)
    entry.imdbId?.takeIf { it.isNotBlank() }?.let { visit("$normalizedType:$it") }
    entry.tmdbId?.let { visit("$normalizedType:tmdb:$it") }
    entry.traktId?.let { visit("$normalizedType:trakt:$it") }
}

internal fun traktLibraryAllContentKeys(entry: LibraryItem): Set<String> {
    val type = normalizeTraktLibraryType(entry.type)
    val keys = mutableSetOf<String>()
    forEachTraktLibraryKey(entry, type, contentKeyForNormalizedType(entry.id, type)) { keys.add(it) }
    return keys
}

private class KeyedTraktList(val items: List<LibraryItem>, val keys: List<String>)

private class TraktContentRank(
    var firstTimestamp: Long,
    var firstOrdinal: Long,
    var winner: LibraryItem,
)

/**
 * The old projection sorted every row by descending saved time, then inserted
 * into a LinkedHashMap. For each content key the last sorted row wins, while
 * the first sorted row determines the key's stable insertion order. Preserve
 * both exactly without flattening/sorting the whole (often overlapping) library.
 */
internal fun rebuildTraktLibraryUiState(
    listTabs: List<TraktListTab>,
    entriesByList: Map<String, List<LibraryItem>>,
): TraktLibraryUiState {
    val normalized = linkedMapOf<String, List<LibraryItem>>()
    listTabs.forEach { tab -> normalized[tab.key] = entriesByList[tab.key].orEmpty() }
    val membershipByContent = mutableMapOf<String, MutableSet<String>>()
    val keyedRowsByList = normalized.mapValues { (listKey, rows) ->
        val keys = rows.map { row ->
            val type = normalizeTraktLibraryType(row.type)
            val key = contentKeyForNormalizedType(row.id, type)
            forEachTraktLibraryKey(row, type, key) { alias ->
                membershipByContent.getOrPut(alias) { mutableSetOf() }.add(listKey)
            }
            key
        }
        KeyedTraktList(rows, keys)
    }
    val memberships = membershipByContent.mapValues { it.value.toSet() }
    val unique = mutableMapOf<String, TraktContentRank>()
    var ordinal = 0L
    val entriesWithMembership = keyedRowsByList.mapValues { (_, rows) ->
        rows.items.mapIndexed { index, item ->
            val key = rows.keys[index]
            val projected = item.copy(listKeys = memberships[key].orEmpty())
            val timestamp = projected.savedAtEpochMs
            val rank = unique[key]
            if (rank == null) {
                unique[key] = TraktContentRank(timestamp, ordinal, projected)
            } else {
                // Earlier original occurrence wins an equal maximum timestamp.
                if (timestamp > rank.firstTimestamp) {
                    rank.firstTimestamp = timestamp
                    rank.firstOrdinal = ordinal
                }
                // Later original occurrence wins an equal minimum timestamp.
                if (timestamp <= rank.winner.savedAtEpochMs) rank.winner = projected
            }
            ordinal++
            projected
        }
    }
    val allItems = unique.values.sortedWith(
        compareByDescending<TraktContentRank> { it.winner.savedAtEpochMs }
            .thenByDescending { it.firstTimestamp }
            .thenBy { it.firstOrdinal },
    ).map { it.winner.copy() }

    return TraktLibraryUiState(
        listTabs = listTabs,
        entriesByList = entriesWithMembership,
        allItems = allItems,
        membershipByContent = memberships,
        isLoading = false,
        hasLoaded = true,
        errorMessage = null,
    )
}
