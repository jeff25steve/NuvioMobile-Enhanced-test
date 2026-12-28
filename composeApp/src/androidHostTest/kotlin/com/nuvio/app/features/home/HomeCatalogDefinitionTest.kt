package com.nuvio.app.features.home

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonExtraProperty
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonResource
import com.nuvio.app.features.addons.ManagedAddon
import kotlinx.coroutines.test.runTest
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.home_catalog_default_title
import nuvio.composeapp.generated.resources.media_movies
import org.jetbrains.compose.resources.getString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeCatalogDefinitionTest {
    private val definition = HomeCatalogDefinition(
        key = "addon:movie:popular",
        defaultTitle = "Popular - Movie",
        catalogName = "Popular",
        addonName = "Addon",
        manifestUrl = "https://example.com/manifest.json",
        type = "movie",
        catalogId = "popular",
        supportsPagination = true,
        descriptorSignature = "signature",
    )

    @Test
    fun `cache keys are built once and copies reflect their own identity`() {
        assertSame(definition.cacheKey, definition.cacheKey)
        assertEquals("addon:movie:popular|signature", definition.cacheKey)
        assertEquals("new|signature", definition.copy(key = "new").cacheKey)
        assertEquals("addon:movie:popular|changed", definition.copy(descriptorSignature = "changed").cacheKey)
    }

    @Test
    fun `each eligible catalog starts from the same manifest and the first eligible duplicate wins`() = runTest {
        val url = "https://example.test/manifest.json"
        val first = AddonCatalog(type = "movie", id = "first", name = "First")
        val second = first.copy(id = "second", name = "Second")
        val required = first.copy(extra = listOf(AddonExtraProperty(name = "genre", isRequired = true)))
        val manifest = AddonManifest(
            id = "prefix-test",
            name = "Catalog Addon",
            description = "Shared description",
            version = "1.0.0",
            resources = listOf(AddonResource(name = "meta", types = listOf("movie"))),
            types = listOf("movie"),
            catalogs = listOf(required, first, second, first.copy(name = "Duplicate")),
            transportUrl = url,
        )
        val addon = ManagedAddon(manifestUrl = url, manifest = manifest)
        val rows = buildHomeCatalogDefinitions(listOf(addon)).filter { it.key.startsWith("prefix-test:") }
        assertEquals(listOf("First", "Second"), rows.map { it.catalogName })
        for ((index, catalog) in listOf(first, second).withIndex()) {
            val single = addon.copy(manifest = manifest.copy(catalogs = listOf(catalog)))
            assertEquals(buildAddonCatalogRefreshSignature(listOf(single)).single(), rows[index].descriptorSignature)
        }
    }

    @Test
    fun `shows the type suffix by default`() {
        assertEquals("Popular - Movie", definition.titleFor(showCatalogType = true))
    }

    @Test
    fun `omits the type suffix when disabled`() {
        assertEquals("Popular", definition.titleFor(showCatalogType = false))
    }

    @Test
    fun `builds localized titles and omits catalogs with required configuration`() = runTest {
        val manifestUrl = "https://example.test/manifest.json"
        val addon = ManagedAddon(
            manifestUrl = manifestUrl,
            manifest = AddonManifest(
                id = "catalog-addon",
                name = "Catalog Addon",
                description = "",
                version = "1.0.0",
                resources = listOf(AddonResource(name = "meta", types = listOf("movie", "series"))),
                types = listOf("movie", "series"),
                catalogs = listOf(
                    AddonCatalog(type = "movie", id = "popular", name = "Popular"),
                    AddonCatalog(
                        type = "series",
                        id = "by-genre",
                        name = "By genre",
                        extra = listOf(AddonExtraProperty(name = "genre", isRequired = true)),
                    ),
                ),
                transportUrl = manifestUrl,
            ),
        )

        val expectedTitle = getString(
            Res.string.home_catalog_default_title,
            "Popular",
            getString(Res.string.media_movies),
        )
        val definitions = buildHomeCatalogDefinitions(listOf(addon))
        val popular = definitions.single { it.key == "catalog-addon:movie:popular" }

        assertEquals(expectedTitle, popular.defaultTitle)
        assertEquals("Popular", popular.titleFor(showCatalogType = false))
        assertFalse(definitions.any { it.key == "catalog-addon:series:by-genre" })
    }

    @Test
    fun `addon refresh signature tracks unresolved terminal and loaded manifest states`() {
        val pendingAddon = ManagedAddon(
            manifestUrl = "https://example.test/manifest.json",
            isRefreshing = true,
        )
        val failedAddon = pendingAddon.copy(
            isRefreshing = false,
            errorMessage = "Timed out",
        )
        val loadedAddon = pendingAddon.copy(
            manifest = AddonManifest(
                id = "addon",
                name = "Addon",
                description = "",
                version = "1.0.0",
                resources = listOf(AddonResource(name = "meta", types = listOf("movie"))),
                types = listOf("movie"),
                catalogs = emptyList(),
                transportUrl = pendingAddon.manifestUrl,
            ),
            isRefreshing = false,
        )

        val pendingSignature = buildAddonCatalogRefreshSignature(listOf(pendingAddon))
        val failedSignature = buildAddonCatalogRefreshSignature(listOf(failedAddon))
        val loadedSignature = buildAddonCatalogRefreshSignature(listOf(loadedAddon))

        assertTrue(pendingSignature.isNotEmpty())
        assertNotEquals(pendingSignature, failedSignature)
        assertNotEquals(pendingSignature, loadedSignature)
        assertNotEquals(failedSignature, loadedSignature)
    }
}
