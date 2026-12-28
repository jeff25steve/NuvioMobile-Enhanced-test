package com.nuvio.app.features.audiosync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSyncPcmRouterTest {
    private class FakeTarget : AudioSyncPcmTarget {
        var receivedBuffers = 0
        var playbackPcmActive = true
        var gaps = 0

        override fun isPlaybackPcmActive(): Boolean = playbackPcmActive

        override fun onPlaybackPcmDiscontinuity() { gaps++ }

        override fun wantsPlaybackPcm(mediaTimeUs: Long, durationUs: Long): Boolean = true

        override fun onPlaybackPcm(mono: FloatArray, frames: Int, sampleRate: Int, mediaTimeUs: Long) {
            receivedBuffers++
        }
    }

    @Test
    fun inactiveOrWrongSessionTargetKeepsPlaybackTapInert() {
        var activeRoute: AudioSyncPcmRoute? = null
        val router = AudioSyncPcmRouter { activeRoute }
        val session = Any()
        val listener = router.listenerFor(session)
        val target = FakeTarget().apply { playbackPcmActive = false }

        assertFalse(listener.isPlaybackPcmActive())
        activeRoute = AudioSyncPcmRoute(target, session)
        assertFalse(listener.isPlaybackPcmActive())

        target.playbackPcmActive = true
        assertTrue(listener.isPlaybackPcmActive())
        activeRoute = AudioSyncPcmRoute(target, Any())
        assertFalse(listener.isPlaybackPcmActive())
    }

    @Test
    fun simultaneousPlayerSinksOnlyFeedTheActivePlayerSession() {
        var activeRoute: AudioSyncPcmRoute? = null
        val router = AudioSyncPcmRouter { activeRoute }
        val firstSession = Any()
        val secondSession = Any()
        val firstSink = router.listenerFor(firstSession)
        val secondSink = router.listenerFor(secondSession)
        val firstController = FakeTarget()
        val secondController = FakeTarget()
        val samples = FloatArray(4)

        activeRoute = AudioSyncPcmRoute(firstController, firstSession)
        assertTrue(firstSink.wantsPlaybackPcm(0L, 250_000L))
        assertFalse(secondSink.wantsPlaybackPcm(0L, 250_000L))
        firstSink.onPlaybackPcm(samples, 4, 16_000, 0L)
        secondSink.onPlaybackPcm(samples, 4, 16_000, 0L)
        assertEquals(1, firstController.receivedBuffers)
        assertEquals(0, secondController.receivedBuffers)

        activeRoute = AudioSyncPcmRoute(secondController, secondSession)
        assertFalse(firstSink.wantsPlaybackPcm(250_000L, 250_000L))
        assertTrue(secondSink.wantsPlaybackPcm(250_000L, 250_000L))
        firstSink.onPlaybackPcm(samples, 4, 16_000, 250_000L)
        secondSink.onPlaybackPcm(samples, 4, 16_000, 250_000L)
        assertEquals(1, firstController.receivedBuffers)
        assertEquals(1, secondController.receivedBuffers)
    }

    @Test
    fun sameSourceUrlFromPreviousPlayerSessionCannotFeedCurrentController() {
        var activeRoute: AudioSyncPcmRoute? = null
        val router = AudioSyncPcmRouter { activeRoute }
        val oldSession = Any()
        val currentSession = Any()
        val oldSink = router.listenerFor(oldSession)
        val currentSink = router.listenerFor(currentSession)
        val controller = FakeTarget()
        val samples = FloatArray(4)

        activeRoute = AudioSyncPcmRoute(controller, currentSession)

        assertFalse(oldSink.wantsPlaybackPcm(0L, 250_000L))
        assertTrue(currentSink.wantsPlaybackPcm(0L, 250_000L))
        oldSink.onPlaybackPcm(samples, 4, 16_000, 0L)
        currentSink.onPlaybackPcm(samples, 4, 16_000, 0L)

        assertEquals(1, controller.receivedBuffers)
    }

    @Test
    fun onlyTheExactActivePlayerMayDeliverPcmGaps() {
        var route: AudioSyncPcmRoute? = null
        val router = AudioSyncPcmRouter { route }
        val firstKey = Any()
        val secondKey = Any()
        val old = router.listenerFor(firstKey)
        val current = router.listenerFor(secondKey)
        val target = FakeTarget().apply { playbackPcmActive = false }
        route = AudioSyncPcmRoute(target, firstKey)
        old.onPlaybackPcmDiscontinuity()
        current.onPlaybackPcmDiscontinuity()
        assertEquals(1, target.gaps)
        route = AudioSyncPcmRoute(target, secondKey)
        old.onPlaybackPcmDiscontinuity()
        current.onPlaybackPcmDiscontinuity()
        assertEquals(2, target.gaps)
        route = null
        old.onPlaybackPcmDiscontinuity()
        current.onPlaybackPcmDiscontinuity()
        assertEquals(2, target.gaps)
    }

    @Test
    fun detachedControllerLeavesEverySinkInert() {
        val router = AudioSyncPcmRouter { null }
        val sink = router.listenerFor(Any())

        assertFalse(sink.wantsPlaybackPcm(0L, 250_000L))
        sink.onPlaybackPcm(FloatArray(4), 4, 16_000, 0L)
    }
}
