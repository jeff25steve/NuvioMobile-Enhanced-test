package com.nuvio.app.features.details.components

import com.nuvio.app.features.details.MetaCompany
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsParser
import com.nuvio.app.features.details.MetaVideo
import kotlin.test.Test
import kotlin.test.assertEquals

class DetailProductionGroupsTest {
    private val production = listOf(MetaCompany("Synthetic production"))
    private val networks = listOf(MetaCompany("Synthetic network"))
    private fun meta(type: String) = MetaDetails(
        id = "fixture", type = type, name = "Synthetic", productionCompanies = production, networks = networks,
    )
    private val both = listOf(
        DetailProductionGroup(DetailProductionKind.NETWORKS, networks),
        DetailProductionGroup(DetailProductionKind.PRODUCTION_COMPANIES, production),
    )

    @Test
    fun knownSeriesAliasesKeepBothGroupsEvenBeforeEpisodesAreAvailable() {
        for (type in listOf("series", "tv", "show", "tvshow", " SERIES ", "TV")) {
            assertEquals(both, detailProductionGroups(meta(type)), "Series type $type")
        }
    }

    @Test
    fun parsedUnnumberedTvMetadataKeepsItsNetworkAndProduction() {
        val parsed = MetaDetailsParser.parse(
            """{"id":"fixture","type":"tv","name":"Synthetic",
                "productionCompanies":[{"name":"Synthetic production"}],
                "networks":[{"name":"Synthetic network"}]}""",
        )
        assertEquals("tv", parsed.type)
        assertEquals(emptyList(), parsed.videos)
        assertEquals(both, detailProductionGroups(parsed))
    }

    @Test
    fun movieFallbackAndExistingEpisodeCoordinateInferenceStayUnchanged() {
        assertEquals(listOf(DetailProductionGroup(DetailProductionKind.PRODUCTION_COMPANIES, production)),
            detailProductionGroups(meta("movie")))
        assertEquals(listOf(DetailProductionGroup(DetailProductionKind.NETWORKS, networks)),
            detailProductionGroups(meta("movie").copy(productionCompanies = emptyList())))
        assertEquals(both, detailProductionGroups(meta("anime").copy(videos = listOf(MetaVideo("ep", "Episode", season = 1, episode = 1)))))
    }
}
