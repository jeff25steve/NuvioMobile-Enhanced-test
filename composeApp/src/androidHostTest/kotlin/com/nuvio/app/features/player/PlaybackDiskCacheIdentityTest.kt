package com.nuvio.app.features.player

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackDiskCacheIdentityTest {
    private val ownerA = listOf("backend", "account-a", "profile-1", "record-a")
    private val ownerB = listOf("backend", "account-b", "profile-1", "record-a")
    private val url = "https://synthetic.invalid/media?opaque=private-value"
    private val headerA = mapOf("Authorization" to "Bearer fake-a")
    private val headerB = mapOf("Authorization" to "Bearer fake-b")

    private fun key(
        owner: List<String> = ownerA,
        namespace: String = "test-generation",
        request: Map<String, String> = headerA,
        response: Map<String, String> = emptyMap(),
        explicit: String? = null,
        spec: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
    ) = playbackCacheResourceKey(namespace, owner, url, explicit, 1, body, request, response, spec)

    @Test
    fun sameUriDifferentRepresentationsAndOwnersNeverAlias() {
        assertNotEquals(key(), key(request = headerB))
        assertNotEquals(key(), key(owner = ownerB))
        assertNotEquals(key(), key(owner = ownerA.toMutableList().apply { set(3, "record-b") }))
        assertNotEquals(key(), key(response = mapOf("Content-Type" to "video/mkv")))
        assertNotEquals(key(), key(spec = headerB))
        assertNotEquals(key(), key(body = byteArrayOf(1)))
        assertNotEquals(key(), key(explicit = ""))
    }

    @Test
    fun stableRepresentationRemainsOrderIndependentAndNoRawInputPersists() {
        val headers = linkedMapOf("Authorization" to "fake-a", "Referer" to "synthetic-private")
        val key = key(request = headers)
        assertEquals(key, key(request = headers.entries.reversed().associate { it.key to it.value }))
        assertTrue(key.startsWith(playbackCacheNamespacePrefix("test-generation")))
        assertEquals(64, key.substringAfterLast('/').length)
        assertFalse(key.contains("private-value"))
        assertFalse(key.contains("account-a"))
        assertFalse(key.contains("fake-a"))
        assertFalse(key.contains("synthetic-private"))
    }

    @Test
    fun blankRecordUsesExactSelectionAndProcessOnlyWhilePersistentRecordCanReuse() {
        assertEquals(playbackCacheProfileComponent("stable", 1, "process-a"),
            playbackCacheProfileComponent("stable", 2, "process-b"))
        assertNotEquals(playbackCacheProfileComponent("", 1, "process-a"),
            playbackCacheProfileComponent("", 2, "process-a"))
        assertNotEquals(playbackCacheProfileComponent("", 1, "process-a"),
            playbackCacheProfileComponent("", 1, "process-b"))
    }

    @Test
    fun onlyExactVersionedOpaqueKeysCanSurviveLegacyMigration() {
        val namespace = "11111111-2222-3333-4444-555555555555"
        val valid = key(namespace = namespace)
        assertTrue(isOwnedPlaybackCacheKey(valid))
        assertFalse(isOwnedPlaybackCacheKey(url))
        assertFalse(isOwnedPlaybackCacheKey("nuvio-vod-v2/$namespace/raw-private-url"))
        assertFalse(isOwnedPlaybackCacheKey("nuvio-vod-v2/bad-generation/" + "a".repeat(64)))
    }

    @Test
    fun persistentCacheDoesNotWriteRecognizableGrantsButKeepsAnonymousRepresentationHints() {
        fun allowed(
            url: String,
            source: Map<String, String> = emptyMap(),
            response: Map<String, String> = emptyMap(),
            request: Map<String, String> = emptyMap(),
        ) = canPersistPlaybackDiskRequest(url, source, response, request)
        assertTrue(allowed("https://synthetic.invalid/media?quality=1080p&format=mp4&t=title&name=token",
            mapOf("User-Agent" to "test-player", "X-Synthetic-Representation" to "a")))
        assertFalse(allowed("https://synthetic.invalid/media", mapOf("aUtHoRiZaTiOn" to "fake")))
        assertFalse(allowed("https://synthetic.invalid/media", request = mapOf("Cookie" to "fake")))
        assertFalse(allowed("https://synthetic.invalid/media", response = mapOf("Set-Cookie" to "fake")))
        assertFalse(allowed("https://synthetic.invalid/media?%74oken=fake"))
        assertFalse(allowed("https://synthetic.invalid/media?X-Amz-Signature=fake"))
        assertFalse(allowed("https://fake:fake@synthetic.invalid/media"))
        assertFalse(allowed("file:///synthetic-cache-test"))
        assertFalse(allowed("http://127.0.0.1/synthetic-cache-test"))
    }

    @Test
    fun independentCurrentLocalWritersDoNotSerializeOnTheWipeFence() {
        val fence = PlaybackCacheWriteFence("current")
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val other = CountDownLatch(1)
        val first = thread(isDaemon = true) {
            fence.runIfCurrent("current") {
                entered.countDown()
                check(release.await(5, TimeUnit.SECONDS))
            }
        }
        var second: Thread? = null
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            second = thread(isDaemon = true) { fence.runIfCurrent("current") { other.countDown() } }
            assertTrue(other.await(5, TimeUnit.SECONDS))
        } finally {
            release.countDown()
            first.join(5_000)
            second?.join(5_000)
        }
    }

    @Test
    fun accountWipeRevokesOldWritesBeforeCleanupAndNewNamespaceIsIndependent() {
        val fence = PlaybackCacheWriteFence("old")
        var commits = 0
        assertEquals(1, fence.runIfCurrent("old") { ++commits })
        fence.rotate("new") {
            assertNull(fence.runIfCurrent("old") { ++commits })
        }
        assertNull(fence.runIfCurrent("old") { ++commits })
        assertEquals(2, fence.runIfCurrent("new") { ++commits })
        assertNotEquals(key(namespace = "old"), key(namespace = "new"))
    }
}
