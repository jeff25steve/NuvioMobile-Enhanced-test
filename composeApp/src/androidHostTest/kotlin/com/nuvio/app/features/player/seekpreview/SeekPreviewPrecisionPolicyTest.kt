package com.nuvio.app.features.player.seekpreview

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertEquals

class SeekPreviewPrecisionPolicyTest {
    @Test
    fun unknownOrInvalidFrameRateUsesTheBoundedFallbackTolerance() {
        assertEquals(250_000L, seekPreviewPrecisionToleranceUs(null))
        assertEquals(250_000L, seekPreviewPrecisionToleranceUs(Float.NaN))
        assertEquals(250_000L, seekPreviewPrecisionToleranceUs(Float.POSITIVE_INFINITY))
        assertEquals(250_000L, seekPreviewPrecisionToleranceUs(0f))
        assertEquals(250_000L, seekPreviewPrecisionToleranceUs(-1f))
    }

    @Test
    fun knownFrameRateUsesAtLeastFiftyMillisecondsAndNeverExceedsQuarterSecond() {
        assertEquals(50_000L, seekPreviewPrecisionToleranceUs(60f))
        assertEquals(62_500L, seekPreviewPrecisionToleranceUs(24f))
        assertEquals(250_000L, seekPreviewPrecisionToleranceUs(1f))
        assertEquals(250_000L, seekPreviewPrecisionToleranceUs(0.5f))
    }

    @Test
    fun timestampWindowAllowsOnlyOneMillisecondOfEarlyRoundingAndBoundedLateOutput() {
        assertTrue(isSeekPreviewPrecisionTimestampUsUsable(9_999_000L, 10_000L, 50_000L))
        assertTrue(isSeekPreviewPrecisionTimestampUsUsable(10_050_000L, 10_000L, 50_000L))
        assertFalse(isSeekPreviewPrecisionTimestampUsUsable(9_998_999L, 10_000L, 50_000L))
        assertFalse(isSeekPreviewPrecisionTimestampUsUsable(10_050_001L, 10_000L, 50_000L))
    }

    @Test
    fun timestampWindowRejectsNegativeAndOverflowingInputs() {
        assertFalse(isSeekPreviewPrecisionTimestampUsUsable(-1L, 10_000L, 50_000L))
        assertFalse(isSeekPreviewPrecisionTimestampUsUsable(10_000_000L, -1L, 50_000L))
        assertFalse(isSeekPreviewPrecisionTimestampUsUsable(10_000_000L, Long.MAX_VALUE, 50_000L))
        assertFalse(isSeekPreviewPrecisionTimestampUsUsable(10_000_000L, 10_000L, -1L))
    }

    @Test
    fun precisionAdmissionRequiresKnownSdrVideoAndRejectsDolbyVisionHdrAndDrm() {
        assertTrue(
            isSeekPreviewPrecisionFormatEligible(
                sampleMimeType = "video/avc",
                codecs = "avc1.640028",
                hasExplicitSdrTransfer = true,
                hasKnownSdrColorSpace = true,
                hasHdrStaticInfo = false,
                hasDrm = false,
            ),
        )
        assertFalse(
            isSeekPreviewPrecisionFormatEligible(
                sampleMimeType = null,
                codecs = "avc1.640028",
                hasExplicitSdrTransfer = true,
                hasKnownSdrColorSpace = true,
                hasHdrStaticInfo = false,
                hasDrm = false,
            ),
        )
        assertFalse(
            isSeekPreviewPrecisionFormatEligible(
                sampleMimeType = "video/avc",
                codecs = null,
                hasExplicitSdrTransfer = true,
                hasKnownSdrColorSpace = true,
                hasHdrStaticInfo = false,
                hasDrm = false,
            ),
        )
        assertFalse(
            isSeekPreviewPrecisionFormatEligible(
                sampleMimeType = "video/dolby-vision",
                codecs = "dvhe.05.06",
                hasExplicitSdrTransfer = true,
                hasKnownSdrColorSpace = true,
                hasHdrStaticInfo = false,
                hasDrm = false,
            ),
        )
        assertFalse(
            isSeekPreviewPrecisionFormatEligible(
                sampleMimeType = "video/hevc",
                codecs = "dvhe.08.06",
                hasExplicitSdrTransfer = true,
                hasKnownSdrColorSpace = true,
                hasHdrStaticInfo = false,
                hasDrm = false,
            ),
        )
        assertFalse(
            isSeekPreviewPrecisionFormatEligible(
                sampleMimeType = "video/hevc",
                codecs = "hvc1.2.4.L153.B0",
                hasExplicitSdrTransfer = false,
                hasKnownSdrColorSpace = true,
                hasHdrStaticInfo = false,
                hasDrm = false,
            ),
        )
        assertFalse(
            isSeekPreviewPrecisionFormatEligible(
                sampleMimeType = "video/hevc",
                codecs = "hvc1.2.4.L153.B0",
                hasExplicitSdrTransfer = true,
                hasKnownSdrColorSpace = false,
                hasHdrStaticInfo = false,
                hasDrm = false,
            ),
        )
        assertFalse(
            isSeekPreviewPrecisionFormatEligible(
                sampleMimeType = "video/hevc",
                codecs = "hvc1.2.4.L153.B0",
                hasExplicitSdrTransfer = true,
                hasKnownSdrColorSpace = true,
                hasHdrStaticInfo = true,
                hasDrm = false,
            ),
        )
        assertFalse(
            isSeekPreviewPrecisionFormatEligible(
                sampleMimeType = "video/hevc",
                codecs = "hvc1.2.4.L153.B0",
                hasExplicitSdrTransfer = true,
                hasKnownSdrColorSpace = true,
                hasHdrStaticInfo = false,
                hasDrm = true,
            ),
        )
    }

