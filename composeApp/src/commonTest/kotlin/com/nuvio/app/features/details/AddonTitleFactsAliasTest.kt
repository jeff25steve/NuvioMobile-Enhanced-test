package com.nuvio.app.features.details

import kotlin.test.*

class AddonTitleFactsAliasTest {
    private fun meta(fields: String, id: String = "tmdb:603", type: String = "movie"): MetaDetails =
        MetaDetailsParser.parse("""{"meta":{"id":"$id","type":"$type","name":"Fixture",$fields}}""")

    @Test fun exactAioMetadataTitleAliasAndNumericReleaseYearAreRecovered() {
        val result = meta(""""_imdbId":"tt0133093","releaseInfo":1999""")
        assertEquals("tmdb:603", result.id)
        assertEquals("tt0133093", result.imdbId)
        assertEquals("1999", result.releaseInfo)
    }

    @Test fun blankPreferredFieldsDoNotMaskExactDocumentedAlternatives() {
        val result = meta(""""imdb_id":" ","imdbId":"","_imdbId":" tt0133093 ","releaseInfo":"","year":"1999"""")
        assertEquals("tt0133093", result.imdbId)
        assertEquals("1999", result.releaseInfo)
        assertEquals("tt0133093", meta(""""imdb_id":"","imdbId":"tt0133093","_imdbId":"tt0000000"""").imdbId)
    }

    @Test fun exactLegacyFieldsAndSeriesRangeStayAuthoritative() {
        val result = meta(""""imdb_id":"tt0133093","_imdbId":"tt0000000","releaseInfo":"1999–2001","year":2000""", type="series")
        assertEquals("tt0133093", result.imdbId)
        assertEquals("1999–2001", result.releaseInfo)
    }

    @Test fun ambiguousOrMalformedNewAliasesAreNeverAdopted() {
        val direct = meta(""""_imdbId":"tt0000000","releaseInfo":1999.5,"year":2000""", id="tt0133093")
        assertNull(direct.imdbId)
        assertNull(meta(""""_imdbId":"tt0000000"""", id="IMDB:TT0133093").imdbId)
        assertNull(direct.releaseInfo)
        assertNull(meta(""""_imdbId":"tt0133093:1:2","year":"1999-2000"""").imdbId)
        assertNull(meta(""""_imdbId":"nm1234567","year":999""").releaseInfo)
        assertNull(meta(""""imdbId":"not-an-id","_imdbId":"tt0133093"""").imdbId)
    }
}

