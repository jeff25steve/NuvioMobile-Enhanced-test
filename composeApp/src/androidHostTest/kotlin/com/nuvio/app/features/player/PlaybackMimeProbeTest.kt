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
    fun matchingFailedHttpTypeCanBeCorrectedByStrongContradictoryPayload() {
        assertEquals(
            MimeTypes.APPLICATION_M3U8,
            selectMimeProbeType("video/mp4", MimeTypes.VIDEO_MP4) {
                "#EXTM3U\r\n#EXT-X-VERSION:6\r\n".encodeToByteArray()
            },
        )
        assertEquals(
            MimeTypes.VIDEO_MP4,
            selectMimeProbeType("application/vnd.apple.mpegurl", MimeTypes.APPLICATION_M3U8) {
                byteArrayOf(0, 0, 0, 24) + "ftyp".encodeToByteArray()
            },
        )
        assertEquals(
            MimeTypes.APPLICATION_MPD,
            selectMimeProbeType("application/vnd.apple.mpegurl", MimeTypes.APPLICATION_M3U8) {
                """<?xml version="1.0"?><!-- comment --><MPD type="static">""".encodeToByteArray()
            },
        )
        assertEquals(
            MimeTypes.APPLICATION_SS,
            selectMimeProbeType("video/mp4", MimeTypes.VIDEO_MP4) {
                "<SmoothStreamingMedia MajorVersion=\"2\">".encodeToByteArray()
            },
        )
    }

    @Test
    fun immediatelyUsefulHttpTypeStillAvoidsAnyPayloadRead() {
        assertEquals(MimeTypes.APPLICATION_MPD,
            selectMimeProbeType("application/dash+xml", MimeTypes.VIDEO_MP4) {
                error("must not read the payload")
            })
        assertEquals(MimeTypes.VIDEO_MP4,
            selectMimeProbeType("video/mp4", null) {
                error("must not read the payload")
            })
    }

    @Test
    fun matchingFailedTypeIsNotOverriddenByWeakOrSameSourceKindSignatures() {
        val weakBinary = listOf(byteArrayOf(0x47, 0x00, 0x00), "FLV garbage".encodeToByteArray())
        for (snippet in weakBinary) {
            assertEquals(MimeTypes.APPLICATION_M3U8,
                selectMimeProbeType("application/vnd.apple.mpegurl", MimeTypes.APPLICATION_M3U8) { snippet })
        }
        val weakManifest = listOf(
            "#EXTM3U\n#EXTINF:60,playlist without HLS marker".encodeToByteArray(),
            "<html><MPD>not a manifest root</MPD></html>".encodeToByteArray(),
            "<MPDfoo>".encodeToByteArray(),
            "<?xml unterminated <MPD".encodeToByteArray(),
        )
        for (snippet in weakManifest) {
            assertEquals(MimeTypes.VIDEO_MP4,
                selectMimeProbeType("video/mp4", MimeTypes.VIDEO_MP4) { snippet })
        }
        assertEquals(MimeTypes.VIDEO_MP4,
            selectMimeProbeType("video/mp4", MimeTypes.VIDEO_MP4) {
                byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())
            })
        assertEquals(MimeTypes.VIDEO_MP2T,
            selectMimeProbeType("application/vnd.apple.mpegurl", MimeTypes.APPLICATION_M3U8) {
                ByteArray(189).apply { this[0] = 0x47; this[188] = 0x47 }
            })
    }

    @Test
    fun absentHeaderRetainsLegacySniffAndUnreadableBodyRetainsDeclaredType() {
        assertEquals(MimeTypes.VIDEO_MP2T,
            selectMimeProbeType("application/octet-stream", MimeTypes.APPLICATION_M3U8) {
                byteArrayOf(0x47, 0x00, 0x00)
            })
        assertEquals(MimeTypes.VIDEO_MP4,
            selectMimeProbeType("video/mp4", MimeTypes.VIDEO_MP4) {
                throw java.io.IOException("body unavailable")
            })
        assertNull(selectMimeProbeType(null, MimeTypes.VIDEO_MP4) {
            throw java.io.IOException("body unavailable")
        })
    }

    @Test
    fun normalizesHttpContentTypeBeforePayloadSniffing() {
        assertEquals(MimeTypes.APPLICATION_M3U8, normalizeMimeType("application/vnd.apple.mpegurl; charset=utf-8"))
        assertEquals(MimeTypes.APPLICATION_MPD, normalizeMimeType("application/dash+xml"))
        assertNull(normalizeMimeType("application/octet-stream"))
    }
}
