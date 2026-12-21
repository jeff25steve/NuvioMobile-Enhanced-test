package com.nuvio.app.features.player.seekpreview

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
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
    @Test
    fun precisionRefinementIsBlockedWhileThePrimaryPlayerIsBuffering() {
        assertTrue(
            shouldRunSeekPreviewPrecision(
                enabled = true,
                playbackBuffering = false,
                hasFeed = true,
                disposed = false,
            ),
        )
        assertFalse(
            shouldRunSeekPreviewPrecision(
                enabled = true,
                playbackBuffering = true,
                hasFeed = true,
                disposed = false,
            ),
        )
        assertFalse(
            shouldRunSeekPreviewPrecision(
                enabled = false,
                playbackBuffering = false,
                hasFeed = true,
                disposed = false,
            ),
        )
        assertFalse(
            shouldRunSeekPreviewPrecision(
                enabled = true,
                playbackBuffering = false,
                hasFeed = false,
                disposed = false,
            ),
        )
        assertFalse(
            shouldRunSeekPreviewPrecision(
                enabled = true,
                playbackBuffering = false,
                hasFeed = true,
                disposed = true,
            ),
        )
    }

    @Test
    fun deferredPrecisionStateRetainsOnlyTheNewestTarget() {
        val state = SeekPreviewPrecisionTargetState()

        state.remember(positionMs = 10_000L, immediate = false)
        val latest = state.remember(positionMs = 20_000L, immediate = true)

        assertEquals(20_000L, state.current()?.positionMs)
        assertTrue(state.current()?.immediate == true)
        assertSame(latest, state.current())
    }

    @Test
    fun staleCompletionCannotClearANewerTargetAtTheSameTimestamp() {
        val state = SeekPreviewPrecisionTargetState()

        val older = state.remember(positionMs = 15_000L, immediate = false)
        val newer = state.remember(positionMs = 15_000L, immediate = true)

        assertFalse(state.clearIfCurrent(older))
        assertSame(newer, state.current())
        assertTrue(state.clearIfCurrent(newer))
        assertNull(state.current())
    }

    @Test
    fun clearingDeferredTargetPreventsAnyLaterResume() {
        val state = SeekPreviewPrecisionTargetState()
        val pending = state.remember(positionMs = 30_000L, immediate = true)

        state.clear()

        assertNull(state.current())
        assertFalse(state.clearIfCurrent(pending))
    }

    @Test
    fun nativeFallbackOnlyCancelsResumeWhenItSupersedesTheDeferredTarget() {
        assertTrue(shouldCancelSeekPreviewResume(20_000L, 20_000L))
        assertFalse(shouldCancelSeekPreviewResume(20_000L, 25_000L))
        assertFalse(shouldCancelSeekPreviewResume(null, 25_000L))
    }

    @Test
    fun lowPlaybackBufferReserveSuspendsOptionalPreviewWork() {
        val gate = SeekPreviewBufferReserveGate()

        assertFalse(gate.update(isPlaying = true, bufferedAheadMs = 4_000L, playbackSpeed = 1f))
        assertTrue(gate.update(isPlaying = true, bufferedAheadMs = 2_000L, playbackSpeed = 1f))
    }

    @Test
    fun bufferReserveIsMeasuredInPlaybackWallClockAtAcceleratedSpeeds() {
        val gate = SeekPreviewBufferReserveGate()

        // Five seconds of media lasts only 2.5 seconds at 2x playback speed.
        assertTrue(gate.update(isPlaying = true, bufferedAheadMs = 5_000L, playbackSpeed = 2f))
    }

    @Test
    fun bufferReserveUsesHysteresisBeforeResumingSpeculation() {
        val gate = SeekPreviewBufferReserveGate()

        assertTrue(gate.update(isPlaying = true, bufferedAheadMs = 2_000L, playbackSpeed = 1f))
        assertTrue(gate.update(isPlaying = true, bufferedAheadMs = 5_000L, playbackSpeed = 1f))
        assertFalse(gate.update(isPlaying = true, bufferedAheadMs = 8_000L, playbackSpeed = 1f))
        assertFalse(gate.update(isPlaying = true, bufferedAheadMs = 6_000L, playbackSpeed = 1f))
        assertTrue(gate.update(isPlaying = true, bufferedAheadMs = 2_000L, playbackSpeed = 1f))
    }

    @Test
    fun pausedPlaybackDoesNotReserveBandwidthForThePlayingBuffer() {
        val gate = SeekPreviewBufferReserveGate()

        assertTrue(gate.update(isPlaying = true, bufferedAheadMs = 1_000L, playbackSpeed = 1f))
        assertFalse(gate.update(isPlaying = false, bufferedAheadMs = 0L, playbackSpeed = 1f))
    }

    @Test
    fun invalidPlaybackSpeedFallsBackToNormalSpeedForReserveCalculation() {
        val gate = SeekPreviewBufferReserveGate()

        assertFalse(gate.update(isPlaying = true, bufferedAheadMs = 5_000L, playbackSpeed = Float.NaN))
        assertFalse(gate.update(isPlaying = true, bufferedAheadMs = 5_000L, playbackSpeed = 0f))
        assertTrue(gate.update(isPlaying = true, bufferedAheadMs = -1L, playbackSpeed = Float.POSITIVE_INFINITY))
    }

}
