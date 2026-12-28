package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudioTrackGroupOverrideTest {
    @Test
    fun manualAudioGroupSelectionDoesNotPinUnsupportedFirstFormat() {
        val group = group(
            support = intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE, C.FORMAT_HANDLED),
        )
        assertEquals(listOf(1), explicitAudioTrackGroupOverrideIndices(group))
    }

    @Test
    fun preservesMedia3sCurrentAdaptiveSelectionInsteadOfPinningFirstFormat() {
        val group = group(
            adaptive = true,
            support = intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED, C.FORMAT_HANDLED),
            selected = booleanArrayOf(false, true, true),
        )
        assertEquals(listOf(1, 2), explicitAudioTrackGroupOverrideIndices(group))
    }

    @Test
    fun preservesSupportedCurrentlySelectedFixedRepresentation() {
        val group = group(
            support = intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED),
            selected = booleanArrayOf(false, true),
        )
        assertEquals(listOf(1), explicitAudioTrackGroupOverrideIndices(group))
    }

    @Test
    fun doesNotInventAdaptiveSetForAnUnselectedGroup() {
        val group = group(
            adaptive = true,
            support = intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED),
        )
        assertEquals(listOf(0), explicitAudioTrackGroupOverrideIndices(group))
    }

    @Test
    fun keepsExistingFallbackWhenNoRepresentationIsFullySupported() {
        val group = group(
            support = intArrayOf(C.FORMAT_EXCEEDS_CAPABILITIES, C.FORMAT_UNSUPPORTED_SUBTYPE),
        )
        assertEquals(listOf(0), explicitAudioTrackGroupOverrideIndices(group))
    }

    @Test
    fun ignoresUnsupportedSelectionWhenAnotherRepresentationIsFullySupported() {
        val group = group(
            support = intArrayOf(C.FORMAT_EXCEEDS_CAPABILITIES, C.FORMAT_HANDLED),
            selected = booleanArrayOf(true, false),
        )
        assertEquals(listOf(1), explicitAudioTrackGroupOverrideIndices(group))
    }

    private fun group(
        adaptive: Boolean = false,
        support: IntArray,
        selected: BooleanArray = BooleanArray(support.size),
    ): Tracks.Group {
        val formats = Array(support.size) { index ->
            Format.Builder()
                .setId("audio-$index")
                .setLanguage("en")
                .setSampleMimeType(MimeTypes.AUDIO_AAC)
                .setAverageBitrate(96_000 + index * 64_000)
                .build()
        }
        return Tracks.Group(TrackGroup("audio", *formats), adaptive, support, selected)
    }
}
