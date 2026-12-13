package com.nuvio.app.features.player

import androidx.media3.common.MimeTypes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertNotNull

class PlaybackMimeProbeTest {
    @Test
    fun mimeProbeUsesOneBoundedGetAndForwardsNonTransportHeaders() {
        val request = assertNotNull(
            mimeProbeRequest(
                "https://cdn.example/stream",
                mapOf(
                    "Authorization" to "Bearer secret",
                    "X-Addon-Token" to "addon-token",
                    "Range" to "bytes=100-200",
                    "Accept-Encoding" to "gzip",
                ),
            )
        )

        assertEquals("GET", request.method)
        assertEquals("bytes=0-4095", request.header("Range"))
        assertEquals("identity", request.header("Accept-Encoding"))
        assertEquals("Bearer secret", request.header("Authorization"))
        assertEquals("addon-token", request.header("X-Addon-Token"))
    }

    @Test
    fun mimeProbeRejectsNonHttpSources() {
        assertNull(mimeProbeRequest("content://downloads/42", emptyMap()))
        assertNull(mimeProbeRequest("file:///storage/video.mkv", emptyMap()))
    }

    @Test
    fun recognizesHlsManifestPrefixWithoutResponseMimeType() {
        assertEquals(
            MimeTypes.APPLICATION_M3U8,
            mimeTypeFromRemoteHeader("#EXTM3U\n#EXT-X-VERSION:6".encodeToByteArray()),
        )
    }

    @Test
    fun recognizesDashManifestPrefixWithoutResponseMimeType() {
        assertEquals(
            MimeTypes.APPLICATION_MPD,
            mimeTypeFromRemoteHeader("""<?xml version="1.0"?><MPD type="static">""".encodeToByteArray()),
        )
    }

    @Test
    fun recognizesTransportStreamAndProgressiveContainerPrefixes() {
        assertEquals(
            MimeTypes.VIDEO_MP2T,
            mimeTypeFromRemoteHeader(byteArrayOf(0x47, 0x00, 0x00)),
        )
        assertEquals(
            MimeTypes.VIDEO_MP4,
            mimeTypeFromRemoteHeader(byteArrayOf(0, 0, 0, 24) + "ftyp".encodeToByteArray()),
        )
    }

    @Test
    fun emptyOrUnrecognizedPayloadDoesNotGuessMimeType() {
        assertNull(mimeTypeFromRemoteHeader(ByteArray(0)))
        assertNull(mimeTypeFromRemoteHeader("not a supported container".encodeToByteArray()))
    }

    @Test
    fun normalizesHttpContentTypeBeforePayloadSniffing() {
        assertEquals(MimeTypes.APPLICATION_M3U8, normalizeMimeType("application/vnd.apple.mpegurl; charset=utf-8"))
        assertEquals(MimeTypes.APPLICATION_MPD, normalizeMimeType("application/dash+xml"))
        assertNull(normalizeMimeType("application/octet-stream"))
    }
}
