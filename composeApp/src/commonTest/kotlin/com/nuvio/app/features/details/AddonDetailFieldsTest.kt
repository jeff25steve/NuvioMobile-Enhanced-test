package com.nuvio.app.features.details

import kotlin.test.*

class AddonDetailFieldsTest {
    private fun parse(fields: String) = MetaDetailsParser.parse(
        """{"meta":{"id":"catalog:1","type":"series","name":"Example",$fields}}"""
    )

    @Test fun preservesProviderCreditsAndRatingsWithoutATmdbLookup() {
        val meta = parse("""
            "imdbId":"tt0903747","imdbRating":9.5,"genre":["Drama"],
            "cast":[{"name":"Actor","role":"Detective","image":"https://example.org/a.jpg"}],
            "app_extras":{"networks":[{"name":"AMC","logo":"https://example.org/amc.png"}]},
            "production_companies":[{"name":"Studio","id":123},"Studio",null,"  "],
            "seasonPosters":{"1":"https://example.org/s.jpg"},
            "videos":[{"id":"catalog:1:1:1","name":"Pilot","season":1,"number":1,"rating":8.2,"firstAired":"2008-01-20"}]
        """)
        assertEquals("catalog:1", meta.id)
        assertEquals("tt0903747", meta.imdbId)
        assertEquals("9.5", meta.imdbRating)
        assertEquals(listOf("Drama"), meta.genres)
        assertEquals(MetaPerson("Actor","Detective","https://example.org/a.jpg"), meta.cast.single())
        assertEquals(MetaCompany("AMC","https://example.org/amc.png"), meta.networks.single())
        assertEquals(MetaCompany("Studio"), meta.productionCompanies.single())
        assertEquals("https://example.org/s.jpg", meta.seasonPosters[1])
        assertEquals(1, meta.videos.single().episode)
        assertEquals(8.2, meta.videos.single().rating)
        assertEquals("2008-01-20", meta.videos.single().released)
    }

    @Test fun ignoresMalformedAliasesAndPreservesCanonicalValues() {
        val meta = parse("""
            "imdb_id":"tt0903747","imdbId":"tt1234567","imdbRating":99,
            "networks":[{"name":"AMC","logo":"file:///local.png"}],
            "productionCompanies":[{},null,1,false],
            "seasonPosters":{"1":"data:image/jpeg;base64,abc"},
            "videos":[{"id":"x","name":"A","season":1,"episode":2,"number":99,"rating":90}]
        """)
        assertEquals("tt0903747",meta.imdbId)
        assertNull(meta.imdbRating)
        assertEquals(listOf(MetaCompany("AMC")),meta.networks)
        assertTrue(meta.productionCompanies.isEmpty())
        assertTrue(meta.seasonPosters.isEmpty())
        assertEquals(2,meta.videos.single().episode)
        assertNull(meta.videos.single().rating)
    }
}
