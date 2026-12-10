package com.nuvio.app.features.search

import kotlin.test.Test
import kotlin.test.assertEquals

class DiscoverCatalogChoicesTest {
    @Test
    fun buildsDistinctTypeOptionsAndSelectedCatalogsInSourceOrder() {
        val sources = listOf(
            option("movie-a", "movie"),
            option("series-a", "series"),
            option("movie-b", "movie"),
            option("anime-a", "anime"),
            option("series-b", "series"),
        )

        val choices = buildDiscoverCatalogChoices(sources, selectedType = "series")

        assertEquals(listOf("movie", "series", "anime"), choices.typeOptions)
        assertEquals(listOf("series-a", "series-b"), choices.catalogOptions.map { it.key })
    }

    @Test
    fun emptySourcesProduceEmptyChoices() {
        assertEquals(
            DiscoverCatalogChoices(emptyList(), emptyList()),
            buildDiscoverCatalogChoices(emptyList(), selectedType = "movie"),
        )
    }

    private fun option(key: String, type: String) = DiscoverCatalogOption(
        key = key,
        addonName = "Provider",
        manifestUrl = "https://example.com/manifest.json",
        type = type,
        catalogId = key,
        catalogName = key,
    )
}
