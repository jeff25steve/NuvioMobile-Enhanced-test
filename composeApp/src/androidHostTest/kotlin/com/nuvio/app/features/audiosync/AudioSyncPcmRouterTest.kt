package com.nuvio.app.features.audiosync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSyncPcmRouterTest {
    private class FakeTarget(
        override val currentSourceKey: String,
    ) : AudioSyncPcmTarget {
        var receivedBuffers = 0

        override fun wantsPlaybackPcm(mediaTimeUs: Long, durationUs: Long): Boolean = true

        override fun onPlaybackPcm(mono: FloatArray, frames: Int, sampleRate: Int, mediaTimeUs: Long) {
            receivedBuffers++
        }
    }

    @Test
    fun simultaneousPlayerSinksOnlyFeedTheActiveControllersMatchingSource() {
        var active: AudioSyncPcmTarget? = null
        val router = AudioSyncPcmRouter { active }
        val firstSink = router.listenerFor("source-a")
        val secondSink = router.listenerFor("source-b")
        val firstController = FakeTarget("source-a")
        val secondController = FakeTarget("source-b")
        val samples = FloatArray(4)

        active = firstController
        assertTrue(firstSink.wantsPlaybackPcm(0L, 250_000L))
        assertFalse(secondSink.wantsPlaybackPcm(0L, 250_000L))
        firstSink.onPlaybackPcm(samples, 4, 16_000, 0L)
        secondSink.onPlaybackPcm(samples, 4, 16_000, 0L)
        assertEquals(1, firstController.receivedBuffers)
        assertEquals(0, secondController.receivedBuffers)

        active = secondController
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
        val controller = FakeTarget("same-source-url")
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
        val router = AudioSyncPcmRouter { null }
        val sink = router.listenerFor("source-a")

        assertFalse(sink.wantsPlaybackPcm(0L, 250_000L))
        sink.onPlaybackPcm(FloatArray(4), 4, 16_000, 0L)
    }
}
