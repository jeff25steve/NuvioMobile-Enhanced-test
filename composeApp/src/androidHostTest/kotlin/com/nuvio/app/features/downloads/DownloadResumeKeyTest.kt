package com.nuvio.app.features.downloads

import okhttp3.Request
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadResumeKeyTest {
    @Test
    fun representationProofUsesAStableSecretAndExactWireContextWithoutRawValues() {
        val key = DownloadResumeKey.generate()
        val request = Request.Builder().url("https://fixture.invalid/media?a=1%2B2#one")
            .header("Authorization", "fixture-weak-secret")
            .header("Host", "fixture.invalid")
            .header("Accept-Encoding", "identity")
            .header("User-Agent", "fixture-ua")
            .addHeader("X-Variant", "first")
            .addHeader("X-Variant", "second")
            .build()
        val proof = key.fingerprint(request)
        assertTrue(isDownloadRepresentationFingerprint(proof))
        assertFalse(proof.contains("fixture"))
        assertFalse(key.toString().contains(key.encodeForEncryptedStorage()))
        assertEquals(proof, assertNotNull(DownloadResumeKey.fromEncryptedStorage(key.encodeForEncryptedStorage())).fingerprint(request))
        assertNotEquals(proof, DownloadResumeKey.generate().fingerprint(request))
        assertEquals(proof, key.fingerprint(request.newBuilder().url("https://fixture.invalid/media?a=1%2B2#two")
            .header("authorization", "fixture-weak-secret")
            .header("Range", "bytes=5-").header("If-Range", "\"fixture\"").build()))
        assertNotEquals(proof, key.fingerprint(request.newBuilder().url("https://fixture.invalid/media?a=1+2").build()))
        assertNotEquals(proof, key.fingerprint(request.newBuilder().header("Authorization", "fixture-other").build()))
        assertNotEquals(proof, key.fingerprint(request.newBuilder().header("Connection", "X-Variant").build()))
        assertNotEquals(proof, key.fingerprint(request.newBuilder().removeHeader("X-Variant")
            .addHeader("X-Variant", "second").addHeader("X-Variant", "first").build()))
        assertNull(DownloadResumeKey.fromEncryptedStorage("invalid"))
    }
}
