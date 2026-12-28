package com.nuvio.app.features.addons

import kotlin.test.*

class AddonSimilarCatalogTest {
    private fun manifest(catalog: String): AddonManifest = AddonManifestParser.parse(
        "https://example.test/manifest.json",
        """{"id":"fixture","name":"Fixture","version":"1","types":["movie","series"],"resources":["catalog"],"catalogs":[$catalog]}"""
    )

    @Test fun explicitCatalogTitleIdPrefixesAreRetained() {
        val catalog=manifest("""{"type":"movie","id":"aiom.similar","name":"Similar",
            "extra":[{"name":"similar","isRequired":true}],"idPrefixes":["tt","tmdb:"]}""").catalogs.single()
        assertEquals(listOf("tt","tmdb:"),catalog.idPrefixes)
    }

    @Test fun onlyExplicitRequiredSimilarCatalogAndMatchingNamespaceAreAdmitted() {
        val fixture = manifest("""{"type":"movie","id":"aiom.similar","name":"Similar",
            "extra":[{"name":"similar","isRequired":true}],"idPrefixes":["tt","tmdb:"]}""")
        assertEquals("aiom.similar",fixture.similarCatalogFor("movie","tt0133093")?.id)
        assertEquals("aiom.similar",fixture.similarCatalogFor("movie","tmdb:603")?.id)
        assertNull(fixture.similarCatalogFor("series","tt0133093"))
        assertNull(fixture.similarCatalogFor("movie","tvdb:603"))
        assertNull(fixture.similarCatalogFor("movie","tmdb:603:1:1"))
        assertNull(fixture.similarCatalogFor("movie","tmdb:0"))
        assertNull(fixture.similarCatalogFor("movie","custom:603"))
        assertNull(fixture.similarCatalogFor("movie","tmdb:9999999999"))
        assertNull(fixture.copy(resources=emptyList()).similarCatalogFor("movie","tt0133093"))
    }

    @Test fun missingAmbiguousOrUnfulfilledCapabilityCannotTriggerRequest() {
        val rows=listOf(
            """{"type":"movie","id":"missing-prefix","extra":[{"name":"similar","isRequired":true}]}""",
            """{"type":"movie","id":"optional","idPrefixes":["tt"],"extra":[{"name":"similar"}]}""",
            """{"type":"movie","id":"duplicate","idPrefixes":["tt"],"extra":[{"name":"similar","isRequired":true},{"name":"similar","isRequired":true}]}""",
            """{"type":"movie","id":"extra-required","idPrefixes":["tt"],"extra":[{"name":"similar","isRequired":true},{"name":"genre","isRequired":true}]}""",
            """{"type":"movie","id":"restricted","idPrefixes":["tt"],"extra":[{"name":"similar","isRequired":true,"options":["tt0000001"]}]}""",
            """{"type":"movie","id":"wrong-prefix","idPrefixes":[5,{}],"extra":[{"name":"similar","isRequired":true}]}""",
            """{"type":"movie","id":"mixed-prefix","idPrefixes":["tt",5],"extra":[{"name":"similar","isRequired":true}]}""",
            """{"type":"movie","id":"malformed-options","idPrefixes":["tt"],"extra":[{"name":"similar","isRequired":true,"options":[{}]}]}""",
            """{"type":"movie","id":"..","idPrefixes":["tt"],"extra":[{"name":"similar","isRequired":true}]}""",
            """{"type":"movie","id":"path/escape","idPrefixes":["tt"],"extra":[{"name":"similar","isRequired":true}]}""",
            """{"type":"movie","id":"malformed-extra","idPrefixes":["tt"],"extra":[{"name":"similar","isRequired":true},{}]}""",
            """{"type":"movie","id":"ambiguous-boolean","idPrefixes":["tt"],"extra":[{"name":"similar","isRequired":"true"}]}"""
        )
        for (row in rows) assertNull(manifest(row).similarCatalogFor("movie","tt0133093"),row)
    }

    @Test fun restoredBlankPrefixAndOversizedRestrictionCannotAdmitRequests() {
        val base = manifest("""{"type":"movie","id":"similar","idPrefixes":["tt"],
            "extra":[{"name":"similar","isRequired":true}]}""")
        val catalog = base.catalogs.single()
        assertNull(base.copy(catalogs = listOf(catalog.copy(idPrefixes = listOf(""))))
            .similarCatalogFor("movie", "tt0133093"))
        val options = listOf("tt0133093") + (1..64).map { "tt${it.toString().padStart(7,'0')}" }
        val restricted = catalog.copy(extra = listOf(catalog.extra.single().copy(options = options)))
        assertNull(base.copy(catalogs = listOf(restricted)).similarCatalogFor("movie", "tt0133093"))
    }

    @Test fun manifestOrderAndActualMovieSeriesNamespacesAreRespected() {
        val base = manifest("""{"type":"series","id":"first","idPrefixes":["tvdb:","tvmaze:","mal:"],
            "extra":[{"name":"similar","isRequired":true},{"name":"skip","isRequired":false}]}""")
        val ordered = base.copy(catalogs = base.catalogs + base.catalogs.single().copy(id="second"))
        for (id in listOf("tvdb:81189","tvmaze:169","mal:5114"))
            assertEquals("first",ordered.similarCatalogFor("series",id)?.id)
        assertNull(ordered.similarCatalogFor("series","tvdb:81189:1:1"))
    }
}
