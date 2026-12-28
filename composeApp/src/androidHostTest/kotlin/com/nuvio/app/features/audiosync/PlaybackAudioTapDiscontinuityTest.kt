@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.audiosync

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

class PlaybackAudioTapDiscontinuityTest {
    private val format = Format.Builder()
        .setSampleMimeType(MimeTypes.AUDIO_RAW)
        .setPcmEncoding(C.ENCODING_PCM_16BIT)
        .setChannelCount(2)
        .setSampleRate(48_000)
        .build()

    @Test
    fun eachSinkClockResetAlsoNotifiesLivePcmAnalysis() {
        val delegated = mutableListOf<String>()
        val listener = RecordingListener()
        val tap = PlaybackAudioTap(sink(delegated), listener)
        tap.configure(AudioSink.AudioSinkConfig.Builder(format).build())
        tap.setOutputStreamOffsetUs(500_000L)
        tap.flush()
        tap.handleDiscontinuity()
        assertEquals(4, listener.gaps)
        assertEquals(listOf("configure", "setOutputStreamOffsetUs", "flush", "handleDiscontinuity"), delegated)
    }

    @Test
    fun analysisGapCallbackCannotPreventActualAudioSinkFlush() {
        val delegated = mutableListOf<String>()
        val listener = RecordingListener(throwOnGap = true)
        val tap = PlaybackAudioTap(sink(delegated), listener)
        tap.flush()
        assertEquals(1, listener.gaps)
        assertEquals(listOf("flush"), delegated)
    }

    private fun sink(calls: MutableList<String>): AudioSink = Proxy.newProxyInstance(
        AudioSink::class.java.classLoader,
        arrayOf(AudioSink::class.java),
    ) { _, method, _ ->
        calls += method.name
        null
    } as AudioSink

    private class RecordingListener(private val throwOnGap: Boolean = false) : PlaybackPcmListener {
        var gaps = 0

        override fun isPlaybackPcmActive(): Boolean = false
        override fun wantsPlaybackPcm(mediaTimeUs: Long, durationUs: Long): Boolean = false
        override fun onPlaybackPcm(mono: FloatArray, frames: Int, sampleRate: Int, mediaTimeUs: Long) = Unit
        override fun onPlaybackPcmDiscontinuity() {
            gaps++
            if (throwOnGap) error("analysis callback failed")
        }
    }
}
