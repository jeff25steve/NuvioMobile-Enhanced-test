package com.nuvio.app.features.details

import kotlin.test.*

class AddonStudioRefIdentityTest {
    private fun meta(fields:String): MetaDetails = MetaDetailsParser.parse(
        """{"meta":{"id":"tt0133093","type":"series","name":"Fixture",$fields}}"""
    )

    @Test fun exactTypedIdsAreAttachedOnlyToMatchingListedCompanyAndNetwork() {
        val result=meta(""""studios":["Shared Name","Studio"],"networks":["Shared Name","Network"],
            "_studioRefs":[{"name":"shared name","source":"tmdb-company","id":123},
            {"name":"Shared Name","source":"tmdb-network","id":456},
            {"name":"Studio","source":"tmdb-company","id":789},
            {"name":"Network","source":"tvdb","id":123},
            {"name":"Unlisted","source":"tmdb-company","id":101}]""")
        assertEquals(listOf("Shared Name","Studio"),result.productionCompanies.map{it.name})
        assertEquals(listOf(123,789),result.productionCompanies.map{it.tmdbId})
        assertEquals(listOf(456,null),result.networks.map{it.tmdbId})
    }

    @Test fun ambiguousInvalidOrWrongNamespaceNeverAuthorizesNewIdentity() {
        val result=meta(""""studios":["Ambiguous","Wrong Type","Malformed","String ID"],"networks":["Wrong Type"],
            "_studioRefs":[{"name":"Ambiguous","source":"tmdb-company","id":1},
            {"name":"ambiguous","source":"tmdb-company","id":2},
            {"name":"Wrong Type","source":"tmdb-network","id":3},
            {"name":"Malformed","source":"tmdb-company","id":4},
            {"name":"Malformed","source":"tmdb-company","id":0},
            {"name":"String ID","source":"tmdb-company","id":"5"}]""")
        assertTrue(result.productionCompanies.all{it.tmdbId==null})
        assertEquals(listOf(3),result.networks.map{it.tmdbId})
    }

    @Test fun existingProviderIdsAndLogosAreNeverOverwritten() {
        val result=meta(""""productionCompanies":[{"name":"Studio","tmdbId":123,"logo":"https://example.test/a.png"}],
            "studios":["Studio"],"_studioRefs":[{"name":"Studio","source":"tmdb-company","id":456}]""")
        assertEquals(MetaCompany("Studio","https://example.test/a.png",123), result.productionCompanies.single())
    }

    @Test fun oversizedReferencesFailClosedRatherThanInventingPrefixConsensus() {
        val row="""{"name":"Studio","source":"tmdb-company","id":123}"""
        val rows=List(129){row}.joinToString(",","[","]")
        val result=meta(""""studios":["Studio"],"_studioRefs":$rows""")
        assertNull(result.productionCompanies.single().tmdbId)
    }
}
