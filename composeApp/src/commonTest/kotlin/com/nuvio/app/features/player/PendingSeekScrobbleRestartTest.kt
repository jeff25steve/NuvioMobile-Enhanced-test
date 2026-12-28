package com.nuvio.app.features.player
import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.tracking.TrackingMediaKind
import com.nuvio.app.features.tracking.TrackingMediaReference
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PendingSeekScrobbleRestartTest {
    private val key = PlaybackKey("shared-source", "shared-video", 1, 2)
    private val controller = Any()
    private val playback = SeekPlaybackOwnership(key, 7, "show-a", "series", controller)
    private val media = TrackingMediaReference(TrackingMediaKind.SHOW, title = "Old episode")

    @Test
    fun validPausedRestartKeepsOriginalMediaAndPlayback() {
        val token = PendingSeekScrobbleRestart(playback, 7, 9L, owner { true }, media)
        assertTrue(token.isCurrent(playback, 7, 9L))
        assertSame(media, token.media)
    }

    @Test
    fun pausedTokenCannotSurviveSameProfileAccountAba() {
        var accountEpoch = 1
        val token = PendingSeekScrobbleRestart(playback, 7, 9L, owner { accountEpoch == 1 }, media)
        accountEpoch = 2
        assertFalse(token.isCurrent(playback, 7, 9L))
    }

    @Test
    fun pausedTokenCannotSurviveProfileRevisionOrNewController() {
        val token = PendingSeekScrobbleRestart(playback, 7, 9L, owner { true }, media)
        assertFalse(token.isCurrent(playback, 7, 10L))
        assertFalse(token.isCurrent(playback, 8, 9L))
        assertFalse(token.isCurrent(SeekPlaybackOwnership(key, 7, "show-a", "series", Any()), 7, 9L))
        assertFalse(token.isCurrent(SeekPlaybackOwnership(key.copy(episodeNumber = 3), 7, "show-a", "series", controller), 7, 9L))
    }

    @Test
    fun revocationBetweenPlaybackResumeAndQueuedStartPreventsDispatch() = runTest {
        var current = true
        val token = PendingSeekScrobbleRestart(playback, 7, 9L, owner { current }, media)
        assertTrue(token.isCurrent(playback, 7, 9L))
        var starts = 0
        val job = launch {
            runSeekScrobbleStartIfCurrent(
                isCurrentPlayback = { token.isCurrent(playback, 7, 9L) },
                isShortDuration = { false },
                start = { starts++ },
            )
        }
        current = false
        runCurrent()
        job.join()
        assertEquals(0, starts)
    }

    private fun owner(current: () -> Boolean) = MetadataAccessOwner(Any()) { run ->
        if (current()) { run(); true } else false
    }
}
