package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi

/**
 * A process-local, network-type-scoped memory of recent Media3 throughput estimates.
 *
 * This is only used to seed a future adaptive playback session. Media3 continues to own
 * in-session bandwidth measurement and track adaptation; no history is persisted or tied to
 * URLs, hosts, accounts, or content identifiers.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class PlaybackBandwidthMemory(
    private val maxSamplesPerNetworkType: Int = MAX_SAMPLES_PER_NETWORK_TYPE,
    private val maxSampleAgeMs: Long = MAX_SAMPLE_AGE_MS,
) {
    private data class Sample(
        val bitrateEstimateBps: Long,
        val observedAtMs: Long,
    )

    private val samplesByNetworkType = mutableMapOf<Int, MutableList<Sample>>()

    init {
        require(maxSamplesPerNetworkType >= MIN_SAMPLES_FOR_ESTIMATE)
        require(maxSampleAgeMs > 0L)
    }

    @Synchronized
    fun record(
        networkType: Int,
        bitrateEstimateBps: Long,
        bytesLoaded: Long,
        loadTimeMs: Int,
        nowMs: Long,
    ): Boolean {
        if (!isUsableNetworkType(networkType) || nowMs < 0L) return false
        if (bitrateEstimateBps !in MIN_MEASURED_BITRATE_BPS..MAX_MEASURED_BITRATE_BPS) return false
        if (bytesLoaded < MIN_SAMPLE_BYTES || loadTimeMs < MIN_SAMPLE_LOAD_TIME_MS) return false

        val samples = samplesByNetworkType.getOrPut(networkType) { mutableListOf() }
        if (samples.lastOrNull()?.let { nowMs < it.observedAtMs } == true) {
            // elapsedRealtime should be monotonic. If the clock source changes, do not mix epochs.
            samples.clear()
        }
        pruneExpired(samples, nowMs)
        samples += Sample(bitrateEstimateBps, nowMs)
        while (samples.size > maxSamplesPerNetworkType) samples.removeAt(0)
        return true
    }

    @Synchronized
    fun initialBitrateEstimate(networkType: Int, nowMs: Long): Long? {
        if (!isUsableNetworkType(networkType) || nowMs < 0L) return null
        val samples = samplesByNetworkType[networkType] ?: return null
        if (samples.any { it.observedAtMs > nowMs }) {
            // A monotonic-clock rollback invalidates this bucket, not other network types.
            samples.clear()
            return null
        }
        pruneExpired(samples, nowMs)
        if (samples.size < MIN_SAMPLES_FOR_ESTIMATE) return null

        val sortedRates = samples.map(Sample::bitrateEstimateBps).sorted()
        val lowerConfidenceIndex = ((sortedRates.lastIndex * LOWER_CONFIDENCE_PERCENT) + 50) / 100
        val lowerConfidenceRate = sortedRates[lowerConfidenceIndex]
        val previousRate = samples[samples.lastIndex - 1].bitrateEstimateBps
        val latestRate = samples.last().bitrateEstimateBps
        val downshiftThreshold = lowerConfidenceRate * FAST_DOWNSHIFT_THRESHOLD_PERCENT / 100

        // Two consecutive materially weaker estimates trigger a fast downshift. A single
        // transient sample cannot collapse the warm start; the lower percentile still keeps
        // upward adaptation deliberately slower than downward adaptation.
        val confidenceRate = if (
            previousRate <= downshiftThreshold && latestRate <= downshiftThreshold
        ) {
            minOf(previousRate, latestRate)
        } else {
            lowerConfidenceRate
        }
        val safeInitialRate = confidenceRate * INITIAL_HEADROOM_PERCENT / 100
        if (safeInitialRate < MIN_INITIAL_BITRATE_BPS) return null
        return safeInitialRate.coerceAtMost(MAX_INITIAL_BITRATE_BPS)
    }

    @Synchronized
    fun sampleCount(networkType: Int): Int = samplesByNetworkType[networkType]?.size ?: 0

    private fun pruneExpired(samples: MutableList<Sample>, nowMs: Long) {
        samples.removeAll { nowMs - it.observedAtMs > maxSampleAgeMs }
    }

    private fun isUsableNetworkType(networkType: Int): Boolean =
        networkType != C.NETWORK_TYPE_UNKNOWN && networkType != C.NETWORK_TYPE_OFFLINE

    companion object {
        const val MAX_SAMPLES_PER_NETWORK_TYPE = 9
        const val MAX_SAMPLE_AGE_MS = 10 * 60 * 1_000L
        const val MIN_SAMPLES_FOR_ESTIMATE = 3
        const val MIN_SAMPLE_BYTES = 256L * 1_024L
        const val MIN_SAMPLE_LOAD_TIME_MS = 750
        const val MIN_MEASURED_BITRATE_BPS = 128_000L
        const val MAX_MEASURED_BITRATE_BPS = 250_000_000L
        const val MIN_INITIAL_BITRATE_BPS = 96_000L
        const val MAX_INITIAL_BITRATE_BPS = 100_000_000L
        const val LOWER_CONFIDENCE_PERCENT = 35
        const val FAST_DOWNSHIFT_THRESHOLD_PERCENT = 75
        const val INITIAL_HEADROOM_PERCENT = 90
    }
}

internal object PlaybackBandwidthHistory {
    private val memory = PlaybackBandwidthMemory()

    fun record(
        networkType: Int,
        bitrateEstimateBps: Long,
        bytesLoaded: Long,
        loadTimeMs: Int,
        nowMs: Long,
    ): Boolean = memory.record(networkType, bitrateEstimateBps, bytesLoaded, loadTimeMs, nowMs)

    fun initialBitrateEstimate(networkType: Int, nowMs: Long): Long? =
        memory.initialBitrateEstimate(networkType, nowMs)
}