package com.nuvio.app.features.trakt

import com.nuvio.app.features.library.LibraryItem
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame

class TraktLibraryProjectionTest {
    private fun legacyContentKey(itemId: String, itemType: String): String {
        val parsed = parseTraktContentIds(itemId)
        val normalizedId = normalizeTraktContentId(parsed, fallback = itemId.trim())
        val stableId = normalizedId.ifBlank { itemId.trim() }
        return "${legacyNormalizeType(itemType)}:$stableId"
    }

    private fun legacyAllContentKeys(entry: LibraryItem): Set<String> {
        val type = legacyNormalizeType(entry.type)
        val keys = mutableSetOf(legacyContentKey(entry.id, entry.type))
        entry.imdbId?.takeIf { it.isNotBlank() }?.let { keys.add("$type:$it") }
        entry.tmdbId?.let { keys.add("$type:tmdb:$it") }
        entry.traktId?.let { keys.add("$type:trakt:$it") }
        return keys
    }
    private fun legacyNormalizeType(type: String): String {
        val normalized = type.trim().lowercase()
        return when (normalized) {
            "movie", "film" -> "movie"
            "tv", "show", "series", "tvshow" -> "series"
            else -> normalized
        }
    }

    private fun legacyProjection(
        listTabs: List<TraktListTab>,
        entriesByList: Map<String, List<LibraryItem>>,
    ): TraktLibraryUiState {
        val normalizedEntriesByList = linkedMapOf<String, List<LibraryItem>>()
        listTabs.forEach { tab ->
            normalizedEntriesByList[tab.key] = entriesByList[tab.key].orEmpty()
        }

        val membershipByContent = mutableMapOf<String, MutableSet<String>>()
        normalizedEntriesByList.forEach { (listKey, entries) ->
            entries.forEach { entry ->
                legacyAllContentKeys(entry).forEach { key ->
                    membershipByContent
                        .getOrPut(key) { mutableSetOf() }
                        .add(listKey)
                }
            }
        }

        val entriesWithMembership = normalizedEntriesByList.mapValues { (_, entries) ->
            entries.map { entry ->
                entry.copy(listKeys = membershipByContent[legacyContentKey(entry.id, entry.type)].orEmpty())
            }
        }

        val allItemsByContent = linkedMapOf<String, LibraryItem>()
        entriesWithMembership.values
            .flatten()
            .sortedByDescending { it.savedAtEpochMs }
            .forEach { entry ->
                val key = legacyContentKey(entry.id, entry.type)
                allItemsByContent[key] = entry.copy(listKeys = membershipByContent[key].orEmpty())
            }

        return TraktLibraryUiState(
            listTabs = listTabs,
            entriesByList = entriesWithMembership,
            allItems = allItemsByContent.values.toList().sortedByDescending { it.savedAtEpochMs },
            membershipByContent = membershipByContent.mapValues { it.value.toSet() },
            isLoading = false,
            hasLoaded = true,
            errorMessage = null,
        )
    }

    private fun assertExact(tabs: List<TraktListTab>, rows: Map<String, List<LibraryItem>>) {
        val expected = legacyProjection(tabs, rows)
        val actual = rebuildTraktLibraryUiState(tabs, rows)
        assertEquals(expected, actual)
        assertEquals(expected.entriesByList.keys.toList(), actual.entriesByList.keys.toList())
        assertEquals(expected.membershipByContent.keys.toList(), actual.membershipByContent.keys.toList())
        for ((key, membership) in expected.membershipByContent) {
            assertEquals(membership.toList(), actual.membershipByContent.getValue(key).toList())
        }
        // Serialization also verifies row field, map and set iteration order.
        val json = Json { encodeDefaults = true }
        assertEquals(json.encodeToString(expected.entriesByList), json.encodeToString(actual.entriesByList))
        assertEquals(json.encodeToString(expected.allItems), json.encodeToString(actual.allItems))
    }

