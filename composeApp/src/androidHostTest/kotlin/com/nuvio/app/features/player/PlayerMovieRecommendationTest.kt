package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.ui.Modifier
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.watched.WatchedUiState
import com.nuvio.app.features.watched.watchedItemKey
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerMovieRecommendationTest {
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
