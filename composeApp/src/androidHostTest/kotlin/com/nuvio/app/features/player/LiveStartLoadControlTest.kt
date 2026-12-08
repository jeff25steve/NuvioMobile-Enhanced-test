@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import androidx.media3.common.Timeline
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.common.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LiveStartLoadControlTest {
    @Test
    fun allocatorRequestIsForwardedWithThePlayerIdentity() {
        val delegate = RecordingLoadControl()
        val wrapper = LiveStartLoadControl(delegate)

        assertNotNull(wrapper.getAllocator(PlayerId.UNSET))
        assertSame(PlayerId.UNSET, delegate.allocatorPlayerId)
    }

    @Test
    fun preloadingDecisionIsForwardedWithThePlayerIdentity() {
        val timeline = Timeline.EMPTY
        val mediaPeriodId = MediaPeriodId("preload-test")
        val delegate = RecordingLoadControl()
        val wrapper = LiveStartLoadControl(delegate)

        assertTrue(wrapper.shouldContinuePreloading(PlayerId.PRELOAD, timeline, mediaPeriodId, 2_500L))
        assertSame(PlayerId.PRELOAD, delegate.preloadingPlayerId)
        assertSame(timeline, delegate.preloadingTimeline)
        assertSame(mediaPeriodId, delegate.preloadingMediaPeriodId)
        assertEquals(2_500L, delegate.preloadingBufferedDurationUs)
    }

    private class RecordingLoadControl : DefaultLoadControl() {
        var allocatorPlayerId: PlayerId? = null
            private set
        var preloadingPlayerId: PlayerId? = null
            private set
        var preloadingTimeline: Timeline? = null
            private set
        var preloadingMediaPeriodId: MediaPeriodId? = null
            private set
        var preloadingBufferedDurationUs: Long? = null
            private set

        override fun getAllocator(playerId: PlayerId): Allocator {
            allocatorPlayerId = playerId
            return super.getAllocator(playerId)
        }

        override fun shouldContinuePreloading(
            playerId: PlayerId,
            timeline: Timeline,
            mediaPeriodId: MediaPeriodId,
            bufferedDurationUs: Long,
        ): Boolean {
            preloadingPlayerId = playerId
            preloadingTimeline = timeline
            preloadingMediaPeriodId = mediaPeriodId
            preloadingBufferedDurationUs = bufferedDurationUs
            return true
        }
    }
}
