package com.nuvio.app.features.audiosync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSyncPcmRouterTest {
    private class FakeTarget : AudioSyncPcmTarget {
        var receivedBuffers = 0

        override fun wantsPlaybackPcm(mediaTimeUs: Long, durationUs: Long): Boolean = true

        override fun onPlaybackPcm(mono: FloatArray, frames: Int, sampleRate: Int, mediaTimeUs: Long) {
            receivedBuffers++
        }
    }

    @Test
    fun simultaneousPlayerSinksOnlyFeedTheActivePlayerSession() {
        var active: AudioSyncPcmTarget? = null
        var activeSession: Any? = null
        val router = AudioSyncPcmRouter({ active }) { activeSession }
        val firstSession = Any()
        val secondSession = Any()
        val firstSink = router.listenerFor(firstSession)
        val secondSink = router.listenerFor(secondSession)
        val firstController = FakeTarget()
        val secondController = FakeTarget()
        val samples = FloatArray(4)

        active = firstController
        activeSession = firstSession
        assertTrue(firstSink.wantsPlaybackPcm(0L, 250_000L))
        assertFalse(secondSink.wantsPlaybackPcm(0L, 250_000L))
        firstSink.onPlaybackPcm(samples, 4, 16_000, 0L)
        secondSink.onPlaybackPcm(samples, 4, 16_000, 0L)
        assertEquals(1, firstController.receivedBuffers)
        assertEquals(0, secondController.receivedBuffers)

        active = secondController
        activeSession = secondSession
        assertFalse(firstSink.wantsPlaybackPcm(250_000L, 250_000L))
        assertTrue(secondSink.wantsPlaybackPcm(250_000L, 250_000L))
        firstSink.onPlaybackPcm(samples, 4, 16_000, 250_000L)
        secondSink.onPlaybackPcm(samples, 4, 16_000, 250_000L)
        assertEquals(1, firstController.receivedBuffers)
        assertEquals(1, secondController.receivedBuffers)
    }

    @Test
    fun sameSourceUrlFromPreviousPlayerSessionCannotFeedCurrentController() {
        var active: AudioSyncPcmTarget? = null
        var activeSession: Any? = null
        val router = AudioSyncPcmRouter({ active }) { activeSession }
        val oldSession = Any()
        val currentSession = Any()
        val oldSink = router.listenerFor(oldSession)
        val currentSink = router.listenerFor(currentSession)
        val controller = FakeTarget()
        val samples = FloatArray(4)

        active = controller
        activeSession = currentSession

        assertFalse(oldSink.wantsPlaybackPcm(0L, 250_000L))
        assertTrue(currentSink.wantsPlaybackPcm(0L, 250_000L))
        oldSink.onPlaybackPcm(samples, 4, 16_000, 0L)
        currentSink.onPlaybackPcm(samples, 4, 16_000, 0L)

        assertEquals(1, controller.receivedBuffers)
    }

    @Test
    fun detachedControllerLeavesEverySinkInert() {
        val router = AudioSyncPcmRouter({ null }) { null }
        val sink = router.listenerFor(Any())

        assertFalse(sink.wantsPlaybackPcm(0L, 250_000L))
        sink.onPlaybackPcm(FloatArray(4), 4, 16_000, 0L)
    }
}
