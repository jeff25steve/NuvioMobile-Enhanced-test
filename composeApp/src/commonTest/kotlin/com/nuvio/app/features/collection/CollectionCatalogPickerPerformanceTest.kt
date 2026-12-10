package com.nuvio.app.features.collection

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class CollectionCatalogPickerPerformanceTest {
    @Test
    fun `selection identity matches addon type and catalog but ignores genre`() {
        val selected = CollectionCatalogSource(
            addonId = "addon-a",
            type = "movie",
            catalogId = "catalog-a",
            genre = "Action",
        )
        val available = AvailableCatalog(
            addonId = "addon-a",
            addonName = "Addon A",
            type = "movie",
            catalogId = "catalog-a",
            catalogName = "Catalog A",
        )

        assertEquals(selected.catalogPickerSelectionKey(), available.catalogPickerSelectionKey())
        assertNotEquals(
            selected.catalogPickerSelectionKey(),
            available.copy(catalogId = "catalog-b").catalogPickerSelectionKey(),
        )
    }

    @Test
    fun `catalog groups preserve first seen addon and per addon catalog order`() {
        val betaFirst = AvailableCatalog("beta", "Beta", "movie", "b1", "Beta One")
        val alpha = AvailableCatalog("alpha", "Alpha", "series", "a1", "Alpha One")
        val betaSecond = AvailableCatalog("beta", "Beta", "series", "b2", "Beta Two")

        val grouped = groupAvailableCatalogsByAddon(listOf(betaFirst, alpha, betaSecond))

        assertEquals(listOf("Beta", "Alpha"), grouped.keys.toList())
        assertEquals(listOf("b1", "b2"), grouped["Beta"]?.map(AvailableCatalog::catalogId))
    }
}
