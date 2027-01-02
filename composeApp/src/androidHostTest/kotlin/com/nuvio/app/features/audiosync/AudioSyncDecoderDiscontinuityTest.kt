package com.nuvio.app.features.audiosync

import android.app.Application
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AudioSyncDecoderDiscontinuityTest {
    private val weights by lazy {
        SileroVadWeights.read(File("resources/src/commonMain/composeResources/files/silero_vad_v5_16k.bin").readBytes())
    }
    private val pcm = FloatArray(SileroVad.CHUNK_SAMPLES) { index -> (index % 17) * 0.01f }

    @Test
    fun explicitDiscontinuityRestartsPlaybackEvidenceEvenAtContiguousPts() {
        val timeline = SpeechTimeline()
        val capture = SpeechAnalyzer(SileroVad(weights), timeline)
        val live = SpeechAnalyzer(SileroVad(weights), timeline)
        val recorder = Recorder(finalFrame = 9)
        live.chunkListener = recorder
        val decoder = AudioSyncDecoder(capture, live)
        try {
            offer(decoder, 0..4)
            assertTrue(recorder.first.await(10, TimeUnit.SECONDS), decoder.diagnostics())
            decoder.discontinuity()
            // Changing the selected audio track can retain the exact next PTS. The
            // explicit discontinuity must still prevent state from the old track.
            offer(decoder, 5..9)
            assertTrue(recorder.last.await(10, TimeUnit.SECONDS), decoder.diagnostics())
            assertEquals(listOf(4, 9), recorder.frames())
            assertTrue(timeline.snapshot(5, 9).all { it.isNaN() }, "normal VAD warmup is required after track switch")
        } finally {
            decoder.release()
        }
    }

    @Test
    fun encodedQueuePressureDoesNotResetIndependentPlaybackEvidence() {
        val timeline = SpeechTimeline()
        val live = SpeechAnalyzer(SileroVad(weights), timeline)
        val recorder = Recorder(finalFrame = 5)
        live.chunkListener = recorder
        val decoder = AudioSyncDecoder(SpeechAnalyzer(SileroVad(weights), timeline), live)
        try {
            offer(decoder, 0..4)
            assertTrue(recorder.first.await(10, TimeUnit.SECONDS), decoder.diagnostics())
            // This encoded buffer exceeds the bounded capture queue and is rejected
            // without being copied or decoded. The unrelated PCM path is continuous.
            val oversized = ByteArray(8 * 1024 * 1024 + 1)
            val format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build()
            assertFalse(decoder.offer(format, 5 * SpeechTimeline.FRAME_DURATION_US, oversized, 0, oversized.size))
            offer(decoder, 5..5)
            assertTrue(recorder.last.await(10, TimeUnit.SECONDS), decoder.diagnostics())
            assertEquals(listOf(4, 5), recorder.frames())
        } finally {
            decoder.release()
        }
    }

    @Test
    fun sharedSpotAnalyzerReceivesOneExplicitReset() {
        val analyzer = SpeechAnalyzer(SileroVad(weights), SpeechTimeline())
        val recorder = Recorder(finalFrame = 9)
        analyzer.chunkListener = recorder
        val decoder = AudioSyncDecoder(analyzer, analyzer)
        try {
            offer(decoder, 0..4)
            assertTrue(recorder.first.await(10, TimeUnit.SECONDS), decoder.diagnostics())
            val before = recorder.resets.get()
            decoder.discontinuity()
            offer(decoder, 5..9)
            assertTrue(recorder.last.await(10, TimeUnit.SECONDS), decoder.diagnostics())
            assertEquals(listOf(4, 9), recorder.frames())
            // One reset at the discontinuity and one at the following run start.
            assertEquals(before + 2, recorder.resets.get())
        } finally {
            decoder.release()
        }
    }

    @Test
    fun liveSinkGapDropsQueuedPcmWithoutResettingCaptureAnalyzer() {
        val timeline = SpeechTimeline()
        val capture = SpeechAnalyzer(SileroVad(weights), timeline)
        val live = SpeechAnalyzer(SileroVad(weights), timeline)
        val captureResets = AtomicInteger()
        capture.chunkListener = object : SpeechAnalyzer.ChunkListener {
            override fun onChunk(frame: Int, chunk: FloatArray, probability: Float) = Unit
            override fun onReset() { captureResets.incrementAndGet() }
        }
        val frames = mutableListOf<Int>()
        val first = CountDownLatch(1)
        val unblock = CountDownLatch(1)
        val last = CountDownLatch(1)
        live.chunkListener = object : SpeechAnalyzer.ChunkListener {
            override fun onChunk(frame: Int, chunk: FloatArray, probability: Float) {
                synchronized(frames) { frames += frame }
                if (frame == 4) {
                    first.countDown()
                    unblock.await(10, TimeUnit.SECONDS)
                }
                if (frame == 11) last.countDown()
            }
            override fun onReset() = Unit
        }
        val decoder = AudioSyncDecoder(capture, live)
        try {
            offer(decoder, 0..4)
            assertTrue(first.await(10, TimeUnit.SECONDS), decoder.diagnostics())
            // The worker is blocked in the preceding callback, so these two old
            // PCM buffers are definitely queued when the sink announces its gap.
            offer(decoder, 5..6)
            decoder.playbackDiscontinuity()
            offer(decoder, 7..11)
            unblock.countDown()
            assertTrue(last.await(10, TimeUnit.SECONDS), decoder.diagnostics())
            assertEquals(listOf(4, 11), synchronized(frames) { frames.toList() })
            assertTrue(timeline.snapshot(5, 11).all { it.isNaN() })
            assertEquals(0, captureResets.get(), "live gap must not reset encoded capture")
        } finally {
            unblock.countDown()
            decoder.release()
        }
    }

    private fun offer(decoder: AudioSyncDecoder, frames: IntRange) {
        for (frame in frames) {
            decoder.offerPlaybackPcm(pcm, pcm.size, SileroVad.SAMPLE_RATE, frame * SpeechTimeline.FRAME_DURATION_US)
        }
    }

    private class Recorder(private val finalFrame: Int) : SpeechAnalyzer.ChunkListener {
        private val frames = mutableListOf<Int>()
        val first = CountDownLatch(1)
        val last = CountDownLatch(1)
        val resets = AtomicInteger()

        override fun onChunk(frame: Int, chunk: FloatArray, probability: Float) {
            synchronized(frames) { frames += frame }
            if (frame == 4) first.countDown()
            if (frame == finalFrame) last.countDown()
        }

        override fun onReset() {
            resets.incrementAndGet()
        }

        fun frames(): List<Int> = synchronized(frames) { frames.toList() }
    }
}
