package com.nuvio.app.features.details

import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonResource
import com.nuvio.app.features.addons.voiceSearchProviderKey
import kotlin.test.Test
import kotlin.test.assertEquals

class MetaDetailsManifestRoutingTest {
    private fun manifest(name: String, prefix: String, type: String = "series"): AddonManifest = AddonManifest(
        id = name,
        name = name,
        description = "",
        version = "1.0.0",
        resources = listOf(
            AddonResource(
                name = "meta",
                types = listOf(type),
                idPrefixes = listOf(prefix),
            ),
        ),
        types = listOf(type),
        idPrefixes = listOf(prefix),
        transportUrl = "https://$name.example/manifest.json",
    )

    private fun dualIdManifest(name: String = "dual"): AddonManifest = AddonManifest(
        id = name,
        name = name,
        description = "",
        version = "1.0.0",
        resources = listOf(
            AddonResource(
                name = "meta",
                types = listOf("series"),
                idPrefixes = listOf("tmdb:", "tt"),
            ),
        ),
        types = listOf("series"),
        idPrefixes = listOf("tmdb:", "tt"),
        transportUrl = "https://$name.example/manifest.json",
    )

    @Test
    fun originatingAddonReceivesTheExactCatalogIdWhileOtherAddonsUseResolvedId() {
        val catalogProvider = manifest("catalog", "tmdb:")
        val imdbProvider = manifest("imdb", "tt")
        val unrelatedProvider = manifest("unrelated", "mal:")

        val candidates = buildMetaDetailsManifestCandidates(
            manifests = listOf(imdbProvider, unrelatedProvider, catalogProvider),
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
    fun explicitVoiceProviderStaysFirstWhileCatalogProviderRemainsLastFallback() {
        val catalogProvider = manifest("catalog", "tmdb:")
        val voiceProvider = manifest("voice", "tt")
        val otherProvider = manifest("other", "tt")
        val candidates = buildMetaDetailsManifestCandidates(
            manifests = listOf(catalogProvider, otherProvider, voiceProvider),
            type = "series",
            originalId = "tmdb:12345",
            resolvedId = "tt9876543",
            preferredProviderKey = voiceSearchProviderKey(voiceProvider.transportUrl),
            catalogProviderKey = voiceSearchProviderKey(catalogProvider.transportUrl),
        )
        assertEquals(
            listOf(voiceProvider, otherProvider, catalogProvider),
            candidates.map { it.manifest },
        )
    }

    @Test
    fun dualIdProviderUsesResolvedIdWhenItIsNotTheOriginatingCatalogProvider() {
        val provider = dualIdManifest()

        val candidates = buildMetaDetailsManifestCandidates(
            manifests = listOf(provider),
            type = "series",
            originalId = "tmdb:12345",
            resolvedId = "tt9876543",
            preferredProviderKey = null,
        )

        assertEquals(listOf("tt9876543"), candidates.map { it.requestedId })
    }

    @Test
    fun dualIdOriginatingCatalogProviderKeepsOriginalIdAsLastFallback() {
        val provider = dualIdManifest()

        val candidates = buildMetaDetailsManifestCandidates(
            manifests = listOf(provider),
            type = "series",
            originalId = "tmdb:12345",
            resolvedId = "tt9876543",
            preferredProviderKey = null,
            catalogProviderKey = voiceSearchProviderKey(provider.transportUrl),
        )

        assertEquals(listOf("tmdb:12345"), candidates.map { it.requestedId })
    }

    @Test
    fun originalIdRemainsUsableWhenTmdbResolutionDoesNotProduceAnotherId() {
        val provider = manifest("catalog", "tmdb:")

        val candidates = buildMetaDetailsManifestCandidates(
            manifests = listOf(provider),
            type = "series",
            originalId = "tmdb:12345",
            resolvedId = "tmdb:12345",
            preferredProviderKey = null,
        )

        assertEquals(listOf("tmdb:12345"), candidates.map { it.requestedId })
    }

    @Test
    fun unrelatedTmdbOnlyAddonIsNotAddedWhenAResolvedIdExists() {
        val provider = manifest("tmdb-only", "tmdb:")

        val candidates = buildMetaDetailsManifestCandidates(
            manifests = listOf(provider),
            type = "series",
            originalId = "tmdb:12345",
            resolvedId = "tt9876543",
            preferredProviderKey = null,
        )

        assertEquals(emptyList(), candidates)
    }

    @Test
    fun explicitPreferredProviderCanUseOriginalIdWhenItCannotAcceptResolvedId() {
        val catalogProvider = manifest("catalog", "tmdb:")
        val resolvedProvider = manifest("imdb", "tt")
        val preferredProvider = manifest("voice", "tmdb:")

        val candidates = buildMetaDetailsManifestCandidates(
            manifests = listOf(catalogProvider, resolvedProvider, preferredProvider),
            type = "series",
            originalId = "tmdb:12345",
            resolvedId = "tt9876543",
            preferredProviderKey = voiceSearchProviderKey(preferredProvider.transportUrl),
            catalogProviderKey = voiceSearchProviderKey(catalogProvider.transportUrl),
        )

        assertEquals(
            listOf(
                preferredProvider to "tmdb:12345",
                resolvedProvider to "tt9876543",
                catalogProvider to "tmdb:12345",
            ),
            candidates.map { it.manifest to it.requestedId },
        )
    }

    @Test
    fun moviePostersUseResolvedProviderBeforeCatalogFallback() {
        val catalogProvider = manifest("movie-catalog", "tmdb:", type = "movie")
        val imdbProvider = manifest("movie-imdb", "tt", type = "movie")

        val candidates = buildMetaDetailsManifestCandidates(
            manifests = listOf(catalogProvider, imdbProvider),
            type = "movie",
            originalId = "tmdb:67890",
            resolvedId = "tt7654321",
            preferredProviderKey = null,
            catalogProviderKey = voiceSearchProviderKey(catalogProvider.transportUrl),
        )

        assertEquals(
            listOf(
                imdbProvider to "tt7654321",
                catalogProvider to "tmdb:67890",
            ),
            candidates.map { it.manifest to it.requestedId },
        )
    }

    @Test
    fun explicitlyPreferredCatalogProviderUsesResolvedIdWhenItSupportsIt() {
        val provider = dualIdManifest()

        val candidates = buildMetaDetailsManifestCandidates(
            manifests = listOf(provider),
            type = "series",
            originalId = "tmdb:12345",
            resolvedId = "tt9876543",
            preferredProviderKey = voiceSearchProviderKey(provider.transportUrl),
            catalogProviderKey = voiceSearchProviderKey(provider.transportUrl),
        )

        assertEquals(
            listOf(provider to "tt9876543"),
            candidates.map { it.manifest to it.requestedId },
        )
    }
}
