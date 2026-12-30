package com.nuvio.app.features.home

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaExternalRating
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeHeroMetaCacheTest {
    private val key = "series:tt1"
    private val other = "series:tt2"
    private val old = MetaDetails("tt1", "series", "old").toHomeHeroFacts()
    private val fresh = old.copy(name = "fresh")

    @Test
    fun revisionChangeHidesOldMetadataBeforeReloadAndRejectsLateWrites() {
        val cache = HomeHeroMetaCache()
        cache.retain(1, setOf(key))
        cache.update(1, key) { it.copy(details = old) }
        assertEquals(old, cache.snapshot.value.metasFor(1)[key]?.details)
        assertTrue(cache.snapshot.value.metasFor(2).isEmpty())

        cache.retain(2, setOf(key))
        cache.update(1, key) { it.copy(details = old) }
        assertNull(cache.snapshot.value.metasFor(2)[key])
        cache.update(2, key) { it.copy(details = fresh) }
        cache.retain(1, setOf(key))
        cache.update(1, key) { it.copy(details = old) }
        assertEquals(fresh, cache.snapshot.value.metasFor(2)[key]?.details)
    }

    @Test
    fun sameRevisionRetainsCarouselEntriesAndRejectsRemovedItems() {
        val cache = HomeHeroMetaCache()
        cache.retain(1, setOf(key, other))
        cache.update(1, key) { it.copy(details = old) }
        cache.update(1, other) { it.copy(details = old.copy(id = "tt2")) }
        cache.retain(1, setOf(key))
        cache.update(1, other) { it.copy(details = old.copy(id = "tt2")) }
        assertEquals(setOf(key), cache.snapshot.value.metasFor(1).keys)
        assertEquals(old, cache.snapshot.value.metasFor(1)[key]?.details)
    }

    @Test
    fun detailAndRatingUpdatesPreserveEachOthersFields() {
        val cache = HomeHeroMetaCache()
        val ratings = listOf(MetaExternalRating("imdb", 8.0))
        cache.retain(1, setOf(key))
        cache.update(1, key) { it.copy(ratings = ratings) }
        cache.update(1, key) { it.copy(details = fresh) }
        assertEquals(HomeHeroMeta(fresh, ratings), cache.snapshot.value.metasFor(1)[key])
    }
}
