package com.nuvio.app.features.player

import androidx.media3.datasource.DataSpec
import com.nuvio.app.features.streams.StreamSubtitle
import java.util.concurrent.TimeUnit
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Isolated regression proof against the old exact production factory, never shipped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LegacySubtitleDirectRouteRegressionProbeTest {
    @Test
    fun actualFlavorFactoryDirectSubtitleRequestDoesNotInheritMediaCredentials() {
        MockWebServer().use { subtitle ->
            val url = subtitle.url("/captions.srt").toString()
            val factory = PlatformPlaybackDataSourceFactory.create(
                context = RuntimeEnvironment.getApplication(),
                defaultRequestHeaders = mapOf(
                    "Authorization" to "fixture-media-only",
                    "Cookie" to "fixture-media-cookie=1",
                    "X-Media" to "fixture-media",
                ),
                defaultResponseHeaders = emptyMap(),
                useYoutubeChunkedPlayback = false,
                externalSubtitles = listOf(StreamSubtitle(url, "en", headers = mapOf(
                    "X-Subtitle" to "fixture-subtitle-only",
                ))),
            )
            subtitle.enqueue(MockResponse().setBody("subtitle"))
            val source = factory.createDataSource()
            try {
                source.open(DataSpec.Builder().setUri(markedSubtitleUri(url)).build())
                val bytes = ByteArray(32)
                while (source.read(bytes, 0, bytes.size) > 0) Unit
            } finally { source.close() }
            val recorded = assertNotNull(subtitle.takeRequest(5, TimeUnit.SECONDS))
            // The request reached the local fake server. Assert only fixture values.
            assertNull(recorded.getHeader("Authorization"), "media credential must never reach subtitle source")
            assertNull(recorded.getHeader("Cookie"))
            assertNull(recorded.getHeader("X-Media"))
            assertEquals("fixture-subtitle-only", recorded.getHeader("X-Subtitle"))
            assertEquals("/captions.srt", recorded.path)
        }
    }
}
