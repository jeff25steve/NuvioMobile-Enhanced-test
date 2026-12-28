package com.nuvio.app.features.home

import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionCatalogSource
import com.nuvio.app.features.collection.CollectionFolder
import com.nuvio.app.features.collection.CollectionSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class HomeRepositoryProjectionTest {

    @Test
    fun `collection hero sources preserve order and stop at the requested limit`() {
        val first = CollectionSource(addonId = "addon-one", type = "movie", catalogId = "first")
        val second = CollectionSource(addonId = "addon-one", type = "movie", catalogId = "second")
        val ignoredLegacySource = CollectionCatalogSource(
            addonId = "addon-one",
            type = "movie",
            catalogId = "legacy-ignored",
        )
        val catalogFallback = CollectionCatalogSource(
            addonId = "addon-two",
            type = "series",
            catalogId = "third",
            genre = "none",
        )
        val laterSource = CollectionSource(provider = "tmdb", tmdbId = 42, title = "Later source")
        val collections = listOf(
            Collection(
                id = "collection-one",
                title = "First collection",
                folders = listOf(
                    CollectionFolder(
                        id = "folder-one",
                        title = "First folder",
                        sources = listOf(first, second),
                        catalogSources = listOf(ignoredLegacySource),
                    ),
                    CollectionFolder(
                        id = "folder-two",
                        title = "Legacy folder",
                        catalogSources = listOf(catalogFallback),
                    ),
                ),
            ),
            Collection(
                id = "collection-two",
                title = "Second collection",
                folders = listOf(
                    CollectionFolder(
                        id = "folder-three",
                        title = "Later folder",
                        sources = listOf(laterSource),
                    ),
                ),
            ),
        )

        val result = firstCollectionHeroSources(collections, limit = 3)

        assertEquals(
            listOf(
                first,
                second,
                CollectionSource(
                    provider = "addon",
                    addonId = "addon-two",
                    type = "series",
                    catalogId = "third",
                    genre = null,
                ),
            ),
            result,
        )
    }

    @Test
    fun `collection hero source selection returns empty for a zero limit`() {
        val collection = Collection(
            id = "collection",
            title = "Collection",
            folders = listOf(
                CollectionFolder(
                    id = "folder",
                    title = "Folder",
                    sources = listOf(CollectionSource(addonId = "addon", type = "movie", catalogId = "catalog")),
                ),
            ),
        )

        assertEquals(emptyList(), firstCollectionHeroSources(listOf(collection), limit = 0))
    }

    @Test
    fun `hero candidate collection preserves order and first duplicate`() {
        val firstDefinition = definition("first")
        val secondDefinition = definition("second")
        val disabledDefinition = definition("disabled")

        val firstMovie = MetaPreview(id = "shared", type = "movie", name = "First copy")
        val laterMovieDuplicate = MetaPreview(id = "shared", type = "movie", name = "Later copy")
        val sameIdDifferentType = MetaPreview(id = "shared", type = "series", name = "Series")
        val secondMovie = MetaPreview(id = "second", type = "movie", name = "Second")
        val disabledMovie = MetaPreview(id = "disabled", type = "movie", name = "Disabled")

        val sections = mapOf(
            firstDefinition.cacheKey to section("first", listOf(firstMovie)),
            secondDefinition.cacheKey to section(
                "second",
                listOf(laterMovieDuplicate, sameIdDifferentType, secondMovie),
            ),
            disabledDefinition.cacheKey to section("disabled", listOf(disabledMovie)),
        )
        val preferences = mapOf(
            // A disabled row may still be selected as a hero source; preserve that behavior.
            firstDefinition.key to preference(enabled = false, heroSourceEnabled = true),
            secondDefinition.key to preference(enabled = true, heroSourceEnabled = true),
            disabledDefinition.key to preference(enabled = true, heroSourceEnabled = false),
        )
        val requestedDefinitions = mutableListOf<String>()

        val result = collectDistinctHomeHeroItems(
            definitions = listOf(firstDefinition, secondDefinition, disabledDefinition),
            preferences = preferences,
            sectionForDefinition = { definition ->
                requestedDefinitions += definition.key
                sections[definition.cacheKey]
            },
        )

        assertEquals(listOf(firstMovie, sameIdDifferentType, secondMovie), result)
        assertEquals(listOf(firstDefinition.key, secondDefinition.key), requestedDefinitions)
    }

    @Test
    fun `retained hero items match refreshed catalog items by stable media identity`() {
        val retained = MetaPreview(
            id = "movie-1",
            type = "movie",
            name = "Old title",
            poster = "https://example.com/old-poster.jpg",
        )
        val refreshed = MetaPreview(
            id = "movie-1",
            type = "movie",
            name = "Updated title",
            poster = "https://example.com/new-poster.jpg",
        )
        val differentType = refreshed.copy(type = "series")
        val differentId = refreshed.copy(id = "movie-2")

        assertEquals(true, listOf(retained).allComeFrom(listOf(refreshed)))
        assertEquals(false, listOf(retained).allComeFrom(listOf(differentType)))
        assertEquals(false, listOf(retained).allComeFrom(listOf(differentId)))
    }

    @Test
    fun `catalog order keeps tied rows and missing preferences in encounter order`() {
        val missing = definition("missing")
        val highest = definition("highest")
        val bottom = definition("bottom")
        val top = definition("top")
        val equal = definition("equal")
        val duplicate = equal.copy(defaultTitle = "Another row")
        val normal = definition("normal")
        val preference = preference(enabled = true, heroSourceEnabled = true)
        val snapshot = HomeCatalogSettingsSnapshot(
            heroEnabled = true,
            heroStyle = HomeHeroStyle.FULL_BLEED,
            showCatalogType = true,
            hideUnreleasedContent = false,
            preferences = mapOf(
                "bottom" to preference.copy(order = Int.MIN_VALUE, rowPlacement = HomeCatalogRowPlacement.PINNED_BOTTOM),
                "top" to preference.copy(order = Int.MAX_VALUE, rowPlacement = HomeCatalogRowPlacement.PINNED_TOP),
                "equal" to preference.copy(order = Int.MIN_VALUE, rowPlacement = HomeCatalogRowPlacement.PINNED_POSITION),
                "normal" to preference.copy(order = Int.MIN_VALUE),
                "highest" to preference.copy(order = Int.MAX_VALUE),
            ),
        )
        val input = listOf(missing, bottom, highest, equal, top, normal, duplicate)
        val ordered = orderHomeCatalogDefinitions(input, snapshot)
        assertEquals(listOf(top, equal, normal, duplicate, missing, highest, bottom), ordered)
        assertSame(ordered, orderHomeCatalogDefinitions(ordered, snapshot))
        assertSame(missing, input.first())
    }

    @Test
    fun `collection top pin takes precedence over bottom placement without dropping duplicates`() {
        val normal = HomeCatalogSettingsItem("normal", "Normal", "Addon", order = Int.MIN_VALUE)
        val bottom = normal.copy(key = "bottom", rowPlacement = HomeCatalogRowPlacement.PINNED_BOTTOM)
        val collection = bottom.copy(key = "collection", isCollection = true, isPinnedToTop = true, order = Int.MAX_VALUE)
        val top = normal.copy(key = "top", rowPlacement = HomeCatalogRowPlacement.PINNED_TOP)
        val input = listOf(bottom, normal, collection, top, bottom)
        val ordered = orderHomeCatalogSettingsItems(input)
        assertEquals(listOf(top, collection, normal, bottom, bottom), ordered)
        assertSame(ordered, orderHomeCatalogSettingsItems(ordered))
        assertSame(bottom, input.first())
    }

    private fun definition(key: String) = HomeCatalogDefinition(
        key = key,
        defaultTitle = key,
        catalogName = key,
        addonName = "Addon",
        manifestUrl = "https://example.com/manifest.json",
        type = "movie",
        catalogId = key,
        supportsPagination = false,
        descriptorSignature = "signature-$key",
    )

    private fun preference(
        enabled: Boolean,
        heroSourceEnabled: Boolean,
    ) = HomeCatalogPreference(
        customTitle = "",
        enabled = enabled,
        heroSourceEnabled = heroSourceEnabled,
        order = 0,
    )

    private fun section(
        key: String,
        items: List<MetaPreview>,
    ) = HomeCatalogSection(
        key = key,
        title = key,
        subtitle = "Addon",
        addonName = "Addon",
        target = CatalogTarget.Addon(
            manifestUrl = "https://example.com/manifest.json",
            contentType = "movie",
            catalogId = key,
            supportsPagination = false,
        ),
        items = items,
    )
}
