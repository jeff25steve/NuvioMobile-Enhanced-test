package com.nuvio.app.features.player

import androidx.media3.common.MimeTypes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClearKeyDrmSessionManagerTest {

    @Test
    fun `ClearKey HLS is rejected while DASH remains supported`() {
        assertTrue(isUnsupportedClearKeyHls("kid:key", MimeTypes.APPLICATION_M3U8))
        assertTrue(isUnsupportedClearKeyHls("kid:key", MimeTypes.APPLICATION_MPD, MimeTypes.APPLICATION_M3U8))
        assertFalse(isUnsupportedClearKeyHls("kid:key", MimeTypes.APPLICATION_MPD, MimeTypes.AUDIO_MP4))
        assertFalse(isUnsupportedClearKeyHls("kid:key", MimeTypes.APPLICATION_MPD))
        assertFalse(isUnsupportedClearKeyHls(null, MimeTypes.APPLICATION_M3U8))
        assertFalse(isUnsupportedClearKeyHls("   ", MimeTypes.APPLICATION_M3U8))
    }

    @Test
    fun `ClearKey accepts only CENC scheme types`() {
        assertTrue(isSupportedClearKeySchemeType(null))
        assertTrue(isSupportedClearKeySchemeType("cenc"))
        assertFalse(isSupportedClearKeySchemeType("cbcs"))
        assertFalse(isSupportedClearKeySchemeType("cbc1"))
        assertFalse(isSupportedClearKeySchemeType("cens"))
        assertFalse(isSupportedClearKeySchemeType("unknown"))
    }

    @Test
    fun `one local license response includes every key for multi key content`() {
        val firstKid = ByteArray(16) { (it * 0x11).toByte() }
        val firstKey = ByteArray(16) { (0xff - it * 0x11).toByte() }
        val secondKid = ByteArray(16) { (0x80 + it).toByte() }
        val secondKey = ByteArray(16) { (0x40 + it).toByte() }

        assertEquals(
            "{\"keys\":[{" +
                "\"kty\":\"oct\",\"kid\":\"ABEiM0RVZneImaq7zN3u_w\",\"k\":\"_-7dzLuqmYh3ZlVEMyIRAA\"},{" +
                "\"kty\":\"oct\",\"kid\":\"gIGCg4SFhoeIiYqLjI2Ojw\",\"k\":\"QEFCQ0RFRkdISUpLTE1OTw\"}]," +
                "\"type\":\"temporary\"}",
            ClearKeyDrmSessionManager.licenseResponse(
                listOf(firstKid to firstKey, secondKid to secondKey),
            ),
        )
    }

    @Test
    fun `the license is a W3C JSON Web Key set in unpadded base64url`() {
        val kid = ByteArray(16) { (it * 0x11).toByte() }
        val key = ByteArray(16) { (0xff - it * 0x11).toByte() }
        assertEquals(
            "{\"keys\":[{\"kty\":\"oct\",\"kid\":\"ABEiM0RVZneImaq7zN3u_w\",\"k\":\"_-7dzLuqmYh3ZlVEMyIRAA\"}]," +
                "\"type\":\"temporary\"}",
            ClearKeyDrmSessionManager.licenseResponse(listOf(kid to key)),
        )
    }
}

