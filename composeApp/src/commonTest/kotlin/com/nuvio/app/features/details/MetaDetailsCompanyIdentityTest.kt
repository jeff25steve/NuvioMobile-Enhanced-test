package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MetaDetailsCompanyIdentityTest {
    @Test fun preservesExplicitProductionNamesakesWithoutTransferringAmbiguousLogos() {
        val parsed = MetaDetailsParser.parse("""
            {"meta":{"id":"tt1234567","type":"movie","name":"Fixture",
             "productionCompanies":[
               {"name":"North Studio","tmdbId":101},
               {"name":"Separate Studio","tmdbId":303},
               {"name":"north studio","id":999,"logo":"https://logos.example/ambiguous.png"}],
             "production_companies":[
               {"name":"NORTH STUDIO","tmdb_id":202,"logo":"https://logos.example/second.png"}],
             "app_extras":{"productionCompanies":[
               {"name":"North Studio","tmdb_id":202,"logo":"https://logos.example/second-later.png"}]},
             "studios":["North Studio","Other Studio"]}}
        """.trimIndent())
        assertEquals(listOf(101,303,202,null), parsed.productionCompanies.map { it.tmdbId })
        assertEquals(listOf("North Studio","Separate Studio","NORTH STUDIO","Other Studio"),
            parsed.productionCompanies.map { it.name })
        assertNull(parsed.productionCompanies[0].logo)
        assertEquals("https://logos.example/second.png", parsed.productionCompanies[2].logo)
    }

    @Test fun sameNamedNetworksKeepExactIdsAndOnlyTheirOwnLaterArtwork() {
        val parsed = MetaDetailsParser.parse("""
            {"meta":{"id":"tt1234567","type":"series","name":"Fixture",
             "networks":[
               {"name":"City","tmdbId":10},
               {"name":"CITY","tmdb_id":20,"logo":"https://logos.example/twenty.png"},
               {"name":"City","logo":"https://logos.example/untyped.png"}],
             "productionCompanies":[{"name":"City","tmdbId":90}],
             "app_extras":{"networks":[
               {"name":"City","tmdbId":10,"logoUrl":"https://logos.example/ten.png"}]},
             "_studioRefs":[{"name":"City","source":"tmdb-network","id":30}]}}
        """.trimIndent())
        assertEquals(listOf(10,20), parsed.networks.map { it.tmdbId })
        assertEquals(listOf("https://logos.example/ten.png","https://logos.example/twenty.png"),
            parsed.networks.map { it.logo })
        assertEquals(90, parsed.productionCompanies.single().tmdbId)
    }

    @Test fun retainsExistingUnambiguousAliasOrderArtworkAndTypedRefs() {
        val parsed = MetaDetailsParser.parse("""
            {"meta":{"id":"tt1234567","type":"movie","name":"Fixture",
             "productionCompanies":[
               {"name":"One","id":999,"logo":"https://logos.example/legacy.png"},
               {"name":"Opaque only","id":222},
               {"name":"Explicit","tmdbId":73}],
             "production_companies":[{"name":" one ","tmdb_id":45},
               {"name":"Explicit","tmdb_id":73,"logo":"https://logos.example/explicit.png"}],
             "studios":["ONE","Typed","Ambiguous"],
             "_studioRefs":[{"name":"Typed","source":"tmdb-company","id":81},
               {"name":"Ambiguous","source":"tmdb-company","id":82},
               {"name":"Ambiguous","source":"tmdb-company","id":83},
               {"name":"Opaque only","source":"tmdb-network","id":999}]}}
        """.trimIndent())
        assertEquals(listOf("One","Opaque only","Explicit","Typed","Ambiguous"),
            parsed.productionCompanies.map { it.name })
        assertEquals(listOf(45,null,73,81,null), parsed.productionCompanies.map { it.tmdbId })
        assertEquals("https://logos.example/legacy.png", parsed.productionCompanies[0].logo)
        assertEquals("https://logos.example/explicit.png", parsed.productionCompanies[2].logo)
    }

    @Test fun genericOrInvalidIdsDoNotBecomeTrustedNamesakesAndUnsafeLogoIsRejected() {
        val parsed = MetaDetailsParser.parse("""
            {"meta":{"id":"tt1234567","type":"series","name":"Fixture",
             "networks":[{"name":"Only","id":1,"tmdbId":-1,"logo":"https://user:pass@logos.example/bad.png"},
                         {"name":"ONLY","id":2,"tmdb_id":0},
                         {"name":"Other","logoUrl":"http://logos.example/insecure.png"}]}}
        """.trimIndent())
        assertEquals(listOf("Only","Other"), parsed.networks.map { it.name })
        assertEquals(listOf(null,null), parsed.networks.map { it.tmdbId })
        assertEquals(listOf(null,null), parsed.networks.map { it.logo })
    }

    @Test fun explicitNamesakesRetainIdsDespiteCompetingTypedStudioRefs() {
        val parsed = MetaDetailsParser.parse("""
            {"meta":{"id":"tt1234567","type":"series","name":"Fixture",
             "productionCompanies":[
               {"name":"Shared","tmdbId":101},
               {"name":"SHARED","tmdb_id":202,"logo":"https://logos.example/company-two.png"},
               {"name":"Shared","logo":"https://logos.example/ambiguous-company.png"},
               {"name":"Unique","tmdb_id":303}],
             "networks":[
               {"name":"Shared","tmdbId":404},
               {"name":"SHARED","tmdb_id":505,"logo":"https://logos.example/network-two.png"}],
             "studios":["Shared","Plain"],
             "_studioRefs":[
               {"name":"Shared","source":"tmdb-company","id":202},
               {"name":"Shared","source":"tmdb-company","id":606},
               {"name":"Shared","source":"tmdb-network","id":707},
               {"name":"Unique","source":"tmdb-company","id":808},
               {"name":"Plain","source":"tmdb-company","id":909},
               {"name":"Plain","source":"tmdb-network","id":919}]}}
        """.trimIndent())
        assertEquals(listOf(101,202,303,909), parsed.productionCompanies.map { it.tmdbId })
        assertEquals(listOf(404,505), parsed.networks.map { it.tmdbId })
        assertNull(parsed.productionCompanies[0].logo)
        assertEquals("https://logos.example/company-two.png", parsed.productionCompanies[1].logo)
        assertNull(parsed.networks[0].logo)
        assertEquals("https://logos.example/network-two.png", parsed.networks[1].logo)
    }
}
