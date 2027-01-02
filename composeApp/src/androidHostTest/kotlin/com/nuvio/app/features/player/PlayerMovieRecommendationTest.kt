package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.player.skip.SkipInterval
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.livetv.LiveTvUiState
import kotlinx.coroutines.flow.MutableStateFlow
import com.nuvio.app.features.watched.WatchedUiState
import com.nuvio.app.features.watched.watchedItemKey
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerMovieRecommendationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun liveTvSubscriptionFollowsTheContentAndResumesFresh() {
        val live = mutableStateOf(false)
        val guide = MutableStateFlow(LiveTvUiState())
        var loads = 0
        var current: LiveTvUiState? = null
        compose.setContent {
            val state = rememberPlayerLiveTvState(live.value) { loads++; guide }
            SideEffect { current = state }
        }
        compose.runOnIdle {
            assertEquals(0, loads)
            assertEquals(0, guide.subscriptionCount.value)
            live.value = true
        }
        compose.runOnIdle {
            assertEquals(1, guide.subscriptionCount.value)
            guide.value = LiveTvUiState(isLoaded = true)
        }
        compose.runOnIdle {
            assertEquals(guide.value, current)
            live.value = false
        }
        compose.runOnIdle {
            assertEquals(0, guide.subscriptionCount.value)
            assertEquals(null, current)
            guide.value = LiveTvUiState(isLoading = true)
            live.value = true
        }
        compose.runOnIdle {
            assertEquals(2, loads)
            assertEquals(guide.value, current)
            assertEquals(1, guide.subscriptionCount.value)
        }
    }

    @Test
    fun clockTicksReachOnlyConsumersThatNeedThem() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs())
        var commits = 0
        var skipAt: Long? = null
        var episodeAt: Long? = null
        var latest: PlayerPlaybackBindings? = null
        compose.setContent {
            val bindings = runtime.playbackBindings
            val skip = runtime.skipPositionMs
            val episode = runtime.nextEpisodeSnapshot
            SideEffect {
                commits++
                latest = bindings
                skipAt = skip
                episodeAt = episode?.positionMs
            }
        }
        fun update(change: PlayerPlaybackSnapshot.() -> PlayerPlaybackSnapshot) {
            compose.runOnIdle { runtime.playbackSnapshot = runtime.playbackSnapshot.change() }
            compose.waitForIdle()
        }

        repeat(40) { tick ->
            update { copy(positionMs = (tick + 1) * 250L, bufferedPositionMs = 50_000L + tick) }
        }
        assertEquals(1, commits)
        assertEquals(null, skipAt)
        assertEquals(null, episodeAt)
        update { copy(isLoading = false, isPlaying = true, durationMs = 300_000L) }
        update { copy(videoWidth = 1920, videoHeight = 1080) }
        update { copy(chapters = listOf(PlayerChapter(1_000, "Intro"))) }
        update { copy(discTitles = listOf(PlayerDiscTitle("Film", 300_000, 1, true)), activeDiscTitleIndex = 0) }
        update { copy(animeEnhancement = AnimeEnhancementStatus(true, false, 1920, 1080, 1920, 1080)) }
        assertEquals(6, commits)
        assertEquals(runtime.playbackBindings, latest)

        compose.runOnIdle { runtime.skipIntervals = listOf(SkipInterval(1.0, 20.0, "intro", "test")) }
        update { copy(positionMs = 10_251) }
        assertEquals(10_251L, skipAt)
        assertEquals(null, episodeAt)
        compose.runOnIdle {
            runtime.skipIntervals = emptyList()
            runtime.nextEpisodeInfo = NextEpisodeInfo("2", 1, 2, "Next", null, null, null, true, false, null)
        }
        update { copy(positionMs = 291_013) }
        assertEquals(null, skipAt)
        assertEquals(291_013L, episodeAt)
        compose.runOnIdle { runtime.nextEpisodeInfo = null }
        compose.waitForIdle()
        val before = commits
        update { copy(positionMs = 299_000) }
        assertEquals(before, commits)
        update { copy(isEnded = true) }
        assertEquals(before + 1, commits)
    }

    @Test
    fun playbackTicksReuseTheSameOrderedCandidatesUntilAnInputChanges() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs())
        val source = List(14) { MetaPreview(id = "tt$it", type = "movie", name = "Movie $it") }
        var reads = 0
        runtime.playerMoreLikeThis = object : AbstractList<MetaPreview>() {
            override val size get() = source.size
            override fun get(index: Int): MetaPreview {
                reads++
                return source[index]
            }
        }
        val expected = source.take(10)
        val first = runtime.movieRecommendationCandidates
        for (tick in 0..28_800) {
            runtime.playbackSnapshot = PlayerPlaybackSnapshot(
                positionMs = tick * 250L, durationMs = 7_200_000L, isEnded = tick == 28_800,
            )
            assertEquals(expected, runtime.movieRecommendationCandidates)
        }
        assertEquals(10, reads)
        assertSame(first, runtime.movieRecommendationCandidates)
        runtime.watchedUiState = WatchedUiState(watchedKeys = setOf(watchedItemKey("film", "tt0")))
        assertEquals(source.drop(1).take(10), runtime.movieRecommendationCandidates)
        runtime.args = runtime.args.copy(parentMetaId = "tt1")
        assertEquals(source.drop(2).take(10), runtime.movieRecommendationCandidates)
        runtime.playerMoreLikeThis = source.take(2)
        assertEquals(emptyList(), runtime.movieRecommendationCandidates)
        runtime.watchedUiState = WatchedUiState()
        assertEquals(source.take(1), runtime.movieRecommendationCandidates)
        runtime.playerMoreLikeThis = null
        assertEquals(emptyList(), runtime.movieRecommendationCandidates)
    }

    private fun testPlayerScreenArgs() = PlayerScreenArgs(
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
    )
}
