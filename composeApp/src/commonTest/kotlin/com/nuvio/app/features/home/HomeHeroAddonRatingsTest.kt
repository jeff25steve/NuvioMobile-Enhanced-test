package com.nuvio.app.features.home

import com.nuvio.app.features.details.MetaDetailsParser
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_AUDIENCE
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_IMDB
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TOMATOES
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeHeroAddonRatingsTest {
    private val preview = MetaPreview("tt1", "movie", "Fixture", imdbRating = "8.2")
    private val details = MetaDetailsParser.parse(
        """{"meta":{"id":"tt1","type":"movie","name":"Fixture","app_extras":{"ratings":[
            {"source":"imdb","scale":10,"value":7.1},
            {"source":"tomatoes","scale":100,"value":92},
            {"source":"tomatoesAudience","scale":100,"value":95}
        ]}}}""",
    )
    private val allSources = setOf(PROVIDER_IMDB, PROVIDER_TOMATOES, PROVIDER_AUDIENCE)

    @Test
    fun onlyConsentedCurrentOnlineDetailsSupplySeparateAddonRatings() {
        val meta = HomeHeroMeta(details = details)
        assertTrue(preview.withHeroMeta(meta, false).homeHeroAddonRatings.isEmpty())
        fun merge(meta: HomeHeroMeta, allowed: Set<String>) = preview.withHeroMeta(
            meta, false, allowedAddonRatingSources = allowed,
        )
        val hydrated = merge(meta, allSources)
        assertEquals(details.addonRatings, hydrated.homeHeroAddonRatings)
        assertTrue(hydrated.externalRatings.isEmpty())
        assertTrue(merge(meta.copy(detailsFromOffline = true), allSources).homeHeroAddonRatings.isEmpty())
        assertTrue(merge(meta.copy(details = details.copy(id = "tt2").toHomeHeroFacts()), allSources).homeHeroAddonRatings.isEmpty())
        assertTrue(merge(meta.copy(details = details.copy(type = "series").toHomeHeroFacts()), allSources).homeHeroAddonRatings.isEmpty())
        assertEquals(listOf(MetaExternalRating(PROVIDER_TOMATOES, 92.0)),
            merge(meta, setOf(PROVIDER_TOMATOES)).homeHeroAddonRatings)
        assertTrue(hydrated.withHeroMeta(meta, false).homeHeroAddonRatings.isEmpty())
    }

    @Test
    fun consentAndProviderTogglesFailClosedWithoutAffectingActualMdbRows() {
        val selected = setOf(PROVIDER_TOMATOES)
        assertEquals(selected, allowedHomeHeroAddonRatingSources(true, false, true, true, true, selected))
        assertTrue(PROVIDER_IMDB in allowedHomeHeroAddonRatingSources(true, false, true, true, false, selected))
        assertTrue(allowedHomeHeroAddonRatingSources(false, false, true, true, true, selected).isEmpty())
        assertTrue(allowedHomeHeroAddonRatingSources(true, true, true, true, true, selected).isEmpty())
        assertTrue(allowedHomeHeroAddonRatingSources(true, false, false, true, true, selected).isEmpty())
        assertTrue(allowedHomeHeroAddonRatingSources(true, false, true, false, true, selected).isEmpty())
        assertTrue(allowedHomeHeroAddonRatingSources(true, false, true, true, true, emptySet()).isEmpty())
    }

    @Test
    fun addonRowsDoNotReplaceValidNativeImdbButFillMissingScore() {
        val item = preview.withHeroMeta(HomeHeroMeta(details = details), false, allSources)
        val presentation = resolveHomeHeroRatings(item, true, false, listOf(PROVIDER_TOMATOES, PROVIDER_AUDIENCE))
        assertEquals("8.2", presentation.nativeImdb)
        assertEquals(listOf(PROVIDER_TOMATOES, PROVIDER_AUDIENCE), presentation.ratings.map { it.source })
        val noNative = resolveHomeHeroRatings(item.copy(imdbRating = "NaN"), true, false, emptyList())
        assertEquals(null, noNative.nativeImdb)
        assertEquals(7.1, noNative.ratings.single { it.source == PROVIDER_IMDB }.value)
        val disabled = resolveHomeHeroRatings(item, false, false, emptyList())
        assertEquals(null, disabled.nativeImdb)
        assertTrue(disabled.ratings.isEmpty())
    }

    @Test
    fun noAddonPresentationPreservesExistingActualRowsAndRawFallback() {
        val existing = listOf(MetaExternalRating(PROVIDER_AUDIENCE, 95.0),
            MetaExternalRating(PROVIDER_TOMATOES, 81.0))
        val item = preview.copy(externalRatings = existing)
        val actual = resolveHomeHeroRatings(item, true, true, listOf(PROVIDER_TOMATOES))
        assertEquals(null, actual.nativeImdb)
        assertEquals(existing, actual.ratings)
        val fallback = resolveHomeHeroRatings(item, true, false, emptyList())
        assertEquals("8.2", fallback.nativeImdb)
        assertTrue(fallback.ratings.isEmpty())
    }

    @Test
    fun fullActualMdbCohortCannotBeDisplacedByHigherPriorityAddon() {
        val existing = listOf(
            MetaExternalRating("tmdb", 80.0),
            MetaExternalRating("trakt", 82.0),
            MetaExternalRating(PROVIDER_TOMATOES, 81.0),
            MetaExternalRating("metacritic", 70.0),
        )
        val item = preview.withHeroMeta(HomeHeroMeta(details = details, ratings = existing), false, allSources)
        val priority = listOf(PROVIDER_IMDB, PROVIDER_AUDIENCE, "trakt", PROVIDER_TOMATOES, "tmdb", "metacritic")
        val actual = resolveHomeHeroRatings(item, true, true, priority)
        assertEquals(listOf(existing[1], existing[2], existing[0]), actual.ratings)
        assertEquals(null, actual.nativeImdb)
        val twoActual = resolveHomeHeroRatings(item.copy(externalRatings = existing.take(2)), true, true, priority)
        assertEquals(listOf(MetaExternalRating(PROVIDER_IMDB, 7.1), existing[1], existing[0]), twoActual.ratings)
    }

    @Test
    fun rawImdbReservesOneOfThreeDisplayedRatingSlots() {
        val item = preview.withHeroMeta(HomeHeroMeta(details = details), false, allSources).let {
            it.copy(homeHeroAddonRatings = it.homeHeroAddonRatings + MetaExternalRating("tmdb", 80.0))
        }
        val actual = resolveHomeHeroRatings(item, true, false, listOf("tmdb", PROVIDER_AUDIENCE, PROVIDER_TOMATOES))
        assertEquals("8.2", actual.nativeImdb)
        assertEquals(listOf("tmdb", PROVIDER_AUDIENCE), actual.ratings.map { it.source })
        assertEquals(3, actual.ratings.size + 1)
    }

    @Test
    fun actualMdbRowsWinWithoutLosingDistinctAddonSource() {
        val mdb = MetaExternalRating(PROVIDER_TOMATOES, 81.0)
        val item = preview.withHeroMeta(HomeHeroMeta(details = details, ratings = listOf(mdb)), false, allSources)
        val actual = resolveHomeHeroRatings(item, true, true, listOf(PROVIDER_AUDIENCE, PROVIDER_TOMATOES, PROVIDER_IMDB))
        assertEquals(null, actual.nativeImdb)
        assertEquals(listOf(PROVIDER_AUDIENCE, PROVIDER_TOMATOES, PROVIDER_IMDB), actual.ratings.map { it.source })
        assertEquals(mdb, actual.ratings.single { it.source == PROVIDER_TOMATOES })
        assertEquals(listOf(mdb), resolveHomeHeroRatings(item, false, true, emptyList()).ratings)
        val emptyMdb = resolveHomeHeroRatings(item.copy(externalRatings = emptyList()), true, true, emptyList())
        assertEquals("8.2", emptyMdb.nativeImdb)
        assertEquals(2, emptyMdb.ratings.size)
    }
}