    @Test
    fun outputTimestampOffsetConversionRejectsLongOverflow() {
        assertEquals(9_000L, seekPreviewAdjustedPresentationTimeUs(10_000L, 1_000L))
        assertEquals(null, seekPreviewAdjustedPresentationTimeUs(Long.MIN_VALUE, 1L))
        assertEquals(null, seekPreviewAdjustedPresentationTimeUs(Long.MAX_VALUE, -1L))
        assertEquals(Long.MAX_VALUE, seekPreviewAdjustedPresentationTimeUs(Long.MAX_VALUE, 0L))
    }

    @Test
    fun distantNativeFallbackDoesNotSuppressPrecisionAndNearbyFrameDoes() {
        assertTrue(shouldSeekPreviewPrecisionRun(null, 10_000L, 2_000L))
        assertTrue(shouldSeekPreviewPrecisionRun(1_000L, 10_000L, 2_000L))
        assertFalse(shouldSeekPreviewPrecisionRun(8_000L, 10_000L, 2_000L))
        assertFalse(shouldSeekPreviewPrecisionRun(12_000L, 10_000L, 2_000L))
    }

    @Test
    fun completedOrUnrequestedPrecisionOutputIsDrainedInsteadOfStallingTheRenderer() {
        assertTrue(
            shouldDrainSeekPreviewPrecisionOutput(
                hasActiveRequest = false,
                requestCompleted = false,
                frameAlreadyCaptured = false,
            ),
        )
        assertTrue(
            shouldDrainSeekPreviewPrecisionOutput(
                hasActiveRequest = true,
                requestCompleted = true,
                frameAlreadyCaptured = false,
            ),
        )
        assertTrue(
            shouldDrainSeekPreviewPrecisionOutput(
                hasActiveRequest = true,
                requestCompleted = false,
                frameAlreadyCaptured = true,
            ),
        )
        assertFalse(
            shouldDrainSeekPreviewPrecisionOutput(
                hasActiveRequest = true,
                requestCompleted = false,
                frameAlreadyCaptured = false,
            ),
        )
    }

    @Test
    fun precisionDecoderMustBeHardwareNonSoftwareAndNonSecure() {
        assertTrue(isSeekPreviewPrecisionDecoderEligible(
            hardwareAccelerated = true,
            softwareOnly = false,
            secure = false,
        ))
        assertFalse(isSeekPreviewPrecisionDecoderEligible(
            hardwareAccelerated = false,
            softwareOnly = false,
            secure = false,
        ))
        assertFalse(isSeekPreviewPrecisionDecoderEligible(
            hardwareAccelerated = true,
            softwareOnly = true,
            secure = false,
        ))
        assertFalse(isSeekPreviewPrecisionDecoderEligible(
            hardwareAccelerated = true,
            softwareOnly = false,
            secure = true,
        ))
    }

    @Test
    fun onlyCurrentLiveRequestsMayPublishPrecisionFrames() {
        assertTrue(canPublishSeekPreviewPrecisionResult(3L, 3L, disposed = false))
        assertFalse(canPublishSeekPreviewPrecisionResult(2L, 3L, disposed = false))
        assertFalse(canPublishSeekPreviewPrecisionResult(3L, 3L, disposed = true))
    }
}
