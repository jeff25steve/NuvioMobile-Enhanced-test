package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class OmdbEpisodeLookupPlanTest {
    @Test
    fun previouslyResolvedEpisodesDoNotConsumeTheWholeLookupBudget() {
        val known = (1..45).toList()
        val cached = (1..30).associateWith { 7.5 }
        val plan = planOmdbEpisodeLookups(known, emptyMap(), cached, null, 30)
        assertEquals((31..45).toList(), plan.episodes.take(15))
        assertEquals(30, plan.episodes.size)
    }

    @Test
    fun permanentMissingEpisodesCannotStarveLaterEpisodesOnEveryRefresh() {
        val known = (1..75).toList()
        val first = planOmdbEpisodeLookups(known, emptyMap(), emptyMap(), null, 30)
        assertEquals((1..30).toList(), first.episodes)
        val second = planOmdbEpisodeLookups(known, emptyMap(), emptyMap(), first.nextCursor, 30)
        assertEquals((31..60).toList(), second.episodes)
        val third = planOmdbEpisodeLookups(known, emptyMap(), emptyMap(), second.nextCursor, 30)
        assertEquals((61..75).toList() + (1..15).toList(), third.episodes)
    }

    @Test
    fun aSeasonResponseRatingDoesNotNeedAnIndividualLookupAndBudgetIsBounded() {
        val known = (1..10).toList()
        val plan = planOmdbEpisodeLookups(known, mapOf(1 to 7.0, 3 to 8.0), mapOf(2 to 7.5), 4, 3)
        assertEquals(listOf(5, 6, 7), plan.episodes)
        assertEquals(7, plan.nextCursor)
    }

    @Test
    fun cachedRatingsAreStillRefreshedWhenNoUnresolvedEpisodeRemains() {
        val known = (1..40).toList()
        val cached = known.associateWith { 8.0 }
        val first = planOmdbEpisodeLookups(known, emptyMap(), cached, null, 30)
        assertEquals((1..30).toList(), first.episodes)
        val second = planOmdbEpisodeLookups(known, emptyMap(), cached, first.nextCursor, 30)
        assertEquals((31..40).toList() + (1..20).toList(), second.episodes)
    }

    @Test
    fun leftoverRefreshBudgetRotatesEvenWhenOneEpisodeStaysUnrated() {
        val known = (1..45).toList()
        val cached = (2..45).associateWith { 8.0 }
        val first = planOmdbEpisodeLookups(known, emptyMap(), cached, null, 30)
        val second = planOmdbEpisodeLookups(known, emptyMap(), cached, first.nextCursor, 30)
        assertEquals(1, first.episodes.first())
        assertEquals(1, second.episodes.first())
        assertEquals(31, second.episodes[1])
        assertEquals(45, (first.episodes + second.episodes).distinct().size)
    }

    @Test
    fun cursorRoundTripsAndExistingCacheRemainsReadable() {
        val legacy = Json.decodeFromString<CachedOmdbSeason>("""{"ratings":{"1":7.5},"missing":[2],"fetched_at":42}""")
        assertEquals(null, legacy.lookupCursor)
        assertEquals(mapOf(1 to 7.5), legacy.ratings)
        val updated = legacy.copy(lookupCursor = 30)
        assertEquals(updated, Json.decodeFromString<CachedOmdbSeason>(Json.encodeToString(updated)))
    }
}
