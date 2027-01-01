package com.nuvio.app.features.streams

import com.nuvio.app.features.details.MetadataAccessOwner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreamTechnicalCopyTest {
    private val secret = "PRIVATE_AUTH_FIXTURE"
    private val token = "fixture-request"
    private val info = SmartStreamInfo(
        resolution = SmartResolution.UHD4K, hdr = SmartHdr.HDR10_PLUS,
        codec = SmartCodec.HEVC, audio = setOf(SmartAudio.ATMOS, SmartAudio.STEREO),
        source = SmartSource.WEBDL, sizeBytes = 9_999_999L, instant = SmartInstant.YES,
        isLowQuality = false,
        languages = SmartStreamLanguages(setOf("en", "ja", "ZZ", "\u202E", secret), multiAudio = true),
    )

    @Test
    fun onlyFixedRecognizedHintsAndExplicitDeclaredBytesEscape() {
        val summary = buildStreamTechnicalCopyInfo(info, declaredBytes = 123456789L)
        assertEquals(listOf("4K", "HEVC", "HDR10+", "Atmos", "WEB-DL", "EN/JA"), summary?.labels)
        assertEquals(123456789L, summary?.declaredBytes)
        assertFalse(summary.toString().contains(secret))
        assertFalse(summary.toString().contains("ZZ"))
        assertFalse(summary.toString().contains("Stereo"))
        // Parser-derived size is not an explicit provider videoSize field.
        assertNull(buildStreamTechnicalCopyInfo(info, declaredBytes = null)?.declaredBytes)
    }

    @Test
    fun unknownCodecInferredStereoCacheStatusAndNoDeclaredSizeAreNotCopyableFacts() {
        val unknown = SmartStreamInfo(
            resolution = null, hdr = null, codec = SmartCodec.OTHER, audio = setOf(SmartAudio.STEREO),
            source = null, sizeBytes = 123L, instant = SmartInstant.YES, isLowQuality = true,
            languages = SmartStreamLanguages(setOf("xx", secret), multiAudio = true),
        )
        assertNull(buildStreamTechnicalCopyInfo(unknown, declaredBytes = null))
        assertNull(buildStreamTechnicalCopyInfo(unknown, declaredBytes = -1L))
        assertEquals(Long.MAX_VALUE, buildStreamTechnicalCopyInfo(unknown, declaredBytes = Long.MAX_VALUE)?.declaredBytes)
    }

    @Test
    fun sensitiveStreamStringsNeverReachSafeProjection() {
        val stream = StreamItem(
            name = "1080p HEVC HDR10 WEB-DL English $secret",
            description = secret,
            url = "https://example.invalid/video?token=$secret",
            externalUrl = "https://example.invalid/$secret",
            infoHash = secret, addonName = secret, addonId = secret,
            sources = listOf("https://example.invalid/$secret"),
            behaviorHints = StreamBehaviorHints(
                videoSize = 987654321L, filename = secret, videoHash = secret,
                clearKeys = secret, proxyHeaders = StreamProxyHeaders(
                    request = mapOf("Authorization" to "Bearer $secret"),
                ),
            ),
        )
        val summary = checkNotNull(stream.technicalCopyInfo())
        assertTrue(summary.labels.contains("1080p"))
        assertTrue(summary.labels.contains("HEVC"))
        assertEquals(987654321L, summary.declaredBytes)
        val serialized = summary.toString()
        assertFalse(serialized.contains(secret))
        assertFalse(serialized.contains("https"))
        assertFalse(serialized.contains("Authorization"))
        assertFalse(serialized.contains("Bearer"))
    }

    @Test
    fun exactRenderedSelectionRejectsOldOwnerNewRequestFilterOrReplacementRow() {
        var currentOwner = true
        val owner = MetadataAccessOwner(Any()) { action ->
            if (currentOwner) { action(); true } else false
        }
        val stream = StreamItem(name = "1080p", addonName = secret, addonId = secret)
        val equalReplacement = stream.copy()
        fun state(row: StreamItem = stream, request: String = token, filter: String? = null) =
            StreamsUiState(requestToken = request, selectedFilter = filter,
                groups = listOf(AddonStreamGroup(secret, secret, listOf(row))))
        val original = state()
        val lifetime = StreamTechnicalCopyLifetime()
        val admission = checkNotNull(captureStreamTechnicalCopySelection(stream, owner, lifetime, token, original, screenActive = true))
        assertTrue(admission.isCurrent(original, stream, true))
        assertFalse(admission.isCurrent(state(equalReplacement), stream, true))
        assertFalse(admission.isCurrent(original, equalReplacement, true))
        assertFalse(admission.isCurrent(state(request = "another-request"), stream, true))
        assertFalse(admission.isCurrent(state(filter = "another-source"), stream, true))
        assertNull(captureStreamTechnicalCopySelection(stream, owner, lifetime, token, state(filter = "another-source"), true))
        assertFalse(admission.isCurrent(original, stream, false))
        lifetime.revoke()
        assertFalse(admission.isCurrent(original, stream, true))
        val reentered = StreamTechnicalCopyLifetime()
        val fresh = checkNotNull(captureStreamTechnicalCopySelection(stream, owner, reentered, token, original, true))
        currentOwner = false
        assertFalse(fresh.isCurrent(original, stream, true))
        assertNull(captureStreamTechnicalCopySelection(stream, owner, reentered, token, original, screenActive = true))
        assertFalse(admission.toString().contains(secret))
    }
}
