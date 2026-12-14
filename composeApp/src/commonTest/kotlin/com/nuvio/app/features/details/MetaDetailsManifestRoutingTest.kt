package com.nuvio.app.features.details

import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonResource
import com.nuvio.app.features.addons.voiceSearchProviderKey
import kotlin.test.Test
import kotlin.test.assertEquals

class MetaDetailsManifestRoutingTest {
    private fun manifest(name: String, prefix: String): AddonManifest = AddonManifest(
        id = name,
        name = name,
        description = "",
        version = "1.0.0",
        resources = listOf(
            AddonResource(
                name = "meta",
                types = listOf("series"),
                idPrefixes = listOf(prefix),
            ),
        ),
        types = listOf("series"),
        idPrefixes = listOf(prefix),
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
    fun preferredVoiceProviderSupportingOnlyOriginalCatalogIdRemainsFirst() {
        val catalogProvider = manifest("catalog", "tmdb:")
        val preferredVoiceProvider = manifest("voice", "tmdb:")
        val imdbProvider = manifest("imdb", "tt")

        val candidates = buildMetaDetailsManifestCandidates(
            manifests = listOf(imdbProvider, catalogProvider, preferredVoiceProvider),
            type = "series",
            originalId = "tmdb:12345",
            resolvedId = "tt9876543",
            preferredProviderKey = voiceSearchProviderKey(preferredVoiceProvider.transportUrl),
            catalogProviderKey = voiceSearchProviderKey(catalogProvider.transportUrl),
        )

        assertEquals(
            listOf(
                preferredVoiceProvider to "tmdb:12345",
                imdbProvider to "tt9876543",
                catalogProvider to "tmdb:12345",
            ),
            candidates.map { it.manifest to it.requestedId },
        )
    }

    @Test
    fun originalCatalogIdWinsWhenAProviderAcceptsBothOriginalAndResolvedIds() {
        val provider = AddonManifest(
            id = "dual",
            name = "Dual ID provider",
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
            transportUrl = "https://dual.example/manifest.json",
        )

        val candidates = buildMetaDetailsManifestCandidates(
            manifests = listOf(provider),
            type = "series",
            originalId = "tmdb:12345",
            resolvedId = "tt9876543",
            preferredProviderKey = null,
        )

        assertEquals(listOf("tmdb:12345"), candidates.map { it.requestedId })
    }
}
