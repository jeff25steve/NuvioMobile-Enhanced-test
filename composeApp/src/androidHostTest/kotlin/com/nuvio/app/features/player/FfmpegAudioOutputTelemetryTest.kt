package com.nuvio.app.features.player

import androidx.media3.common.C
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FfmpegAudioOutputTelemetryTest {
    class LegacyRenderer
    class RichRenderer(var channels: Int = 2, var rate: Int = 48000) {
        var fail: Boolean = false
        fun getActiveDecoderName(): String = "aac"
        fun getActiveOutputChannelCount(): Int {
            check(!fail)
            return channels
        }
        fun getActiveOutputSampleRate(): Int = rate
        fun getActiveOutputEncoding(): Int = C.ENCODING_PCM_16BIT
    }

    @Test
    fun legacyAarMissingMethodsAreDiscoveredOnceWithoutChangingOutput() {
        var lookups = 0
        val telemetry = FfmpegAudioOutputTelemetry { type, name ->
            lookups++
            type.getMethod(name)
        }
        val legacy = LegacyRenderer()
        val expected = ExoFfmpegAudioOutputSnapshot(true, null, 0, 0, C.ENCODING_INVALID, false)
        repeat(2_000) {
            assertEquals(expected, telemetry.snapshot(legacy, true))
        }
        assertEquals(4, lookups)
        assertFalse(telemetry.snapshot(legacy, false).active)
        assertEquals(4, lookups)
    }

    @Test
    fun supportedApiReadsCurrentValuesAndDoesNotBindToFirstRenderer() {
        var lookups = 0
        val telemetry = FfmpegAudioOutputTelemetry { type, name ->
            lookups++
            type.getMethod(name)
        }
        val first = RichRenderer()
        assertEquals(
            ExoFfmpegAudioOutputSnapshot(true, "aac", 2, 48000, C.ENCODING_PCM_16BIT, true),
            telemetry.snapshot(first, true),
        )
        first.channels = 6
        first.rate = 96000
        assertEquals(6, telemetry.snapshot(first, true).channelCount)
        assertEquals(96000, telemetry.snapshot(first, true).sampleRate)
        assertEquals(8, telemetry.snapshot(RichRenderer(8, 44100), true).channelCount)
        first.fail = true
        val failing = telemetry.snapshot(first, true)
        assertTrue(failing.outputTelemetryAvailable)
        assertEquals(0, failing.channelCount)
        first.fail = false
        assertEquals(6, telemetry.snapshot(first, true).channelCount)
        assertEquals(4, lookups)

        assertFalse(telemetry.snapshot(LegacyRenderer(), true).outputTelemetryAvailable)
        assertEquals(8, lookups)
        assertEquals(6, telemetry.snapshot(first, true).channelCount)
        assertEquals(12, lookups)
    }

    @Test
    fun transientLookupFailureDoesNotPermanentlyHideOutputCapability() {
        var channelLookups = 0
        val telemetry = FfmpegAudioOutputTelemetry { type, name ->
            if (name == "getActiveOutputChannelCount" && channelLookups++ == 0) {
                throw SecurityException("synthetic transient failure")
            }
            type.getMethod(name)
        }
        val renderer = RichRenderer()
        val first = telemetry.snapshot(renderer, true)
        // The legacy implementation checked capability first, then retried
        // the getter lookup independently in the same snapshot.
        assertFalse(first.outputTelemetryAvailable)
        assertEquals(2, first.channelCount)
        assertEquals(2, channelLookups)
        val recovered = telemetry.snapshot(renderer, true)
        assertTrue(recovered.outputTelemetryAvailable)
        assertEquals(2, recovered.channelCount)
        assertEquals(2, channelLookups)
    }
}