    private fun tab(key: String) = TraktListTab(key, key, TraktListType.PERSONAL)
    private fun row(name: String, id: String, type: String, time: Long, imdb: String? = null, tmdb: Int? = null, trakt: Int? = null) =
        LibraryItem(id, type, name, savedAtEpochMs = time, imdbId = imdb, tmdbId = tmdb, traktId = trakt,
            listKeys = setOf("stale-input-membership"))

    @Test
    fun duplicateWinnerAndInsertionTieOrderAreExactlyPreserved() {
        val tabs = listOf(tab("a"), tab("b"))
        val rows = linkedMapOf(
            "a" to listOf(
                row("x-new", "tt100", "film", 100, tmdb = 1),
                row("y-new", "tt200", "movie", 200),
                row("z-tie-first", "tt300", "tv", 100),
                row("y-old", "tt200", "movie", 1),
            ),
            "b" to listOf(
                row("x-old-first", "tt100", "movie", 1, trakt = 2),
                row("x-old-last", "tt100", "movie", 1, tmdb = 1),
                row("z-tie-last", "tt300", "series", 100),
            ),
        )
        assertExact(tabs, rows)
        val result = rebuildTraktLibraryUiState(tabs, rows)
        assertEquals(listOf("z-tie-last", "y-old", "x-old-last"), result.allItems.map { it.name })
        assertEquals(listOf("a", "b"), result.membershipByContent.getValue("movie:tt100").toList())
        assertEquals(listOf("a", "b"), result.membershipByContent.getValue("movie:tmdb:1").toList())
        // The all-items projection remains a separate immutable row copy.
        assertNotSame(result.entriesByList.getValue("b")[1], result.allItems.last())
    }

    @Test
    fun randomDuplicateListsAliasesAndExtremeTimestampsMatchLegacy() {
        val random = Random(7291)
        repeat(150) { round ->
            val ids = listOf("tt123", "tt123:1:2", "tmdb:12", "TMDB:12", "trakt:9", "9", "opaque:a", "", "tt456")
            val types = listOf("movie", "film", "tv", "series", "show", "tvshow", " anime ", "unknown:type")
            val timestamps = listOf(Long.MIN_VALUE, -2L, 0L, 1L, 1L, 2L, Long.MAX_VALUE)
            val keys = listOf("a", "b", "c", "d", "missing")
            val tabs = List(random.nextInt(0, 10)) { tab(keys[random.nextInt(keys.size)]) }
            val rows = keys.filterNot { it == "missing" }.shuffled(random).associateWith { key ->
                List(random.nextInt(0, 80)) { index ->
                    row("$round-$key-$index", ids[random.nextInt(ids.size)], types[random.nextInt(types.size)],
                        timestamps[random.nextInt(timestamps.size)],
                        imdb = if (random.nextBoolean()) "tt${random.nextInt(0, 4)}" else null,
                        tmdb = if (random.nextBoolean()) random.nextInt(0, 4) else null,
                        trakt = if (random.nextBoolean()) random.nextInt(0, 4) else null)
                }
            }
            assertExact(tabs, rows)
        }
    }

    @Test
    fun noTabsAndRepeatedTabKeysKeepExistingEmptyAndIgnoredLists() {
        val rows = mapOf("a" to listOf(row("A", "tt123", "movie", 5)), "ignored" to listOf(row("B", "tt4", "movie", 9)))
        assertExact(emptyList(), rows)
        assertExact(listOf(tab("a"), tab("missing"), tab("a")), rows)
    }

    @Test
    fun manyListsWithSharedTitlesPreserveAllMembershipAndExactOrder() {
        val tabs = (0 until 40).map { tab("list-$it") }
        val rows = tabs.mapIndexed { listIndex, tab ->
            tab.key to (0 until 250).map { index ->
                row("${tab.key}-$index", "tt${index % 200}", if (index % 3 == 0) "series" else "movie",
                    (listIndex % 4 * 3 + index % 7).toLong(), tmdb = index % 200)
            }
        }.toMap()
        assertExact(tabs, rows)
    }
}
