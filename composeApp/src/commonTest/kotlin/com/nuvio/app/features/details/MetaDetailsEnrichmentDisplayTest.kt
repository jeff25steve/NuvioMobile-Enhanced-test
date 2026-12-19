package com.nuvio.app.features.details

import com.nuvio.app.features.details.components.DetailProductionGroup
import com.nuvio.app.features.details.components.DetailProductionKind
import com.nuvio.app.features.details.components.detailProductionGroups
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MetaDetailsEnrichmentDisplayTest {
    @Test
    fun detailsSectionIsVisibleWhenBudgetIsTheOnlyAvailableDetail() {
        assertTrue(
            hasAdditionalInfoContent(
                MetaDetails(
                    id = "tmdb:1",
                    type = "movie",
                    name = "Budget-only movie",
                    budget = 120_000_000L,
                ),
            ),
        )
    }

    @Test
    fun detailsSectionIsVisibleWhenRevenueIsTheOnlyAvailableDetail() {
        assertTrue(
            hasAdditionalInfoContent(
                MetaDetails(
                    id = "tmdb:2",
                    type = "movie",
                    name = "Revenue-only movie",
                    revenue = 450_000_000L,
                ),
            ),
        )
    }

    @Test
    fun seriesDetailDisplaysBothNetworksAndProductionCompanies() {
        val network = MetaCompany(name = "HBO")
        val productionCompany = MetaCompany(name = "A24")

        assertEquals(
            listOf(
                DetailProductionGroup(DetailProductionKind.NETWORKS, listOf(network)),
                DetailProductionGroup(DetailProductionKind.PRODUCTION_COMPANIES, listOf(productionCompany)),
            ),
            detailProductionGroups(
                MetaDetails(
                    id = "tmdb:3",
                    type = "series",
                    name = "Example series",
                    networks = listOf(network),
                    productionCompanies = listOf(productionCompany),
                ),
            ),
        )
    }

    @Test
    fun seriesWithOnlyProductionCompaniesKeepsTheProductionCompanyGroup() {
        val productionCompany = MetaCompany(name = "A24")

        assertEquals(
            listOf(
                DetailProductionGroup(DetailProductionKind.PRODUCTION_COMPANIES, listOf(productionCompany)),
            ),
            detailProductionGroups(
                MetaDetails(
                    id = "tmdb:4",
                    type = "series",
                    name = "Example series",
                    productionCompanies = listOf(productionCompany),
                ),
            ),
        )
    }
}
