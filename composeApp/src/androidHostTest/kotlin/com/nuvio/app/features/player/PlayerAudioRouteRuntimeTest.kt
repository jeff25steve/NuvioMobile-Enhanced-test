package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.ui.Modifier
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerAudioRouteRuntimeTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Before
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        listOf("nuvio_player_track_preferences", "nuvio_watch_progress").forEach {
            context.getSharedPreferences(it, android.content.Context.MODE_PRIVATE).edit().clear().commit()
        }
        PlayerTrackPreferenceStorage.initialize(context)
        WatchProgressRepository.clearLocalState()
    }

    @After
    fun cleanup() {
        scope.cancel()
        WatchProgressRepository.clearLocalState()
    }

    @Test
    fun remoteExplicitPlayDoesNotAuthorizeAutomaticLocalCastHandoff() {
        val runtime = runtime()
        val controller = RecordingController()
        runtime.playerController = controller
        runtime.onCurrentAudioRoutePlaybackIntentChanged(false)
        assertFalse(runtime.shouldPlay)
        controller.remote = true
        runtime.requestExplicitPlayback()
        assertTrue(runtime.shouldPlay)
        assertTrue(runtime.audioRoutePaused)
        assertEquals(1, controller.remotePlays)

        controller.remote = false
        assertFalse(runtime.shouldPlay)
        assertTrue(runtime.localAudioRouteBlocked)
        runtime.shouldPlay = true
        assertFalse(runtime.shouldPlay)
        runtime.requestExplicitPlayback()
        assertTrue(runtime.shouldPlay)
        assertFalse(runtime.audioRoutePaused)
        assertEquals(1, controller.localPlays)
    }

    @Test
    fun automaticEngineIdentityResetPreservesTerminalPauseAndOnlyCancelsAutomaticCountdown() {
        val runtime = runtime()
        runtime.resetIdentityStateIfNeeded()
        runtime.nextEpisodeAutoPlayAutomatic = true
        runtime.onCurrentAudioRoutePlaybackIntentChanged(false)
        assertFalse(runtime.nextEpisodeAutoPlayAutomatic)
        runtime.playbackEngineOverride = AndroidPlaybackEngine.Libmpv
        runtime.resetIdentityStateIfNeeded()
        assertFalse(runtime.shouldPlay)
        assertTrue(runtime.audioRoutePaused)
    }

    @Test
    fun remotePlayAndSameLaunchOwnerDriftStillCannotAuthorizeLocalHandoff() {
        val runtime = runtime()
        val controller = RecordingController()
        runtime.playerController = controller
        runtime.onCurrentAudioRoutePlaybackIntentChanged(false)
        controller.remote = true
        runtime.requestExplicitPlayback()
        assertTrue(runtime.shouldPlay)
        runtime.args = runtime.args.copy(parentMetaId = "refined-parent")
        runtime.reconcileAudioRoutePauseOwner()
        assertTrue(runtime.audioRoutePaused)
        assertTrue(runtime.shouldPlay)

        controller.remote = false
        assertFalse(runtime.shouldPlay)
        runtime.shouldPlay = true
        assertFalse(runtime.shouldPlay)
    }

    @Test
    fun deliberateSamePlaybackNewLaunchRetiresTerminalPauseAndRestoresInitialIntent() {
        val runtime = runtime()
        runtime.onCurrentAudioRoutePlaybackIntentChanged(false)
        val oldKey = runtime.activePlaybackKey
        runtime.args = runtime.args.copy(launchId = 2L)
        runtime.reconcileAudioRoutePauseOwner()
        assertEquals(oldKey, runtime.activePlaybackKey)
        assertFalse(runtime.audioRoutePaused)
        assertTrue(runtime.shouldPlay)
    }

    private fun runtime() = PlayerScreenRuntime(
        PlayerScreenArgs(
            profileId = 1,
            title = "Title",
            sourceUrl = "https://example.com/video.mp4",
            sourceAudioUrl = null,
            sourceHeaders = emptyMap(),
            sourceResponseHeaders = emptyMap(),
            streamType = null,
            providerName = "Provider",
            streamTitle = "Source",
            streamSubtitle = null,
            initialBingeGroup = null,
            pauseDescription = null,
            onBack = {},
            onOpenInExternalPlayer = null,
            onOpenExternalUrl = null,
            modifier = Modifier,
            logo = null,
            poster = null,
            background = null,
            seasonNumber = null,
            episodeNumber = null,
            episodeTitle = null,
            episodeThumbnail = null,
            contentType = "movie",
            videoId = "tt1234567",
            parentMetaId = "tt1234567",
            parentMetaType = "movie",
            providerAddonId = null,
            torrentInfoHash = null,
            torrentFileIdx = null,
            torrentFilename = null,
            torrentTrackers = emptyList(),
            initialPositionMs = 0L,
            initialProgressFraction = null,
            launchId = 1L,
        ),
    ).apply {
        scope = this@PlayerAudioRouteRuntimeTest.scope
    }

    private class RecordingController : PlayerEngineController {
        var remote = false
        override val isRemotePlayback: Boolean get() = remote
        var localPlays = 0
        var remotePlays = 0
        override fun playFromUser() {
            if (remote) remotePlays++ else localPlays++
        }
        override fun getAudioTracks(): List<AudioTrack> = emptyList()
        override fun getSubtitleTracks(): List<SubtitleTrack> = emptyList()
        override fun applyAudioLanguagePreferences(languages: List<String>) = Unit
        override fun selectAudioTrack(index: Int) = Unit
        override fun selectSubtitleTrack(index: Int) = Unit
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun seekBy(offsetMs: Long) = Unit
        override fun retry() = Unit
        override fun setPlaybackSpeed(speed: Float) = Unit
        override fun setSubtitleUri(url: String) = Unit
        override fun clearExternalSubtitle() = Unit
        override fun clearExternalSubtitleAndSelect(trackIndex: Int) = Unit
    }
}
