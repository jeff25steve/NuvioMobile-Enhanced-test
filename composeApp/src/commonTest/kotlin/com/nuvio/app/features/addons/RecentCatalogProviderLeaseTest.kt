package com.nuvio.app.features.addons

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecentCatalogProviderLeaseTest {
    @Test
    fun exactOwnedCurrentManifestMustAdvertiseUnfilteredHomeCatalog() {
        val url = "https://example.test/configured/manifest.json"
        val manifest = AddonManifest(
            id = "fixture", name = "Fixture", description = "", version = "1.0",
            resources = emptyList(), types = listOf("movie"),
            transportUrl = url,
            catalogs = listOf(
                AddonCatalog("movie", "popular", "Popular"),
                AddonCatalog("movie", "search", "Search", listOf(AddonExtraProperty("search", isRequired = true))),
            ),
        )
        var current = true
        val lease = RecentCatalogProviderLease(listOf(ManagedAddon(manifestUrl = url, manifest = manifest))) { current }
        assertTrue(lease.allowsCatalog(url, "movie", "popular", "fixture:movie:popular"))
        assertFalse(lease.allowsCatalog(url, "series", "popular", "fixture:series:popular"))
        assertFalse(lease.allowsCatalog(url, "movie", "popular", "previous-owner:movie:popular"))
        assertFalse(lease.allowsCatalog(url, "movie", "search", "fixture:movie:search"))
        assertFalse(lease.allowsCatalog("https://example.test/other/manifest.json", "movie", "popular", "fixture:movie:popular"))
        current = false
        assertFalse(lease.isCurrent())
    }
}
