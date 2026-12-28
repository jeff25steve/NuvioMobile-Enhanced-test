package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MoreLikeThisUiPolicyTest {
    @Test
    fun onlyCurrentAuthorizedAddonRailAppearsWithoutChangingExistingSources() {
        assertFalse(shouldShowRelatedRail(MoreLikeThisSource.ADDON, hasItems = true, addonAllowedAndCurrent = false))
        assertTrue(shouldShowRelatedRail(MoreLikeThisSource.ADDON, hasItems = true, addonAllowedAndCurrent = true))
        assertFalse(shouldShowRelatedRail(MoreLikeThisSource.ADDON, hasItems = false, addonAllowedAndCurrent = true))
        for (source in listOf(MoreLikeThisSource.TMDB, MoreLikeThisSource.TRAKT, MoreLikeThisSource.SIMKL, null)) {
            assertTrue(shouldShowRelatedRail(source, hasItems = true, addonAllowedAndCurrent = false))
            assertFalse(shouldShowRelatedRail(source, hasItems = false, addonAllowedAndCurrent = true))
        }
    }

    @Test
    fun addonNeverOffersPageRouteEvenIfProviderClaimsMore() {
        assertFalse(shouldOfferRelatedViewAll(MoreLikeThisSource.ADDON, hasMore = true))
        assertFalse(shouldOfferRelatedViewAll(MoreLikeThisSource.ADDON, hasMore = false))
        assertFalse(shouldOfferRelatedViewAll(null, hasMore = true))
        assertTrue(shouldOfferRelatedViewAll(MoreLikeThisSource.TMDB, hasMore = true))
        assertTrue(shouldOfferRelatedViewAll(MoreLikeThisSource.TRAKT, hasMore = true))
    }

    @Test
    fun exactDisplayedCardOnlyCanOpenItsCurrentPinnedRoute() {
        val movie = MetaPreview("tmdb:123", "movie", "Film", preferredMetaProviderKey = "provider")
        val show = MetaPreview("tmdb:123", "series", "Show", preferredMetaProviderKey = "provider")
        var checks = 0
        assertTrue(canOpenExactAddonRelatedCard(listOf(movie, show), movie) { checks++; true })
        assertFalse(canOpenExactAddonRelatedCard(listOf(movie, show), movie.copy()) { checks++; true })
        assertFalse(canOpenExactAddonRelatedCard(listOf(movie, show), show) { checks++; false })
        assertEquals(2, checks)
    }
}
