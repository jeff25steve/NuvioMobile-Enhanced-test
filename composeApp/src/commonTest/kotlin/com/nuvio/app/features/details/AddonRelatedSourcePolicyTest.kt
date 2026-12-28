package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.*

class AddonRelatedSourcePolicyTest {
    private val item = MetaPreview("tmdb:604", "movie", "Other")
    private val base = MetaDetails("tmdb:603", "movie", "Fixture", moreLikeThis = listOf(item))
    @Test fun retiredAddonRowsNeverBecomeUnmarkedLocalOrTmdbRows() {
        val addon = base.copy(moreLikeThisSource = MoreLikeThisSource.ADDON, moreLikeThisHasMore = true, addonRelatedSeed = "tt0133093")
        val cleared = addon.withAddonRelatedPermission(false)
        assertTrue(cleared.moreLikeThis.isEmpty())
        assertNull(cleared.moreLikeThisSource)
        assertFalse(cleared.moreLikeThisHasMore)
        assertNull(cleared.addonRelatedSeed)
        assertSame(addon, addon.withAddonRelatedPermission(true))
        assertSame(base, base.withAddonRelatedPermission(false))
        val tmdb = base.copy(moreLikeThisSource = MoreLikeThisSource.TMDB)
        assertSame(tmdb, tmdb.withAddonRelatedPermission(false))
    }
    @Test fun addonProvenanceNeverEnablesTmdbOrTraktPaging() {
        val addon = base.copy(moreLikeThisSource = MoreLikeThisSource.ADDON, moreLikeThisHasMore = true, addonRelatedSeed = "tt0133093")
        val result = addon.withFallbackRelatedSource(enabled = true, tmdbPagingAvailable = true, traktPagingAvailable = true)
        assertEquals(MoreLikeThisSource.ADDON, result.moreLikeThisSource)
        assertFalse(result.moreLikeThisHasMore)
        assertEquals(listOf(item), result.moreLikeThis)
        assertEquals("tt0133093", result.addonRelatedSeed)
    }
}
