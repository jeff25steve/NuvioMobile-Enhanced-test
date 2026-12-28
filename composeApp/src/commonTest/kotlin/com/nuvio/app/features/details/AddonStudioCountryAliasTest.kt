package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AddonStudioCountryAliasTest {
    @Test
    fun studioAndCountryArraysRetainActualProviderFacts() {
        val meta = MetaDetailsParser.parse("""{"meta":{"id":"tt0000001","type":"series","name":"Example","studios":["Example Studio","example studio","Second Studio"," "],"networks":["Example Network"],"countries":["Ireland","United Kingdom","ireland"," "]}}""")
        assertEquals(listOf("Example Studio","Second Studio"), meta.productionCompanies.map { it.name })
        assertEquals(listOf("Example Network"), meta.networks.map { it.name })
        assertEquals("Ireland, United Kingdom", meta.country)
        assertNull(meta.productionCompanies.first().tmdbId)
    }

    @Test
    fun preferredExplicitFactsWinAndStudioAliasesFillOnlyMissingNames() {
        val meta = MetaDetailsParser.parse("""{"meta":{"id":"tt0000002","type":"movie","name":"Example","productionCompanies":[{"name":"First Studio","tmdbId":123}],"studios":["First Studio","Second Studio"],"country":"Canada","countries":["Ireland"]}}""")
        assertEquals(listOf("First Studio","Second Studio"), meta.productionCompanies.map { it.name })
        assertEquals(123, meta.productionCompanies.first().tmdbId)
        assertEquals("Canada", meta.country)
    }

    @Test
    fun blankCountryAndMalformedAliasDoNotHideValidFactsOrInventIdentity() {
        val meta = MetaDetailsParser.parse("""{"meta":{"id":"tt0000003","type":"movie","name":"Example","country":" ","countries":[42,{},"Japan"],"studios":[{"name":"Example Studio","id":123},42," Second Studio "]}}""")
        assertEquals("Japan", meta.country)
        assertEquals(listOf("Second Studio"), meta.productionCompanies.map { it.name })
        assertNull(meta.productionCompanies.first().tmdbId)
    }
}

