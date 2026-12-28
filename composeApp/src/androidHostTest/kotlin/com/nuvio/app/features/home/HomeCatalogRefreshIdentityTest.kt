package com.nuvio.app.features.home

import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonExtraProperty
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonResource
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.catalog.CatalogTarget
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeCatalogRefreshIdentityTest {
    private val url = "https://example.test/manifest.json"
    private val catalog = AddonCatalog("movie", "popular", "Popular")
    private val addon = ManagedAddon(
        manifestUrl = url,
        manifest = AddonManifest(
            id = "refresh-identity",
            name = "Catalog Addon",
            description = "",
            version = "1.0.0",
            resources = listOf(AddonResource("meta", listOf("movie"))),
            types = listOf("movie"),
            catalogs = listOf(catalog),
            transportUrl = url,
        ),
    )

    private suspend fun definition(source: ManagedAddon): HomeCatalogDefinition =
        buildHomeCatalogDefinitions(listOf(source)).single { it.key.startsWith("refresh-identity:") }

    @Test
    fun transientManifestRefreshAndFailureKeepTheSettledRowsWhileTriggersStillChange() = runTest {
        val settled = definition(addon)
        val rows = HomeSectionStore()
        val row = HomeCatalogSection(
            key = settled.key,
            title = settled.defaultTitle,
            subtitle = settled.addonName,
            addonName = settled.addonName,
            target = CatalogTarget.Addon(url, "movie", "popular"),
            items = listOf(MetaPreview("tt1", "movie", "Cached film")),
        )
        val initial = requireNotNull(rows.beginRefresh(listOf(settled.cacheKey)) { true })
        initial.record(settled.cacheKey, row)

        val refreshing = addon.copy(isRefreshing = true)
        val failed = addon.copy(errorMessage = "synthetic timeout")
        val triggerSignatures = listOf(addon, refreshing, failed).map {
            buildAddonCatalogRefreshSignature(listOf(it)).single()
        }
        // Existing settled snapshots keep their exact prior signature.
        assertEquals(triggerSignatures.first(), settled.descriptorSignature)
        assertEquals(3, triggerSignatures.toSet().size)
        for (status in listOf(refreshing, failed, addon)) {
            val current = definition(status)
            val buffer = requireNotNull(rows.beginRefresh(listOf(current.cacheKey)) { true })
            assertSame(row, buffer.snapshot()[current.cacheKey])
            assertEquals(settled.cacheKey, current.cacheKey)
        }

        // A profile clear discards the buffer even when the new owner has an identical URL.
        rows.replace(HomeSectionBuffer())
        val afterClear = requireNotNull(rows.beginRefresh(listOf(settled.cacheKey)) { true })
        assertNull(afterClear.snapshot()[settled.cacheKey])
    }

    @Test
    fun realProviderAndCatalogChangesStillInvalidateAndDisabledManifestIsNotRestored() = runTest {
        val settled = definition(addon)
        val manifest = requireNotNull(addon.manifest)
        val variants = listOf(
            addon.copy(manifestUrl = "https://other.example.test/manifest.json"),
            addon.copy(userSetName = "Renamed"),
            addon.copy(manifest = manifest.copy(version = "2.0.0")),
            addon.copy(manifest = manifest.copy(transportUrl = "https://other.example.test/manifest.json")),
            addon.copy(manifest = manifest.copy(catalogs = listOf(catalog.copy(name = "New name")))),
            addon.copy(manifest = manifest.copy(catalogs = listOf(catalog.copy(extra = listOf(AddonExtraProperty("skip")))))),
        )
        for (variant in variants) {
            assertNotEquals(settled.cacheKey, definition(variant).cacheKey)
        }
        for (variant in listOf(addon.copy(enabled = false), addon.copy(manifest = null))) {
            assertTrue(buildHomeCatalogDefinitions(listOf(variant)).none { it.key == settled.key })
        }
    }
}
