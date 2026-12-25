package com.nuvio.app.features.player.skip

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class SimklEpisodeMappingLookupTest {
    private val first = """[{"episode":1,"tvdb":{"season":3,"episode":13}}]"""
    private val second = """[{"episode":1,"tvdb":{"season":2,"episode":2}}]"""
    private val firstMapping = listOf(SimklIdResolver.EpisodeMapping(1, 3, 13))
    private val secondMapping = listOf(SimklIdResolver.EpisodeMapping(1, 2, 2))

    @Test
    fun cacheKeysIncludeTheRequestedMediaType() = runTest {
        val lookup = SimklEpisodeMappingLookup()
        assertEquals(firstMapping, lookup.get(42, "anime") { _, _ -> first })
        assertEquals(secondMapping, lookup.get(42, "tv") { _, _ -> second })
        assertEquals(firstMapping, lookup.get(42, "anime") { _, _ -> error("Cache miss") })
    }

    @Test
    fun emptyMappingRecoversAfterShortCacheWindow() = runTest {
        val clock = TestTimeSource()
        val lookup = SimklEpisodeMappingLookup(clock)
        assertEquals(emptyList(), lookup.get(42, "anime") { _, _ -> "[]" })
        clock += 59.seconds
        assertEquals(emptyList(), lookup.get(42, "anime") { _, _ -> error("Early retry") })
        clock += 1.seconds
        assertEquals(firstMapping, lookup.get(42, "anime") { _, _ -> first })
    }

    @Test
    fun successfulMappingsRefreshForOngoingSeries() = runTest {
        val clock = TestTimeSource()
        val lookup = SimklEpisodeMappingLookup(clock)
        assertEquals(firstMapping, lookup.get(42, "anime") { _, _ -> first })
        clock += 29.minutes
        assertEquals(firstMapping, lookup.get(42, "anime") { _, _ -> error("Early retry") })
        clock += 1.minutes
        assertEquals(secondMapping, lookup.get(42, "anime") { _, _ -> second })
    }

    @Test
    fun failedRefreshKeepsKnownCoordinatesAndRetriesSoon() = runTest {
        val clock = TestTimeSource()
        val lookup = SimklEpisodeMappingLookup(clock)
        assertEquals(firstMapping, lookup.get(42, "anime") { _, _ -> first })
        clock += 30.minutes
        assertEquals(firstMapping, lookup.get(42, "anime") { _, _ -> "[]" })
        clock += 59.seconds
        assertEquals(firstMapping, lookup.get(42, "anime") { _, _ -> error("Early retry") })
        clock += 1.seconds
        assertEquals(secondMapping, lookup.get(42, "anime") { _, _ -> second })
    }

    @Test
    fun malformedRowsDoNotDiscardVerifiedEpisodeCoordinates() = runTest {
        val lookup = SimklEpisodeMappingLookup()
        val response = """[null,{"episode":"not-a-number","tvdb":{"season":3,"episode":12}},
            {"episode":2,"tvdb":null},{"episode":1,"tvdb":{"season":3,"episode":13}}]"""
        assertEquals(firstMapping, lookup.get(42, "anime") { _, _ -> response })
    }

    @Test
    fun cacheEvictsLeastRecentlyUsedMapping() = runTest {
        val lookup = SimklEpisodeMappingLookup(capacity = 2)
        lookup.get(1, "anime") { _, _ -> first }
        lookup.get(2, "anime") { _, _ -> first }
        lookup.get(1, "anime") { _, _ -> error("Cache miss") }
        lookup.get(3, "anime") { _, _ -> first }
        assertEquals(firstMapping, lookup.get(1, "anime") { _, _ -> error("Hot mapping evicted") })
        assertEquals(secondMapping, lookup.get(2, "anime") { _, _ -> second })
    }

    @Test
    fun clearDoesNotAllowOldLookupToRepopulateCache() = runTest {
        val lookup = SimklEpisodeMappingLookup()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val old = async {
            lookup.get(42, "anime") { _, _ ->
                started.complete(Unit)
                finish.await()
                first
            }
        }
        started.await()
        lookup.clear()
        finish.complete(Unit)
        old.await()
        assertEquals(secondMapping, lookup.get(42, "anime") { _, _ -> second })
    }

    @Test
    fun callerCancellationPropagatesWithoutCachingAnEmptyMapping() = runTest {
        val lookup = SimklEpisodeMappingLookup()
        assertFailsWith<CancellationException> {
            lookup.get(42, "anime") { _, _ -> throw CancellationException("screen closed") }
        }
        assertEquals(firstMapping, lookup.get(42, "anime") { _, _ -> first })
    }
}
