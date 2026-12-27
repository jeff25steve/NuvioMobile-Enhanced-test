package com.nuvio.app.features.details.components

import com.nuvio.app.features.details.MetaVideo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EpisodeGoToProjectionTest {
    @Test
    fun `one watched classification per numbered row and none while editing digits`() {
        val episodes = List(1_000) { index ->
            MetaVideo("ep-$index", "Episode $index", season = 1, episode = index + 1)
        } + MetaVideo("unnumbered", "Special", season = 1)
        var calls = 0
        val oldNumbered = episodes.filter { it.episode != null }
        val watched: (MetaVideo) -> Boolean = { calls++; false }
        val lastWatched = oldNumbered.indexOfLast(watched)
        assertEquals(oldNumbered.first(), oldNumbered.drop(lastWatched + 1).firstOrNull { !watched(it) })
        assertTrue(oldNumbered.none(watched))
        assertEquals(2_001, calls)

        calls = 0
        val projection = buildEpisodeGoToProjection(episodes, watched)
        assertEquals(episodes.first().navigatorKey(), projection.upNextKey)
        assertEquals(1, projection.firstNumber)
        assertEquals(1_000, projection.lastNumber)
        assertTrue(projection.numbered.indices.none(projection::isWatched))
        assertEquals(1_000, calls, "Opening the sheet classifies each numbered episode once")
        for (input in listOf("1", "12", "123", "1234", "")) {
            val number = input.toIntOrNull()
            val expected = number?.takeIf { it in 1..1_000 }?.let { episodes[it - 1] }
            assertEquals(expected, projection.numbered.firstOrNull { it.episode == number })
            assertTrue(projection.numbered.indices.none(projection::isWatched))
        }
        assertEquals(1_000, calls, "Digit changes reuse the projection instead of reclassifying watched identity")
    }

    @Test
    fun `projection preserves raw order duplicates ranges and last-watched next semantics`() {
        val videos = listOf(
            MetaVideo("dup", "Duplicate A", season = 1, episode = 3),
            MetaVideo("missing", "Special", season = 1),
            MetaVideo("negative", "Negative", season = 0, episode = -1),
            MetaVideo("dup", "Duplicate B", season = 1, episode = 3),
            MetaVideo("zero", "Zero", episode = 0),
            MetaVideo("later", "Later", season = 1, episode = 12),
            MetaVideo("null-season", "Null season", episode = 7),
        )
        val watchedSets = listOf(
            emptySet(),
            setOf("Negative", "Duplicate A"),
            setOf("Duplicate B"),
            setOf("Later"),
            videos.map { it.title }.toSet(),
        )
        for (watched in watchedSets) {
            val isWatched: (MetaVideo) -> Boolean = { it.title in watched }
            val numbered = videos.filter { it.episode != null }
            val lastWatched = numbered.indexOfLast(isWatched)
            val referenceNext = numbered.drop(lastWatched + 1).firstOrNull { !isWatched(it) }?.navigatorKey()
            val projection = buildEpisodeGoToProjection(videos, isWatched)
            assertEquals(numbered, projection.numbered)
            assertEquals(numbered.minOfOrNull { it.episode ?: 0 } ?: 0, projection.firstNumber)
            assertEquals(numbered.maxOfOrNull { it.episode ?: 0 } ?: 0, projection.lastNumber)
            assertEquals(referenceNext, projection.upNextKey)
            assertEquals(numbered.map(isWatched), projection.numbered.indices.map(projection::isWatched))
            assertEquals(numbered.first { it.episode == 3 }, projection.numbered.first { it.episode == 3 })
            assertEquals(
                numbered.map { it.navigatorKey() == referenceNext },
                projection.numbered.map { it.navigatorKey() == projection.upNextKey },
            )
        }
    }

    @Test
    fun `new watched snapshot recomputes flags and next episode while empty input stays empty`() {
        val episodes = List(4) { index ->
            MetaVideo("ep-$index", "Episode $index", season = 1, episode = index + 1)
        }
        val before = buildEpisodeGoToProjection(episodes) { false }
        val after = buildEpisodeGoToProjection(episodes) { (it.episode ?: 0) <= 2 }
        assertFalse(before.isWatched(1))
        assertTrue(after.isWatched(1))
        assertEquals(episodes.first().navigatorKey(), before.upNextKey)
        assertEquals(episodes[2].navigatorKey(), after.upNextKey)
        val all = buildEpisodeGoToProjection(episodes) { true }
        assertNull(all.upNextKey)
        val empty = buildEpisodeGoToProjection(listOf(MetaVideo("special", "Special"))) { error("Unnumbered row must not be classified") }
        assertEquals(emptyList(), empty.numbered)
        assertEquals(0, empty.firstNumber)
        assertEquals(0, empty.lastNumber)
        assertNull(empty.upNextKey)
    }
    @Test
    fun `live Simkl anime fallback stays live instead of retaining a stale watched flag`() {
        val episodes = listOf(
            MetaVideo(" MAL:42:1 ", "Anime episode", season = 1, episode = 1),
            MetaVideo("tt123:1:2", "Second", season = 1, episode = 2),
        )
        var watched = false
        var calls = 0
        val predicate: (MetaVideo) -> Boolean = { video ->
            calls++
            video.id.contains("MAL") && watched
        }
        val projection = buildEpisodeGoToProjection(episodes, predicate)
        assertFalse(projection.isWatched(0))
        val before = calls
        watched = true
        // Existing live fallback changes can occur without a new predicate identity.
        assertTrue(projection.isWatched(0))
        assertEquals(before + 1, calls)
        // The existing next-key memo is tied to the captured inputs, not live row reads.
        assertEquals(episodes.first().navigatorKey(), projection.upNextKey)
        val refreshed = buildEpisodeGoToProjection(episodes, predicate)
        assertEquals(episodes[1].navigatorKey(), refreshed.upNextKey)

        val ordinary = listOf(
            MetaVideo("tt123:1:1", "Ordinary", season = 1, episode = 1),
            MetaVideo("mal:not-a-number", "Invalid anime identity", season = 1, episode = 2),
        )
        calls = 0
        val stable = buildEpisodeGoToProjection(ordinary) { calls++; false }
        ordinary.indices.forEach { assertFalse(stable.isWatched(it)) }
        ordinary.indices.forEach { assertFalse(stable.isWatched(it)) }
        assertEquals(2, calls)
    }

}

