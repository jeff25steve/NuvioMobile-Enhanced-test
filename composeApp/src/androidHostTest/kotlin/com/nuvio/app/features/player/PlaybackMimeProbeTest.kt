package com.nuvio.app.features.player

import androidx.media3.common.MimeTypes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaybackMimeProbeTest {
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
