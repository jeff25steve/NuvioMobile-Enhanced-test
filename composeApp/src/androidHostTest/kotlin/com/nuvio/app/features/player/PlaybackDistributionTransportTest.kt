package com.nuvio.app.features.player

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.streams.StreamSubtitle
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackDistributionTransportTest {
    @Test
    fun requestedChunkingRetainsExactDistributionLoggingAndInspectionPolicy() {
        val full = AppFeaturePolicy.youTubeTrailerPlaybackEnabled
        for (requested in listOf(false, true)) {
            val factory = PlatformPlaybackDataSourceFactory.create(
                context = RuntimeEnvironment.getApplication(),
                defaultRequestHeaders = emptyMap(),
                defaultResponseHeaders = emptyMap(),
                useYoutubeChunkedPlayback = requested,
            )
            if (full) assertTrue(factory is PlaybackLoggingDataSourceFactory)
            else assertTrue(factory is SubtitleRoutingDataSourceFactory)
            val hls = PlatformPlaybackDataSourceFactory.createHlsSegmentInspectionDataSourceFactory(
                defaultRequestHeaders = emptyMap(),
                useLongReadTimeout = true,
                useYoutubeChunkedPlayback = requested,
            )
            if (full && requested) assertNull(hls) else assertNotNull(hls)
        }
    }

    @Test
    fun requestedChunkingCannotRouteMediaCredentialsOrResponseOverridesToSubtitle() {
        MockWebServer().use { media ->
            MockWebServer().use { subtitles ->
                val mediaUrl = media.url("/video.bin").toString()
                val subtitleUrl = subtitles.url("/captions.srt?signature=fixture").toString()
                val authority = SubtitleRouteAuthority()
                val factory = PlatformPlaybackDataSourceFactory.create(
                    context = RuntimeEnvironment.getApplication(),
                    defaultRequestHeaders = mapOf("Authorization" to "fixture-media", "Cookie" to "fixture=media"),
                    defaultResponseHeaders = mapOf("X-Fixture-Response" to "media-override"),
                    useYoutubeChunkedPlayback = true,
                    externalSubtitlesProvider = {
                        listOf(StreamSubtitle(subtitleUrl, "en", headers = mapOf("X-Subtitle" to "subtitle-only")))
                    },
                    subtitleRouteAuthority = authority,
                )
                media.enqueue(MockResponse().setBody("media"))
                val mediaHeaders = request(factory, Uri.parse(mediaUrl))
                val mediaRequest = assertNotNull(media.takeRequest(5, TimeUnit.SECONDS))
                assertEquals("fixture-media", mediaRequest.getHeader("Authorization"))
                assertEquals("fixture=media", mediaRequest.getHeader("Cookie"))
                assertEquals(listOf("media-override"), mediaHeaders.entries.firstOrNull {
                    it.key.equals("X-Fixture-Response", ignoreCase = true)
                }?.value)

                subtitles.enqueue(MockResponse().setBody("subtitle"))
                val subtitleHeaders = request(factory, assertNotNull(authority.mark(subtitleUrl)))
                val subtitleRequest = assertNotNull(subtitles.takeRequest(5, TimeUnit.SECONDS))
                assertNull(subtitleRequest.getHeader("Authorization"))
                assertNull(subtitleRequest.getHeader("Cookie"))
                assertEquals("subtitle-only", subtitleRequest.getHeader("X-Subtitle"))
                assertEquals("/captions.srt?signature=fixture", subtitleRequest.path)
                assertNull(subtitleHeaders.entries.firstOrNull {
                    it.key.equals("X-Fixture-Response", ignoreCase = true)
                })
            }
        }
    }

    private fun request(factory: DataSource.Factory, uri: Uri): Map<String, List<String>> {
        val source = factory.createDataSource()
        try {
            source.open(DataSpec.Builder().setUri(uri).build())
            val buffer = ByteArray(32)
            while (source.read(buffer, 0, buffer.size) > 0) Unit
            return source.responseHeaders
        } finally {
            source.close()
        }
    }
}
