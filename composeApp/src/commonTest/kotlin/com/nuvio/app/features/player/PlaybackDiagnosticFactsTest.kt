package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackDiagnosticFactsTest {
    private val currentKey = PlaybackKey("https://synthetic.example/PATH-SECRET", "TITLE-SECRET", 1, 2)

    @Test
    fun currentSnapshotProjectsOnlyBoundedCategoricalFacts() {
        val snapshot = PlayerPlaybackSnapshot(
            isLoading = false, isPlaying = true, positionMs = 5_000L, bufferedPositionMs = 12_500L,
            playbackSpeed = 1.25f, videoWidth = 1920, videoHeight = 1080,
            mediaInfoJson = """{"provider":"PROVIDER-SECRET","url":"https://synthetic.example/?token=TOKEN-SECRET"}""",
            castDeviceName = "DEVICE-SECRET",
        )
        val facts = playbackDiagnosticFacts(currentKey, currentKey, snapshot, AndroidPlaybackEngine.ExoPlayer,
            false, PlaybackDiagnosticQuality.Adaptive)
        assertEquals(PlaybackDiagnosticState.Playing, facts.state)
        assertEquals(PlaybackDiagnosticEngine.ExoPlayer, facts.engine)
        assertEquals(7, facts.bufferedAheadSeconds)
        assertEquals(1920, facts.videoWidth)
        assertEquals(1080, facts.videoHeight)
        assertEquals(1.25f, facts.speed)
        val message = facts.logMessage()
        assertTrue(message.contains("state=playing"))
        assertTrue(message.contains("quality=adaptive"))
        assertFalse(message.contains("SECRET"))
        assertFalse(message.contains("https"))
        assertFalse(message.contains("position"))
    }

    @Test
    fun staleSnapshotCannotContributePreviousSourceFacts() {
        val stale = currentKey.copy(videoId = "other-episode")
        val facts = playbackDiagnosticFacts(currentKey, stale,
            PlayerPlaybackSnapshot(isLoading = false, isPlaying = true, videoWidth = 3840, videoHeight = 2160),
            AndroidPlaybackEngine.ExoPlayer, false, PlaybackDiagnosticQuality.Selected)
        assertEquals(PlaybackDiagnosticState.Unavailable, facts.state)
        assertEquals(PlaybackDiagnosticEngine.Unknown, facts.engine)
        assertNull(facts.videoWidth)
        assertNull(facts.videoHeight)
        assertNull(facts.bufferedAheadSeconds)
        assertNull(facts.speed)
    }

    @Test
    fun distinguishesOpeningBufferingPausedEndedAndRemoteWithoutRawDeviceName() {
        fun state(snapshot: PlayerPlaybackSnapshot) =
            playbackDiagnosticFacts(currentKey, currentKey, snapshot, null, false, PlaybackDiagnosticQuality.Source).state
        assertEquals(PlaybackDiagnosticState.Opening, state(PlayerPlaybackSnapshot()))
        assertEquals(PlaybackDiagnosticState.Buffering, state(PlayerPlaybackSnapshot(isLoading = true, isOpening = false)))
        assertEquals(PlaybackDiagnosticState.Paused, state(PlayerPlaybackSnapshot(isLoading = false)))
        assertEquals(PlaybackDiagnosticState.Ended, state(PlayerPlaybackSnapshot(isLoading = false, isEnded = true)))
        val remote = playbackDiagnosticFacts(currentKey, currentKey,
            PlayerPlaybackSnapshot(isLoading = false, castDeviceName = "PRIVATE-NAME"),
            AndroidPlaybackEngine.ExoPlayer, true, PlaybackDiagnosticQuality.Source)
        assertEquals(PlaybackDiagnosticEngine.Remote, remote.engine)
        assertFalse(remote.logMessage().contains("PRIVATE"))
    }

    @Test
    fun malformedOrUnknownMetricsStayUnknownRatherThanInvented() {
        val snapshot = PlayerPlaybackSnapshot(isLoading = false,
            positionMs = -1, bufferedPositionMs = Long.MAX_VALUE,
            playbackSpeed = Float.NaN, videoWidth = -1, videoHeight = Int.MAX_VALUE)
        val facts = playbackDiagnosticFacts(currentKey, currentKey, snapshot,
            AndroidPlaybackEngine.Auto, false, PlaybackDiagnosticQuality.Source)
        assertEquals(PlaybackDiagnosticEngine.Unknown, facts.engine)
        assertNull(facts.bufferedAheadSeconds)
        assertNull(facts.speed)
        assertNull(facts.videoWidth)
        assertNull(facts.videoHeight)
        val noBuffer = playbackDiagnosticFacts(currentKey, currentKey,
            snapshot.copy(positionMs = 20, bufferedPositionMs = 0),
            null, false, PlaybackDiagnosticQuality.Source)
        assertNull(noBuffer.bufferedAheadSeconds)
    }
}
