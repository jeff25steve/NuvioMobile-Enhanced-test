package com.nuvio.app.features.details.components

import com.nuvio.app.features.details.MetaCompany
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DetailProductionChipProjectionTest {
    @Test
    fun moviesKeepOriginalLogoPriorityThenExposeEveryRemainingCompany() {
        val companies = List(12) { index ->
            MetaCompany("Company $index", logo = if (index % 2 == 0) null else "https://example.test/$index.png", tmdbId = index + 1)
        }
        val projection = detailProductionChipProjection("movie", companies)
        val expected = companies.sortedBy { it.logo.isNullOrBlank() }
        assertEquals(expected.take(6), projection.primary)
        assertEquals(expected.drop(6), projection.overflow)
        assertEquals(expected, projection.primary + projection.overflow)
    }

    @Test
    fun seriesRetainsExactProviderOrderWithoutHardTruncation() {
        val networks = List(1_000) { index -> MetaCompany("Network $index", tmdbId = index + 1) }
        val projection = detailProductionChipProjection("series", networks)
        assertEquals(networks.take(6), projection.primary)
        assertEquals(networks.drop(6), projection.overflow)
        assertEquals(networks, projection.primary + projection.overflow)
    }

    @Test
    fun sixOrFewerCompaniesRequireNoExpansion() {
        for (size in 0..6) {
            val companies = List(size) { MetaCompany("Company $it") }
            val projection = detailProductionChipProjection("series", companies)
            assertEquals(companies, projection.primary)
            assertTrue(projection.overflow.isEmpty())
        }
    }
}
