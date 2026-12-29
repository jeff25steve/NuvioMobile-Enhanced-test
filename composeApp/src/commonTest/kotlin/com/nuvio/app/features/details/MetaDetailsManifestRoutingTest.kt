package com.nuvio.app.features.details

import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonResource
import com.nuvio.app.features.addons.voiceSearchProviderKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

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
    @Test
    fun failedNativeRouteCanUseMappedProviderWithoutRepeatingOriginalRequests() = runBlocking {
        val native = manifest("native", "tmdb:")
        val dual = dualIdManifest()
        val imdb = manifest("imdb", "tt")
        val originalId = "tmdb:12345"
        val failed = buildMetaDetailsManifestCandidates(
            listOf(native, dual, imdb), "series", originalId, originalId,
            preferredProviderKey = null,
            catalogProviderKey = voiceSearchProviderKey(native.transportUrl),
        )
        var mappedCalls = 0
        val attempted = mutableListOf<MetaDetailsManifestCandidate>()
        val recovered = recoverFailedNativeMeta(
            originalId, originalId, false, failed,
            isCurrent = { true },
            resolve = { mappedCalls++; "tt9876543" },
            find = { mapped ->
                buildMetaDetailsManifestCandidates(
                    listOf(native, dual, imdb), "series", originalId, mapped,
                    preferredProviderKey = null,
                    catalogProviderKey = voiceSearchProviderKey(native.transportUrl),
                )
            },
            fetch = { candidates, _ -> attempted.addAll(candidates); "recovered" },
        )
        assertEquals(1, mappedCalls)
        assertEquals(listOf(dual to "tt9876543", imdb to "tt9876543"), attempted.map { it.manifest to it.requestedId })
        assertEquals("recovered", recovered?.result)
        assertEquals("tt9876543", recovered?.resolvedId)
    }

    @Test
    fun savedOfflineOrPreviouslyMappedRouteDoesNotCallPublicBridge() = runBlocking {
        val native = manifest("native", "tmdb:")
        val attempted = listOf(MetaDetailsManifestCandidate(native, "tmdb:12345"))
        var resolveCalls = 0
        for ((id, lookup, offline) in listOf(
            Triple("tmdb:12345", "tmdb:12345", true),
            Triple("tmdb:12345", "tt9876543", false),
            Triple("tt9876543", "tt9876543", false),
        )) {
            assertNull(recoverFailedNativeMeta(
                id, lookup, offline, attempted,
                isCurrent = { true }, resolve = { resolveCalls++; "tt9876543" },
                find = { error("must not resolve providers") },
                fetch = { _, _ -> error("must not request provider") },
            ))
        }
        assertEquals(0, resolveCalls)
    }

    @Test
    fun noNewCandidateDoesNotRepeatFailedNativeProvider() = runBlocking {
        val native = manifest("native", "tmdb:")
        val attempted = listOf(MetaDetailsManifestCandidate(native, "tmdb:12345"))
        var findCalls = 0
        assertNull(recoverFailedNativeMeta(
            "tmdb:12345", "tmdb:12345", false, attempted,
            isCurrent = { true }, resolve = { "tt9876543" },
            find = { findCalls++; attempted },
            fetch = { _, _ -> error("must not repeat request") },
        ))
        assertEquals(1, findCalls)
    }

    @Test
    fun ownerRevocationDuringBridgePreventsCandidateLookupAndDispatch() = runBlocking {
        val native = manifest("native", "tmdb:")
        val attempted = listOf(MetaDetailsManifestCandidate(native, "tmdb:12345"))
        var current = true
        assertNull(recoverFailedNativeMeta(
            "tmdb:12345", "tmdb:12345", false, attempted,
            isCurrent = { current },
            resolve = { current = false; "tt9876543" },
            find = { error("stale owner must not resolve candidates") },
            fetch = { _, _ -> error("stale owner must not dispatch") },
        ))
    }

    @Test
    fun disabledPublicBridgeDoesNotLookUpOrDispatchAnotherProvider() = runBlocking {
        val native = manifest("native", "tmdb:")
        val attempted = listOf(MetaDetailsManifestCandidate(native, "tmdb:12345"))
        assertNull(recoverFailedNativeMeta(
            "tmdb:12345", "tmdb:12345", false, attempted,
            isCurrent = { true }, resolve = { null },
            find = { error("no mapped id") },
            fetch = { _, _ -> error("no mapped id") },
        ))
    }

    @Test
    fun ownerRevocationWhileDiscoveringMappedCandidatesPreventsProviderRequest() = runBlocking {
        val native = manifest("native", "tmdb:")
        val mapped = manifest("imdb", "tt")
        val attempted = listOf(MetaDetailsManifestCandidate(native, "tmdb:12345"))
        var current = true
        assertNull(recoverFailedNativeMeta(
            "tmdb:12345", "tmdb:12345", false, attempted,
            isCurrent = { current },
            resolve = { "tt9876543" },
            find = { current = false; listOf(MetaDetailsManifestCandidate(mapped, it)) },
            fetch = { _, _ -> error("stale owner must not dispatch") },
        ))
    }

    @Test
    fun ownerRevocationWhileReadingMappedProviderRejectsItsResult() = runBlocking {
        val native = manifest("native", "tmdb:")
        val mapped = manifest("imdb", "tt")
        val attempted = listOf(MetaDetailsManifestCandidate(native, "tmdb:12345"))
        var current = true
        assertNull(recoverFailedNativeMeta(
            "tmdb:12345", "tmdb:12345", false, attempted,
            isCurrent = { current },
            resolve = { "tt9876543" },
            find = { listOf(MetaDetailsManifestCandidate(mapped, it)) },
            fetch = { _, _ -> current = false; "result" },
        ))
    }

    @Test
    fun cancellationDuringBridgePropagatesWithoutAdmission() = runBlocking {
        val native = manifest("native", "tmdb:")
        val attempted = listOf(MetaDetailsManifestCandidate(native, "tmdb:12345"))
        assertFailsWith<CancellationException> {
            recoverFailedNativeMeta(
                "tmdb:12345", "tmdb:12345", false, attempted,
                isCurrent = { true }, resolve = { throw CancellationException("retired") },
                find = { error("cancelled bridge must not resolve candidates") },
                fetch = { _, _ -> error("cancelled bridge must not dispatch") },
            )
        }
        Unit
    }
}
