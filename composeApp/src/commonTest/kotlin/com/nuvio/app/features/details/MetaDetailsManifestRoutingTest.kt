package com.nuvio.app.features.details

import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonResource
import com.nuvio.app.features.addons.voiceSearchProviderKey
import kotlin.test.Test
import kotlin.test.assertEquals

class MetaDetailsManifestRoutingTest {
    private fun manifest(name: String, vararg prefixes: String): AddonManifest = AddonManifest(
        id = name,
        name = name,
        description = "",
        version = "1.0.0",
        resources = listOf(
            AddonResource(
                name = "meta",
                types = listOf("series"),
                idPrefixes = prefixes.toList(),
            ),
        ),
        types = listOf("series"),
        idPrefixes = prefixes.toList(),
        transportUrl = "https://$name.example/manifest.json",
    )

    @Test
    fun resolvedIdProvidersAreTriedBeforeCatalogProviderFallback() {
        val catalogProvider = manifest("catalog", "tmdb:")
        val imdbProvider = manifest("imdb", "tt")
        val unrelatedProvider = manifest("unrelated", "mal:")

        val candidates = buildMetaDetailsManifestCandidates(
            manifests = listOf(catalogProvider, unrelatedProvider, imdbProvider),
            type = "series",
            originalId = "tmdb:12345",
            resolvedId = "tt9876543",
            preferredProviderKey = null,
            catalogProviderKey = voiceSearchProviderKey(catalogProvider.transportUrl),
        )

        assertEquals(
            listOf(
                imdbProvider to "tt9876543",
                catalogProvider to "tmdb:12345",
            ),
            candidates.map { it.manifest to it.requestedId },
        )
    }

    @Test
    fun catalogProviderKeepsOriginalIdButStaysBehindResolvedIdProvidersWhenItSupportsBoth() {
        val catalogProvider = manifest("catalog", "tmdb:", "tt")
        val imdbProvider = manifest("imdb", "tt")

        val candidates = buildMetaDetailsManifestCandidates(
            manifests = listOf(catalogProvider, imdbProvider),
            type = "series",
            originalId = "tmdb:12345",
            resolvedId = "tt9876543",
            preferredProviderKey = null,
            catalogProviderKey = voiceSearchProviderKey(catalogProvider.transportUrl),
        )

        assertEquals(
            listOf(
                imdbProvider to "tt9876543",
                catalogProvider to "tmdb:12345",
            ),
            candidates.map { it.manifest to it.requestedId },
        )
    }

    @Test
    fun voiceSearchPreferredProviderStillWinsAmongResolvedIdProviders() {
        val preferredProvider = manifest("preferred", "tt")
        val otherProvider = manifest("other", "tt")

        val candidates = buildMetaDetailsManifestCandidates(
            manifests = listOf(otherProvider, preferredProvider),
            type = "series",
            originalId = "tmdb:12345",
            resolvedId = "tt9876543",
            preferredProviderKey = voiceSearchProviderKey(preferredProvider.transportUrl),
            catalogProviderKey = null,
        )

        assertEquals(
            listOf(preferredProvider, otherProvider),
            candidates.map { it.manifest },
        )
        assertEquals(listOf("tt9876543", "tt9876543"), candidates.map { it.requestedId })
    }

    @Test
    fun voiceSearchPreferredProviderCanStillReceiveOriginalIdWhenItDoesNotSupportResolvedId() {
        val preferredProvider = manifest("preferred", "tmdb:")
        val otherProvider = manifest("other", "tt")

        val candidates = buildMetaDetailsManifestCandidates(
            manifests = listOf(otherProvider, preferredProvider),
            type = "series",
            originalId = "tmdb:12345",
            resolvedId = "tt9876543",
            preferredProviderKey = voiceSearchProviderKey(preferredProvider.transportUrl),
            catalogProviderKey = null,
        )

        assertEquals(
            listOf(
                preferredProvider to "tmdb:12345",
                otherProvider to "tt9876543",
            ),
            candidates.map { it.manifest to it.requestedId },
        )
    }

    @Test
    fun catalogProviderRemainsAvailableWhenNoResolvedIdProviderExists() {
        val catalogProvider = manifest("catalog", "tmdb:")

        val candidates = buildMetaDetailsManifestCandidates(
            manifests = listOf(catalogProvider),
            type = "series",
            originalId = "tmdb:12345",
            resolvedId = "tt9876543",
            preferredProviderKey = null,
            catalogProviderKey = voiceSearchProviderKey(catalogProvider.transportUrl),
        )

        assertEquals(listOf(catalogProvider to "tmdb:12345"), candidates.map { it.manifest to it.requestedId })
    }
}
