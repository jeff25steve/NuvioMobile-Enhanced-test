package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryPayloadFingerprintCacheTest {

    @Test
    fun corruptPayloadIsNotConfusedWithAValidEmptyLibrary() {
        val validEmpty = LibraryStoragePayloadCodec.decodeResult("""{"items":[]}""")
        val corrupt = LibraryStoragePayloadCodec.decodeResult("""{"items":[broken]}""")

        assertTrue(validEmpty.isValid)
        assertEquals(emptyList(), validEmpty.payload?.items)
        assertFalse(corrupt.isValid)
        assertNull(corrupt.payload)
        assertNotNull(corrupt.error)
    }

    @Test
    fun unchangedProfileReusesTheCachedRevisionWithoutRehashingThePayload() {
        var fingerprintCount = 0
        val cache = LibraryPayloadFingerprintCache(
            fingerprint = { value ->
                fingerprintCount += 1
                value.hashCode().toLong()
            },
        )

        val first = cache.getOrFingerprint(1, """{"items":["first"]}""")
        val second = cache.getOrFingerprint(1, """{"items":["different"]}""")

        assertEquals(first, second)
        assertEquals(first, cache.cachedRevision(1))
        assertEquals(null, cache.cachedRevision(2))
        assertEquals(1, fingerprintCount)
    }

    @Test
    fun persistedLibraryWritesReplaceTheCachedRevision() {
        var fingerprintCount = 0
        val cache = LibraryPayloadFingerprintCache(
            fingerprint = { value ->
                fingerprintCount += 1
                value.hashCode().toLong()
            },
        )
        val originalPayload = """{"items":["first"]}"""
        val updatedPayload = """{"items":["second"]}"""

        val first = cache.getOrFingerprint(1, originalPayload)
        val updatedRevision = updatedPayload.hashCode().toLong()
        cache.rememberRevision(1, updatedRevision)
        val afterSave = cache.getOrFingerprint(1, updatedPayload)

        assertEquals(originalPayload.hashCode().toLong(), first)
        assertEquals(updatedRevision, afterSave)
        assertEquals(1, fingerprintCount)
    }

    @Test
    fun revisionsAreIsolatedByProfileAndBounded() {
        val cache = LibraryPayloadFingerprintCache(
            fingerprint = { it.hashCode().toLong() },
            maxEntries = 2,
        )
        val profileOne = cache.getOrFingerprint(1, "one")
        val profileTwo = cache.getOrFingerprint(2, "two")
        cache.rememberRevision(3, 33L)

        assertEquals(profileOne, "one".hashCode().toLong())
        assertEquals(profileTwo, "two".hashCode().toLong())
        assertEquals(33L, cache.getOrFingerprint(3, "three"))
        // The oldest entry was evicted; returning to profile one recomputes its fingerprint.
        assertEquals("one-new".hashCode().toLong(), cache.getOrFingerprint(1, "one-new"))
    }

    @Test
    fun accountStorageWipeClearsAllCachedProfileRevisions() {
        val cache = LibraryPayloadFingerprintCache(fingerprint = { it.hashCode().toLong() })
        cache.rememberRevision(1, 11L)
        cache.rememberRevision(2, 22L)

        cache.clear()

        assertEquals("one".hashCode().toLong(), cache.getOrFingerprint(1, "one"))
        assertEquals("two".hashCode().toLong(), cache.getOrFingerprint(2, "two"))
    }
}
