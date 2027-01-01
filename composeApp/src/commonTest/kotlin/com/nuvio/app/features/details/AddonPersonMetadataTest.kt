package com.nuvio.app.features.details

import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonPersonMetaLease
import com.nuvio.app.features.addons.AddonResource
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.selectPersonMetaAddon
import com.nuvio.app.features.addons.voiceSearchProviderKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AddonPersonMetadataTest {
    private val request = "tmdb:17419"
    private fun addon(name: String, types: List<String> = listOf("person"), prefixes: List<String> = listOf("tmdb:"),
        enabled: Boolean = true, resource: String = "meta"): ManagedAddon {
        val url = "https://example.test/$name/manifest.json"
        return ManagedAddon(url, AddonManifest(
            id = name, name = name, description = "Synthetic", version = "1",
            resources = listOf(AddonResource(resource, types, prefixes)), types = types, idPrefixes = prefixes,
            transportUrl = url,
        ), enabled = enabled)
    }
    private val body = """
        {"meta":{"id":"tmdb:17419","type":"person","name":"Example actor","description":"Biography",
        "poster":"https://example.test/person.jpg","birthday":"1956-03-07","deathday":"2025-02-30",
        "birthPlace":"Example place","ids":{"tmdb":"17419"},
        "credits":[
          {"id":"tmdb:123","type":"movie","name":"Film","poster":"https://example.test/film.jpg","released":"2008-05-01"},
          {"id":"tmdb:123","type":"series","name":"Series","background":"https://example.test/series.jpg","year":2009},
          {"id":"tmdb:123","type":"movie","name":"Duplicate"},
          {"id":"tt0000002","type":"series","name":"Other series","poster":"file:///private.jpg","released":"2025-02-30"},
          {"id":"tt0000003","type":"person","name":"Invalid person credit"},
          {"id":"https://other.invalid/private","type":"movie","name":"Invalid identity"},
          {"id":"..","type":"movie","name":"Invalid dot identity"}
        ]}}
    """.trimIndent()

    @Test
    fun onlyExplicitlyAdvertisedEnabledPersonMetaAndMatchingPrefixCanBeSelected() {
        val unsupported = addon("movie", listOf("movie"))
        val wrongPrefix = addon("tvdb", prefixes = listOf("tvdb:"))
        val emptyPrefix = addon("wildcard", prefixes = emptyList())
        val disabled = addon("disabled", enabled = false)
        val catalog = addon("catalog", resource = "catalog")
        val first = addon("first")
        val preferred = addon("preferred")
        val list = listOf(unsupported, wrongPrefix, emptyPrefix, disabled, catalog, first, preferred)
        assertSame(first, selectPersonMetaAddon(list, request, null))
        assertSame(preferred, selectPersonMetaAddon(list, request, preferred.manifest!!.voiceSearchProviderKey()))
        assertNull(selectPersonMetaAddon(list.take(5), request, null))
        assertNull(selectPersonMetaAddon(list, "tmdb:0", null))
        assertNull(selectPersonMetaAddon(list, "tmdb:17419:1", null))
    }

    @Test
    fun exactPersonResponsePreservesCompleteTypedCreditsAndMetadata() {
        val result = assertNotNull(parseAddonPersonMetadata(body, 17419, "provider-key"))
        val person = result.person
        assertEquals(listOf("Film", "Series", "Other series"), result.orderedCredits.map { it.name })
        assertEquals(17419, person.tmdbId)
        assertEquals("Example actor", person.name)
        assertEquals("Biography", person.biography)
        assertEquals("1956-03-07", person.birthday)
        assertNull(person.deathday)
        assertEquals("Example place", person.placeOfBirth)
        assertEquals(listOf("Film"), person.movieCredits.map { it.name })
        assertEquals(listOf("Series", "Other series"), person.tvCredits.map { it.name })
        assertEquals("2008-05-01", person.movieCredits.single().rawReleaseDate)
        assertEquals("2009", person.tvCredits.first().releaseInfo)
        assertNull(person.tvCredits.last().poster)
        assertNull(person.tvCredits.last().rawReleaseDate)
        assertTrue((person.movieCredits + person.tvCredits).all {
            it.preferredMetaProviderKey == "provider-key" && it.catalogMetaProviderKey == "provider-key"
        })
    }

    @Test
    fun wrongResponseIdentityAndMalformedOrOversizedPayloadFailClosed() {
        assertNull(parseAddonPersonMetadata(body.replace("tmdb:17419", "tmdb:42"), 17419, "provider"))
        assertNull(parseAddonPersonMetadata(body.replace("\"tmdb\":\"17419\"", "\"tmdb\":\"42\""), 17419, "provider"))
        assertNull(parseAddonPersonMetadata(body.replace("\"type\":\"person\"", "\"type\":\"movie\""), 17419, "provider"))
        assertNull(parseAddonPersonMetadata("not-json", 17419, "provider"))
        assertNull(parseAddonPersonMetadata(body + "\n...[truncated]", 17419, "provider"))
        val header = """{"meta":{"id":"tmdb:17419","type":"person","name":"Example","credits":[]}}"""
        assertNotNull(parseAddonPersonMetadata(header, 17419, "provider"))
    }

    @Test
    fun exactlyOneCapturedProviderCanReturnOnlyForStillCurrentOwnerAndLease() = runBlocking {
        val selected = addon("selected").manifest!!
        var active = true
        var installed = true
        var permitted = true
        val owner = MetadataAccessOwner("owner") { action -> if (active) { action(); true } else false }
        var captures = 0
        var loads = 0
        val capture: (String, String?) -> AddonPersonMetaLease? = { id, key ->
            assertEquals(request, id)
            assertEquals("preferred", key)
            captures++
            AddonPersonMetaLease(selected) { installed }
        }
        suspend fun run(load: suspend (AddonManifest, String, () -> Boolean) -> String?) =
            loadAddonPersonMetadata(17419, owner, "preferred", { permitted }, capture, load)

        assertNull(loadAddonPersonMetadata(17419, owner, null, { permitted },
            { _, _ -> AddonPersonMetaLease(addon("wrong", types = listOf("movie")).manifest!!) { true } },
            { _, _, _ -> error("Unadvertised resource cannot request") }))
        val good = assertNotNull(run { manifest, id, admission ->
            assertTrue(admission())
            assertSame(selected, manifest)
            assertEquals(request, id)
            loads++
            body
        })
        assertEquals(selected.voiceSearchProviderKey(), good.providerKey)
        assertEquals(1, captures)
        assertEquals(1, loads)
        assertTrue(good.isCurrent())
        installed = false
        kotlin.test.assertFalse(good.isCurrent())
        installed = true
        assertNull(run { _, _, _ -> active = false; body })
        active = true
        assertNull(run { _, _, _ -> installed = false; body })
        installed = true
        permitted = false
        assertNull(run { _, _, _ -> error("Private/disabled route cannot request") })
        permitted = true
        assertFailsWith<CancellationException> { run { _, _, _ -> throw CancellationException() } }
        assertNull(loadAddonPersonMetadata(0, owner, null, { true }, { _, _ -> error("No identity") }) { _, _, _ -> null })
    }
    @Test
    fun queuedTransportAdmissionRejectsOwnerRetiredAfterLoadScheduling() = runBlocking {
        var active = true
        var requests = 0
        val owner = MetadataAccessOwner("owner") { action -> if (active) { action(); true } else false }
        val manifest = addon("selected").manifest!!
        coroutineScope {
            val queued = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            val pending = async {
                loadAddonPersonMetadata(17419, owner, null, { true },
                    { _, _ -> AddonPersonMetaLease(manifest) { true } },
                    { _, _, admission ->
                        queued.complete(Unit)
                        resume.await()
                        if (!admission()) null else { requests++; body }
                    })
            }
            queued.await()
            active = false
            resume.complete(Unit)
            assertNull(pending.await())
            assertEquals(0, requests)
        }
    }

}
