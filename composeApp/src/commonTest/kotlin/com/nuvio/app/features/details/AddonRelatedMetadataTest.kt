package com.nuvio.app.features.details

import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonExtraProperty
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonPersonMetaLease
import com.nuvio.app.features.addons.AddonResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class AddonRelatedMetadataTest {
    private val request = "tmdb:603"
    private val supplied = AddonManifest(
        id = "fixture", name = "Fixture", description = "", version = "1",
        resources = listOf(AddonResource("catalog", listOf("movie", "series"), emptyList())),
        types = listOf("movie", "series"), idPrefixes = emptyList(),
        catalogs = listOf(AddonCatalog("movie", "aiom.similar", "Similar",
            extra = listOf(AddonExtraProperty("similar", isRequired = true)), idPrefixes = listOf("tmdb:"))),
        transportUrl = "https://example.test/manifest.json",
    )
    private val payload = """{"metas":[{"id":"tmdb:604","type":"movie","name":"Other"}]}"""
    private class State {
        var current = true
        var installed = true
        var allowed = true
        val owner = MetadataAccessOwner("fixture-owner") { action -> if (current) { action(); true } else false }
    }

    @Test fun exactSelectedRouteWinsAndOnlyVerifiedImdbCanSupplyFallbackSeed() {
        val native = MetaDetails(id = "tmdb:603", type = "movie", name = "Fixture", imdbId = "tt0133093")
        assertEquals(listOf("tmdb:603", "tt0133093"), native.exactAddonRelatedSeeds("tt0133093"))
        assertEquals(setOf("tmdb:603", "tt0133093"), native.exactAddonRelatedExclusions("tt0133093"))
        val opaque = native.copy(id = "custom:film")
        assertEquals(listOf("tt0133093"), opaque.exactAddonRelatedSeeds("tt0133093"))
        assertTrue(opaque.exactAddonRelatedSeeds("tt0000001").isEmpty())
        assertTrue(native.exactAddonRelatedSeeds("tmdb:604").isEmpty())
        assertTrue(native.exactAddonRelatedSeeds("tt0000001").isEmpty())
        assertTrue(native.copy(id = "tt0133093", imdbId = "tt0000001").exactAddonRelatedSeeds("tt0133093").isEmpty())
        assertTrue(native.copy(id = "tmdb:603:1:1", imdbId = null).exactAddonRelatedSeeds("tmdb:603:1:1").isEmpty())
    }

    @Test fun exactVerifiedAliasCanSelectOneAdvertisedCatalogWithoutRequestCascade() = runBlocking {
        val state = State()
        val imdbOnly = supplied.copy(catalogs = supplied.catalogs.map { it.copy(idPrefixes = listOf("tt")) })
        val seeds = listOf(request, "tt0133093")
        val captures = mutableListOf<String>()
        val dispatched = mutableListOf<String>()
        suspend fun run(manifest: AddonManifest, fail: Boolean = false) =
            loadAddonSimilarCatalog("movie", seeds, emptySet(), state.owner, { state.allowed },
                { _, id ->
                    captures += id
                    AddonPersonMetaLease(manifest) { state.installed }
                }) { _, _, id, admission ->
                assertTrue(admission())
                dispatched += id
                if (fail) null else payload
            }
        assertEquals(request, assertNotNull(run(supplied)).exactTitleId)
        assertEquals(listOf(request), captures)
        assertEquals(listOf(request), dispatched)
        captures.clear(); dispatched.clear()
        assertEquals("tt0133093", assertNotNull(run(imdbOnly)).exactTitleId)
        assertEquals(seeds, captures)
        assertEquals(listOf("tt0133093"), dispatched)
        captures.clear(); dispatched.clear()
        assertNull(run(supplied, fail = true))
        assertEquals(listOf(request), captures)
        assertEquals(listOf(request), dispatched)
    }

    @Test fun oneAdvertisedRequestReturnsOnlyWhileOriginalLeaseRemainsCurrent() = runBlocking {
        val state = State()
        var captures = 0
        var loads = 0
        val result = assertNotNull(loadAddonSimilarCatalog("movie", listOf(request), emptySet(), state.owner, { state.allowed },
            { type, id ->
                assertEquals("movie", type); assertEquals(request, id)
                captures++
                AddonPersonMetaLease(supplied) { state.installed }
            }) { manifest, catalog, id, admission ->
            assertSame(supplied, manifest)
            assertEquals("aiom.similar", catalog.id)
            assertEquals(request, id)
            assertTrue(admission())
            loads++
            payload
        })
        assertEquals(1, captures)
        assertEquals(1, loads)
        assertEquals(listOf("tmdb:604"), result.items.map { it.id })
        assertEquals(request, result.exactTitleId)
        assertTrue(result.isCurrent())
        state.installed = false
        assertFalse(result.isCurrent())
    }

    @Test fun unadvertisedOrDisabledOrMalformedRequestNeverDispatches() = runBlocking {
        val state = State()
        suspend fun run(id: String, manifest: AddonManifest, capture: Boolean = true) =
            loadAddonSimilarCatalog("movie", listOf(id), emptySet(), state.owner, { state.allowed },
                { _, _ ->
                    assertTrue(capture)
                    AddonPersonMetaLease(manifest) { state.installed }
                }) { _, _, _, _ -> error("Unadmitted request dispatched") }
        assertNull(run("tmdb:603:1:1", supplied, false))
        assertNull(run(request, supplied.copy(catalogs = emptyList())))
        state.allowed = false
        assertNull(run(request, supplied, false))
        state.allowed = true
        state.current = false
        assertNull(run(request, supplied, false))
    }

    @Test fun queuedWorkerRetirementCannotAdmitTransportAndLateResponseIsDiscarded() = runBlocking {
        val state = State()
        coroutineScope {
            val queued = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            var requests = 0
            val pending = async {
                loadAddonSimilarCatalog("movie", listOf(request), emptySet(), state.owner, { state.allowed },
                    { _, _ -> AddonPersonMetaLease(supplied) { state.installed } }) { _, _, _, admission ->
                    queued.complete(Unit)
                    resume.await()
                    if (!admission()) null else { requests++; payload }
                }
            }
            queued.await()
            state.allowed = false
            resume.complete(Unit)
            assertNull(pending.await())
            assertEquals(0, requests)
        }
        state.allowed = true
        assertNull(loadAddonSimilarCatalog("movie", listOf(request), emptySet(), state.owner, { state.allowed },
            { _, _ -> AddonPersonMetaLease(supplied) { state.installed } }) { _, _, _, _ ->
            state.current = false
            payload
        })
    }

    @Test fun errorsAndCancellationNeverBecomeProviderCascade() = runBlocking {
        val state = State()
        var captures = 0
        suspend fun run(load: suspend (AddonManifest, AddonCatalog, String, () -> Boolean) -> String?) =
            loadAddonSimilarCatalog("movie", listOf(request), emptySet(), state.owner, { state.allowed },
                { _, _ -> captures++; AddonPersonMetaLease(supplied) { state.installed } }, load)
        assertNull(run { _, _, _, _ -> throw IllegalStateException("fixture") })
        assertNull(run { _, _, _, _ -> payload + "\n...[truncated]" })
        assertNull(run { _, _, _, _ -> "not-json" })
        assertFailsWith<CancellationException> { run { _, _, _, _ -> throw CancellationException() } }
        assertEquals(4, captures)
    }
}
