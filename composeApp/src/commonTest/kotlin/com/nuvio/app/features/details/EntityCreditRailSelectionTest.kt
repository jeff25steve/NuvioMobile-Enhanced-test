package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.TmdbEntityBrowseData
import com.nuvio.app.features.tmdb.TmdbEntityHeader
import com.nuvio.app.features.tmdb.TmdbEntityKind
import com.nuvio.app.features.tmdb.TmdbEntityMediaType
import com.nuvio.app.features.tmdb.TmdbEntityRail
import com.nuvio.app.features.tmdb.TmdbEntityRailType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class EntityCreditRailSelectionTest {
    @Test
    fun onlyLongLoadedRailsExposeLocalGridEvenWhenProviderHasMore() {
        val short = rail(TmdbEntityMediaType.MOVIE, TmdbEntityRailType.POPULAR, 7, hasMore = true)
        val long = rail(TmdbEntityMediaType.MOVIE, TmdbEntityRailType.RECENT, 8)
        val data = browse(short, long)
        assertNull(findAdmittedEntityCreditRail(data, short.creditRailKey(), true, true))
        assertSame(long, findAdmittedEntityCreditRail(data, long.creditRailKey(), true, true))
        assertSame(long.items, findAdmittedEntityCreditRail(data, long.creditRailKey(), true, true)?.items)
    }

    @Test
    fun repeatedProviderRowsDoNotCreateALongRailButExactLoadedRowsArePreserved() {
        val short = rail(TmdbEntityMediaType.MOVIE, TmdbEntityRailType.RECENT, 7)
        val repeated = short.copy(items = short.items + short.items.first().copy(name = "Duplicate label"))
        assertNull(findAdmittedEntityCreditRail(browse(repeated), repeated.creditRailKey(), true, true))
        val long = rail(TmdbEntityMediaType.MOVIE, TmdbEntityRailType.RECENT, 8)
        val longWithDuplicate = long.copy(items = long.items + long.items.first().copy())
        assertSame(longWithDuplicate.items,
            findAdmittedEntityCreditRail(browse(longWithDuplicate), longWithDuplicate.creditRailKey(), true, true)?.items)
    }

    @Test
    fun typedRailKeyNeverConflatesSameTitleIdsAcrossMoviesSeriesOrRailKind() {
        val movies = rail(TmdbEntityMediaType.MOVIE, TmdbEntityRailType.RECENT, 8)
        val series = rail(TmdbEntityMediaType.TV, TmdbEntityRailType.RECENT, 8)
        val popular = rail(TmdbEntityMediaType.TV, TmdbEntityRailType.POPULAR, 8)
        val data = browse(movies, series, popular)
        assertSame(movies, findAdmittedEntityCreditRail(data, movies.creditRailKey(), true, true))
        assertSame(series, findAdmittedEntityCreditRail(data, series.creditRailKey(), true, true))
        assertSame(popular, findAdmittedEntityCreditRail(data, popular.creditRailKey(), true, true))
        assertEquals(movies.items.first().id, series.items.first().id)
        assertNull(admitEntityCreditRailItem(data, series.creditRailKey(), series, movies.items.first(), true, true))
        assertSame(series.items.first(), admitEntityCreditRailItem(
            data, series.creditRailKey(), series, series.items.first(), true, true,
        ))
    }

    @Test
    fun duplicateTypedRailAmbiguousEvenWhenOnlyOneIsLongAndMissingKeyIsRejected() {
        val first = rail(TmdbEntityMediaType.TV, TmdbEntityRailType.RECENT, 8)
        val duplicateShort = rail(TmdbEntityMediaType.TV, TmdbEntityRailType.RECENT, 2)
        val data = browse(first, duplicateShort)
        assertNull(findAdmittedEntityCreditRail(data, first.creditRailKey(), true, true))
        assertNull(findAdmittedEntityCreditRail(data, "forged", true, true))
        assertNull(findAdmittedEntityCreditRail(data, null, true, true))
    }

    @Test
    fun revocationAndReplacementCannotReplayAnOldCurrentLookingClick() {
        val current = rail(TmdbEntityMediaType.MOVIE, TmdbEntityRailType.TOP_RATED, 8)
        val data = browse(current)
        val target = current.items[2]
        val key = current.creditRailKey()
        assertNull(findAdmittedEntityCreditRail(data, key, false, true))
        assertNull(findAdmittedEntityCreditRail(data, key, true, false))
        assertNull(admitEntityCreditRailItem(data, key, current, target, false, true))
        assertNull(admitEntityCreditRailItem(data, key, current, target, true, false))
        assertNull(admitEntityCreditRailItem(data, key, current, target.copy(), true, true))
        val replacement = current.copy(items = current.items.map { it.copy() })
        assertNull(admitEntityCreditRailItem(browse(replacement), key, current, target, true, true))
        assertSame(replacement.items[2], admitEntityCreditRailItem(
            browse(replacement), key, replacement, replacement.items[2], true, true,
        ))
    }

    @Test
    fun consentDistinguishesPublicAndCredentialledEntityBrowseSources() {
        fun allowed(
            kind: TmdbEntityKind = TmdbEntityKind.COMPANY,
            headerId: Int = 0,
            enabled: Boolean = true,
            productions: Boolean = true,
            networks: Boolean = true,
            privateViewing: Boolean = false,
            credential: Boolean = false,
        ) = entityCreditGridConsent(kind, headerId, enabled, productions, networks, privateViewing, credential)
        assertTrue(allowed())
        assertFalse(allowed(credential = true))
        assertFalse(allowed(headerId = 12))
        assertTrue(allowed(headerId = 12, credential = true))
        assertFalse(allowed(headerId = -1))
        assertFalse(allowed(enabled = false))
        assertFalse(allowed(productions = false))
        assertFalse(allowed(kind = TmdbEntityKind.NETWORK, networks = false))
        assertTrue(allowed(kind = TmdbEntityKind.NETWORK, productions = false))
        assertFalse(allowed(privateViewing = true))
        assertFalse(allowed(privateViewing = true, headerId = 12, credential = true))
    }

    private fun rail(
        media: TmdbEntityMediaType,
        kind: TmdbEntityRailType,
        count: Int,
        hasMore: Boolean = false,
    ) = TmdbEntityRail(
        mediaType = media, railType = kind,
        items = List(count) { index ->
            MetaPreview(id = "tmdb:${index + 1}", type = if (media == TmdbEntityMediaType.MOVIE) "movie" else "series", name = "Title $index")
        },
        hasMore = hasMore,
    )

    private fun browse(vararg rails: TmdbEntityRail) = TmdbEntityBrowseData(
        header = TmdbEntityHeader(0, TmdbEntityKind.COMPANY, "Fixture", null, null, null, null),
        rails = rails.toList(),
    )
}
