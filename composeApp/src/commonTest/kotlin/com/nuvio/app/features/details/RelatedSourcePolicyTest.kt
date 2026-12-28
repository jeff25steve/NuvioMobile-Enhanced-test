package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class RelatedSourcePolicyTest {
    private val base = MetaDetails("tt0000001", "movie", "Title")
    private fun rows(count: Int) = List(count) { index ->
        MetaPreview("tt${(index + 2).toString().padStart(7, '0')}", "movie", "Related $index")
    }

    @Test
    fun localAndAddonRecommendationsNeverAcquireUnverifiedTmdbProvenance() {
        val local = base.copy(moreLikeThis = rows(12))
        val addon = base.copy(moreLikeThis = rows(25))
        assertSame(local, local.withFallbackRelatedSource(true, false, false))
        assertSame(addon, addon.withFallbackRelatedSource(true, false, false))
        assertSame(addon, addon.withFallbackRelatedSource(true, true, true))
        val staleFlag = addon.copy(moreLikeThisHasMore = true)
        val normalized = staleFlag.withFallbackRelatedSource(true, false, false)
        assertEquals(addon.moreLikeThis, normalized.moreLikeThis)
        assertNull(normalized.moreLikeThisSource)
        assertFalse(normalized.moreLikeThisHasMore)
        assertSame(normalized, normalized.withFallbackRelatedSource(true, false, false))
    }

    @Test
    fun actualTmdbRecommendationsKeepSourceAndOnlyPageWithAnAvailableKey() {
        val tmdb = base.copy(moreLikeThis = rows(20), moreLikeThisSource = MoreLikeThisSource.TMDB)
        val available = tmdb.withFallbackRelatedSource(true, true, false)
        assertEquals(MoreLikeThisSource.TMDB, available.moreLikeThisSource)
        assertTrue(available.moreLikeThisHasMore)
        val unavailable = available.withFallbackRelatedSource(true, false, false)
        assertEquals(tmdb, unavailable)
        val shortPage = tmdb.copy(moreLikeThis = rows(19))
        assertFalse(shortPage.withFallbackRelatedSource(true, true, false).moreLikeThisHasMore)
    }

    @Test
    fun actualTraktAndSimklFallbacksRetainOnlyTheirOwnSupportedPagination() {
        val trakt = base.copy(moreLikeThis = rows(8), moreLikeThisSource = MoreLikeThisSource.TRAKT,
            moreLikeThisHasMore = true)
        assertSame(trakt, trakt.withFallbackRelatedSource(true, false, true))
        val unauthorized = trakt.withFallbackRelatedSource(true, true, false)
        assertEquals(MoreLikeThisSource.TRAKT, unauthorized.moreLikeThisSource)
        assertFalse(unauthorized.moreLikeThisHasMore)
        val simkl = trakt.copy(moreLikeThisSource = MoreLikeThisSource.SIMKL)
        val normalized = simkl.withFallbackRelatedSource(true, true, true)
        assertEquals(MoreLikeThisSource.SIMKL, normalized.moreLikeThisSource)
        assertFalse(normalized.moreLikeThisHasMore)
        assertEquals(simkl.moreLikeThis, normalized.moreLikeThis)
    }

    @Test
    fun disabledOrEmptyFallbackDoesNotLeaveAProviderOrPageMarker() {
        val actual = base.copy(moreLikeThis = rows(20), moreLikeThisSource = MoreLikeThisSource.TMDB,
            moreLikeThisHasMore = true)
        assertEquals(base, actual.withFallbackRelatedSource(false, true, true))
        val empty = actual.copy(moreLikeThis = emptyList())
        assertEquals(base, empty.withFallbackRelatedSource(true, true, true))
        assertSame(base, base.withFallbackRelatedSource(true, true, true))
    }
}
