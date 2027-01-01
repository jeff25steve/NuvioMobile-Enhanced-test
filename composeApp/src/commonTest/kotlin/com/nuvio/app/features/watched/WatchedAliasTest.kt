package com.nuvio.app.features.watched

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class WatchedAliasTest {
    @Test
    fun aliasLookupMatchesOrderedKeysAndStopsAtFirstHit() {
        for ((types, aliases) in listOf(
            listOf("movie", " Film ") to listOf("movie", "film"),
            listOf("Series", "show", "TV", "tvSHOW", " ANIME ") to
                listOf("series", "show", "tv", "tvshow", "anime"),
            listOf(" Custom ") to listOf("Custom"),
            listOf(" ") to listOf(""),
        )) {
            for (type in types) {
                for ((season, episode) in listOf(null to null, 0 to 1, 2 to null, null to 3)) {
                    val id = " tmdb:123 "
                    val keys = aliases.map { watchedItemKey(it, id, season, episode) }
                    assertEquals(keys, watchedItemKeys(type, id, season, episode).toList())
                    for (target in keys + "other") {
                        val probes = mutableListOf<String>()
                        val watched = object : Set<String> by setOf(target) {
                            override fun contains(element: String): Boolean {
                                probes += element
                                return element == target
                            }
                        }
                        assertEquals(target in keys, watched.containsWatchedItem(type, id, season, episode))
                        assertEquals(keys.takeWhile { it != target } + keys.filter { it == target }, probes)
                    }
                }
            }
        }
        assertFalse(emptySet<String>().containsWatchedItem("show", "abc"))
    }
}
