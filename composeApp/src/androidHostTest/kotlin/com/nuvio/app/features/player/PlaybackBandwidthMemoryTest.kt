package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackBandwidthMemoryTest {

    @Test
    fun requiresThreeMeaningfulSamplesBeforeLearning() {
        val memory = PlaybackBandwidthMemory()

        assertNull(memory.initialBitrateEstimate(C.NETWORK_TYPE_WIFI, nowMs = 10_000L))
        assertTrue(memory.record(C.NETWORK_TYPE_WIFI, 10_000_000L, 512L * 1024L, 1_000, 1_000L))
        assertFalse(memory.record(C.NETWORK_TYPE_WIFI, 10_000_000L, 8L * 1024L, 1_000, 2_000L))
        assertFalse(memory.record(C.NETWORK_TYPE_WIFI, 10_000_000L, 512L * 1024L, 0, 3_000L))
        assertTrue(memory.record(C.NETWORK_TYPE_WIFI, 12_000_000L, 512L * 1024L, 1_000, 4_000L))
        assertNull(memory.initialBitrateEstimate(C.NETWORK_TYPE_WIFI, nowMs = 4_000L))

        assertTrue(memory.record(C.NETWORK_TYPE_WIFI, 14_000_000L, 512L * 1024L, 1_000, 5_000L))
        assertEquals(10_800_000L, memory.initialBitrateEstimate(C.NETWORK_TYPE_WIFI, nowMs = 5_000L))
    }

    @Test
    fun oneLowSampleCannotCollapseTheWarmStart() {
        val memory = learnedWifiHistory()

        assertTrue(memory.record(C.NETWORK_TYPE_WIFI, 2_000_000L, 512L * 1024L, 1_000, 4_000L))

        assertEquals(9_000_000L, memory.initialBitrateEstimate(C.NETWORK_TYPE_WIFI, nowMs = 4_000L))
    }

    @Test
    fun twoConsecutiveLowSamplesDownshiftQuickly() {
        val memory = PlaybackBandwidthMemory()
        repeat(7) { index ->
            memory.record(C.NETWORK_TYPE_WIFI, 10_000_000L, 512L * 1024L, 1_000, (index + 1) * 1_000L)
        }
        memory.record(C.NETWORK_TYPE_WIFI, 2_000_000L, 512L * 1024L, 1_000, 8_000L)

        assertTrue(memory.record(C.NETWORK_TYPE_WIFI, 2_000_000L, 512L * 1024L, 1_000, 9_000L))

        // Without the consecutive-low guard the lower percentile remains at 10 Mbps (9 Mbps
        // after headroom). Two low samples instead make the next start conservative at 1.8 Mbps.
        assertEquals(1_800_000L, memory.initialBitrateEstimate(C.NETWORK_TYPE_WIFI, nowMs = 9_000L))
    }

    @Test
    fun oneHighSampleDoesNotEraseConservativeHistory() {
        val memory = PlaybackBandwidthMemory()
        repeat(3) { index ->
            memory.record(C.NETWORK_TYPE_WIFI, 2_000_000L, 512L * 1024L, 1_000, (index + 1) * 1_000L)
        }
        val before = memory.initialBitrateEstimate(C.NETWORK_TYPE_WIFI, nowMs = 3_000L)

        memory.record(C.NETWORK_TYPE_WIFI, 30_000_000L, 512L * 1024L, 1_000, 4_000L)

        assertEquals(before, memory.initialBitrateEstimate(C.NETWORK_TYPE_WIFI, nowMs = 4_000L))
    }

    @Test
    fun historyIsIsolatedByMedia3NetworkType() {
        val memory = learnedWifiHistory()

        assertNull(memory.initialBitrateEstimate(C.NETWORK_TYPE_4G, nowMs = 3_000L))
        memory.record(C.NETWORK_TYPE_4G, 4_000_000L, 512L * 1024L, 1_000, 4_000L)
        memory.record(C.NETWORK_TYPE_4G, 5_000_000L, 512L * 1024L, 1_000, 5_000L)
        memory.record(C.NETWORK_TYPE_4G, 6_000_000L, 512L * 1024L, 1_000, 6_000L)

        assertEquals(4_500_000L, memory.initialBitrateEstimate(C.NETWORK_TYPE_4G, nowMs = 6_000L))
        assertEquals(10_800_000L, memory.initialBitrateEstimate(C.NETWORK_TYPE_WIFI, nowMs = 6_000L))
    }

    @Test
    fun expiredSamplesFallBackToMedia3Defaults() {
        val memory = learnedWifiHistory()
        val expiredAt = 3_000L + PlaybackBandwidthMemory.MAX_SAMPLE_AGE_MS + 1L

        assertNull(memory.initialBitrateEstimate(C.NETWORK_TYPE_WIFI, nowMs = expiredAt))
    }

    @Test
    fun clockRollbackResetsOnlyTheAffectedNetworkHistory() {
        val memory = learnedWifiHistory()
        memory.record(C.NETWORK_TYPE_4G, 4_000_000L, 512L * 1024L, 1_000, 100L)
        memory.record(C.NETWORK_TYPE_4G, 5_000_000L, 512L * 1024L, 1_000, 200L)
        memory.record(C.NETWORK_TYPE_4G, 6_000_000L, 512L * 1024L, 1_000, 300L)

        assertTrue(memory.record(C.NETWORK_TYPE_WIFI, 15_000_000L, 512L * 1024L, 1_000, 500L))

        assertNull(memory.initialBitrateEstimate(C.NETWORK_TYPE_WIFI, nowMs = 500L))
        assertEquals(4_500_000L, memory.initialBitrateEstimate(C.NETWORK_TYPE_4G, nowMs = 500L))
        assertTrue(memory.record(C.NETWORK_TYPE_WIFI, 10_000_000L, 512L * 1024L, 1_000, 1_000L))
        assertTrue(memory.record(C.NETWORK_TYPE_WIFI, 12_000_000L, 512L * 1024L, 1_000, 2_000L))
        assertTrue(memory.record(C.NETWORK_TYPE_WIFI, 14_000_000L, 512L * 1024L, 1_000, 3_000L))

        assertEquals(10_800_000L, memory.initialBitrateEstimate(C.NETWORK_TYPE_WIFI, nowMs = 3_000L))
        assertEquals(4_500_000L, memory.initialBitrateEstimate(C.NETWORK_TYPE_4G, nowMs = 3_000L))
    }

    @Test
    fun unknownAndOfflineNetworksNeverUseLearnedHistory() {
        val memory = PlaybackBandwidthMemory()
        assertFalse(memory.record(C.NETWORK_TYPE_UNKNOWN, 10_000_000L, 512L * 1024L, 1_000, 1_000L))
        assertFalse(memory.record(C.NETWORK_TYPE_OFFLINE, 10_000_000L, 512L * 1024L, 1_000, 2_000L))
        assertFalse(memory.record(C.NETWORK_TYPE_OTHER, 10_000_000L, 512L * 1024L, 1_000, 3_000L))
        assertNull(memory.initialBitrateEstimate(C.NETWORK_TYPE_UNKNOWN, nowMs = 3_000L))
        assertNull(memory.initialBitrateEstimate(C.NETWORK_TYPE_OFFLINE, nowMs = 3_000L))
        assertNull(memory.initialBitrateEstimate(C.NETWORK_TYPE_OTHER, nowMs = 3_000L))
    }

    @Test
    fun outOfRangeBandwidthAndTimeValuesAreIgnored() {
        val memory = PlaybackBandwidthMemory()

        assertFalse(memory.record(C.NETWORK_TYPE_WIFI, -1L, 512L * 1024L, 1_000, 1_000L))
        assertFalse(memory.record(C.NETWORK_TYPE_WIFI, 10_000_000L, -1L, 1_000, 2_000L))
        assertFalse(memory.record(C.NETWORK_TYPE_WIFI, 10_000_000L, 512L * 1024L, -1, 3_000L))
        assertFalse(memory.record(C.NETWORK_TYPE_WIFI, 10_000_000L, 512L * 1024L, 1_000, -1L))
        assertNull(memory.initialBitrateEstimate(C.NETWORK_TYPE_WIFI, nowMs = 3_000L))
    }

    @Test
    fun sampleWindowRemainsBoundedAndUsesRecentObservations() {
        val memory = PlaybackBandwidthMemory()
        repeat(20) { index ->
            memory.record(
                networkType = C.NETWORK_TYPE_WIFI,
                bitrateEstimateBps = 20_000_000L,
                bytesLoaded = 512L * 1024L,
                loadTimeMs = 1_000,
                nowMs = index * 1_000L,
            )
        }

        assertEquals(18_000_000L, memory.initialBitrateEstimate(C.NETWORK_TYPE_WIFI, nowMs = 19_000L))
        assertEquals(PlaybackBandwidthMemory.MAX_SAMPLES_PER_NETWORK_TYPE, memory.sampleCount(C.NETWORK_TYPE_WIFI))
    }

    private fun learnedWifiHistory(): PlaybackBandwidthMemory =
        PlaybackBandwidthMemory().also { memory ->
            memory.record(C.NETWORK_TYPE_WIFI, 10_000_000L, 512L * 1024L, 1_000, 1_000L)
            memory.record(C.NETWORK_TYPE_WIFI, 12_000_000L, 512L * 1024L, 1_000, 2_000L)
            memory.record(C.NETWORK_TYPE_WIFI, 14_000_000L, 512L * 1024L, 1_000, 3_000L)
        }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@androidx.annotation.OptIn(UnstableApi::class)
class BandwidthSampleMaturityTest {

    @Test
    fun waitsForMedia3BandwidthEstimatorEvidenceBeforeRecording() {
        val gate = BandwidthSampleMaturity()
        gate.onInitialBitrateEstimateRequested(C.NETWORK_TYPE_WIFI)

        assertFalse(gate.observe(C.NETWORK_TYPE_WIFI, 256L * 1_024L, 100))
        assertTrue(gate.observe(C.NETWORK_TYPE_WIFI, 256L * 1_024L, 100))
        assertTrue(gate.observe(C.NETWORK_TYPE_WIFI, 16L * 1_024L, 1))
    }

    @Test
    fun canMatureOnElapsedTimeWhenTransfersAreSmall() {
        val gate = BandwidthSampleMaturity()
        gate.onInitialBitrateEstimateRequested(C.NETWORK_TYPE_WIFI)

        assertFalse(gate.observe(C.NETWORK_TYPE_WIFI, 32L * 1_024L, 1_000))
        assertTrue(gate.observe(C.NETWORK_TYPE_WIFI, 32L * 1_024L, 1_000))
    }

    @Test
    fun networkChangeResetsTheWindowAndIgnoresTheMeterResetCallback() {
        val gate = BandwidthSampleMaturity()
        gate.onInitialBitrateEstimateRequested(C.NETWORK_TYPE_WIFI)
        assertFalse(gate.observe(C.NETWORK_TYPE_WIFI, 256L * 1_024L, 1_000))

        gate.onInitialBitrateEstimateRequested(C.NETWORK_TYPE_4G)

        // DefaultBandwidthMeter's network-reset callback can carry the previous network's bytes.
        assertFalse(gate.observe(C.NETWORK_TYPE_4G, 512L * 1_024L, 2_000))
        assertFalse(gate.observe(C.NETWORK_TYPE_4G, 256L * 1_024L, 1_000))
        assertTrue(gate.observe(C.NETWORK_TYPE_4G, 256L * 1_024L, 1_000))
    }

    @Test
    fun unexpectedNetworkChangeAlsoRestartsTheWindow() {
        val gate = BandwidthSampleMaturity()
        gate.onInitialBitrateEstimateRequested(C.NETWORK_TYPE_WIFI)
        assertTrue(gate.observe(C.NETWORK_TYPE_WIFI, 512L * 1_024L, 2_000))

        assertFalse(gate.observe(C.NETWORK_TYPE_4G, 512L * 1_024L, 2_000))
        assertFalse(gate.observe(C.NETWORK_TYPE_4G, 256L * 1_024L, 1_000))
        assertFalse(gate.observe(C.NETWORK_TYPE_4G, 256L * 1_024L, 1_000))
        assertTrue(gate.observe(C.NETWORK_TYPE_4G, 256L * 1_024L, 1_000))
    }

    @Test
    fun unknownOfflineAndMalformedEventsDoNotMatureTheWindow() {
        val gate = BandwidthSampleMaturity()
        gate.onInitialBitrateEstimateRequested(C.NETWORK_TYPE_WIFI)

        assertFalse(gate.observe(C.NETWORK_TYPE_UNKNOWN, 512L * 1_024L, 2_000))
        assertFalse(gate.observe(C.NETWORK_TYPE_OFFLINE, 512L * 1_024L, 2_000))
        assertFalse(gate.observe(C.NETWORK_TYPE_OTHER, 512L * 1_024L, 2_000))
        assertFalse(gate.observe(C.NETWORK_TYPE_WIFI, -1L, 2_000))
        assertFalse(gate.observe(C.NETWORK_TYPE_WIFI, 512L * 1_024L, -1))
        assertFalse(gate.observe(C.NETWORK_TYPE_WIFI, 16L * 1_024L, 1))
    }
}
