package com.nuvio.app.features.details.components

import com.nuvio.app.features.details.MetaExternalRating
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DetailOverallRatingPresentationTest {
    private val raw = "8.4"
    private val imdb = MetaExternalRating("imdb", 8.1)
    private val tomatoes = MetaExternalRating("tomatoes", 91.0, isCertified = true)
    private val trakt = MetaExternalRating("trakt", 82.0)
    private val tmdb = MetaExternalRating("tmdb", 79.0)
    private val order = listOf("tomatoes", "imdb", "trakt", "tmdb")

    @Test
    fun keylessAddonOtherSourcesFillRowWithoutDuplicatingValidNativeImdb() {
        val result = resolveDetailOverallRatings(
            raw, listOf(imdb, tmdb, tomatoes), emptyList(), true, true,
            false, emptySet(), order,
        )
        assertEquals("8.4", result.nativeImdb)
        assertEquals(listOf(tomatoes, tmdb), result.ratings)
    }

    @Test
    fun addonImdbCanSupplyMissingNativeImdbButNeverInvalidRaw() {
        val result = resolveDetailOverallRatings(
            "11", listOf(imdb), emptyList(), true, true, false, emptySet(), order,
        )
        assertNull(result.nativeImdb)
        assertEquals(listOf(imdb), result.ratings)
    }

    @Test
    fun activeMdbListActualSourcesWinAndEnabledMissingAddonSourcesFillInUserOrder() {
        val actualImdb = MetaExternalRating("imdb", 7.9)
        val result = resolveDetailOverallRatings(
            raw, listOf(imdb, tomatoes, tmdb), listOf(trakt, actualImdb), true, true,
            true, setOf("imdb", "tomatoes", "trakt"), order,
        )
        assertNull(result.nativeImdb)
        assertEquals(listOf(tomatoes, actualImdb, trakt), result.ratings)
    }

    @Test
    fun activeMissingImdbUsesAuthorizedAddonButNeverStandardNativeFallback() {
        val fromAddon = resolveDetailOverallRatings(raw, listOf(imdb), listOf(trakt), true, true,
            true, setOf("imdb", "trakt"), order)
        assertNull(fromAddon.nativeImdb)
        assertEquals(listOf(imdb, trakt), fromAddon.ratings)
        val fromRaw = resolveDetailOverallRatings(raw, emptyList(), listOf(trakt), true, true,
            true, setOf("imdb", "trakt"), order)
        assertNull(fromRaw.nativeImdb)
        assertEquals(listOf(trakt), fromRaw.ratings)
        val noProviderResults = resolveDetailOverallRatings(raw, emptyList(), emptyList(), true, false,
            true, setOf("imdb"), order)
        assertNull(noProviderResults.nativeImdb)
        assertEquals(emptyList(), noProviderResults.ratings)
        val disabledImdb = resolveDetailOverallRatings(raw, listOf(imdb), listOf(imdb, trakt), true, true,
            true, setOf("trakt"), order)
        assertNull(disabledImdb.nativeImdb)
        assertEquals(listOf(trakt), disabledImdb.ratings)
    }

    @Test
    fun disabledStandardRatingsOrKeylessConsentDoesNotOverrideMdbListSettings() {
        val standardOff = resolveDetailOverallRatings(raw, listOf(tomatoes, imdb), listOf(trakt),
            false, true, true, setOf("imdb", "trakt", "tomatoes"), order)
        assertNull(standardOff.nativeImdb)
        assertEquals(listOf(trakt), standardOff.ratings)

        val noAddonConsent = resolveDetailOverallRatings(raw, listOf(tomatoes), emptyList(),
            true, false, false, emptySet(), order)
        assertEquals("8.4", noAddonConsent.nativeImdb)
        assertEquals(emptyList(), noAddonConsent.ratings)
    }

    @Test
    fun activeActualDuplicateKeepsExistingOrderedProviderSelectionAndIgnoresUnknownNonfinite() {
        val latestImdb = MetaExternalRating("imdb", 7.8)
        val result = resolveDetailOverallRatings(raw,
            listOf(MetaExternalRating("unknown", 80.0), MetaExternalRating("tomatoes", Double.POSITIVE_INFINITY)),
            listOf(imdb, latestImdb, trakt), true, true, true, setOf("imdb", "trakt", "tomatoes"), order)
        assertNull(result.nativeImdb)
        assertEquals(listOf(latestImdb, trakt), result.ratings)
    }
}

