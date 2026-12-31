package com.nuvio.app.features.player

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.nuvio.app.features.streams.StreamSubtitle
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerSubtitleTransportIsolationTest {
    @Test
    fun actualFlavorFactoryDirectSubtitleRequestDoesNotInheritMediaCredentials() {
        MockWebServer().use { subtitle ->
            val url = subtitle.url("/captions.srt").toString()
            val authority = SubtitleRouteAuthority()
            val factory = factory(authority) {
                listOf(StreamSubtitle(url, "en", headers = mapOf("X-Subtitle" to "fixture-subtitle-only")))
            }
            subtitle.enqueue(MockResponse().setBody("subtitle"))
            request(factory, DataSpec.Builder().setUri(assertNotNull(authority.mark(url))).build())
            val recorded = subtitle.take()
            assertNull(recorded.getHeader("Authorization"), "media credential must never reach subtitle source")
            assertNull(recorded.getHeader("Cookie"))
            assertNull(recorded.getHeader("X-Media"))
            assertEquals("fixture-subtitle-only", recorded.getHeader("X-Subtitle"))
            assertEquals("/captions.srt", recorded.path)
        }
    }

    @Test
    fun actualFlavorFactoryPreservesMediaHeadersButUsesOnlyCurrentSubtitleHeadersAndExactUrl() {
        MockWebServer().use { media ->
            MockWebServer().use { subtitle ->
                val mediaUrl = media.url("/video.bin?nuvio_type=subtitle").toString()
                val original = subtitle.url("/captions.srt?signature=a%2Bb%3D&nuvio_type=subtitle&repeat=x&repeat=y")
                val url = original.toString()
                var subtitles = listOf(StreamSubtitle(url, "en", headers = mapOf("X-Subtitle" to "fixture-old")))
                val authority = SubtitleRouteAuthority()
                val factory = factory(authority) { subtitles }
                media.enqueue(MockResponse().setBody("media").addHeader("X-Fixture-Response", "wire"))
                val mediaResponse = request(factory, DataSpec.Builder().setUri(mediaUrl).build())
                assertEquals(listOf("media-override"), mediaResponse.header("X-Fixture-Response"))
                val mediaRequest = media.take()
                assertEquals("/video.bin?nuvio_type=subtitle", mediaRequest.path)
                assertEquals("fixture-media-only", mediaRequest.getHeader("Authorization"))
                assertEquals("fixture-media", mediaRequest.getHeader("X-Media"))

                subtitles = listOf(StreamSubtitle(url, "en", headers = mapOf(
                    "Authorization" to "fixture-subtitle-only", "X-Subtitle" to "fixture-current",
                    "Range" to "bytes=999-",
                )))
                val marked = assertNotNull(authority.mark(url))
                assertEquals(url, authority.resolve(marked)?.toString())
                assertFalse(marked.toString().contains("signature"))
                subtitle.enqueue(MockResponse().setBody("subtitle").addHeader("X-Fixture-Response", "wire"))
                val subtitleResponse = request(factory, DataSpec.Builder().setUri(marked)
                    .setHttpRequestHeaders(mapOf("Authorization" to "fixture-inherited", "X-Inherited" to "fixture-inherited"))
                    .build())
                assertEquals(listOf("wire"), subtitleResponse.header("X-Fixture-Response"))
                val subtitleRequest = subtitle.take()
                assertEquals(original.encodedPath + "?" + original.encodedQuery, subtitleRequest.path)
                assertEquals("fixture-subtitle-only", subtitleRequest.getHeader("Authorization"))
                assertEquals("fixture-current", subtitleRequest.getHeader("X-Subtitle"))
                assertNull(subtitleRequest.getHeader("X-Media"))
                assertNull(subtitleRequest.getHeader("Cookie"))
                assertNull(subtitleRequest.getHeader("X-Inherited"))
                assertNull(subtitleRequest.getHeader("Range"))
            }
        }
    }

    @Test
    fun subtitleSpecificHeadersStayOnSameOriginButNeverCrossOrReappearAfterReturning() {
        MockWebServer().use { original ->
            MockWebServer().use { other ->
                val url = original.url("/entry.srt").toString()
                val authority = SubtitleRouteAuthority()
                val factory = factory(authority) {
                    listOf(StreamSubtitle(url, "en", headers = mapOf(
                        "Authorization" to "fixture-subtitle-only",
                        "Cookie" to "fixture-cookie=1",
                        "X-Api-Key" to "fixture-key",
                        "Referer" to "https://fixture.invalid/",
                        "User-Agent" to "fixture-subtitle-ua",
                    )))
                }
                original.enqueue(MockResponse().setResponseCode(302).addHeader("Location", original.url("/same.srt")))
                original.enqueue(MockResponse().setResponseCode(302).addHeader("Location", other.url("/other.srt")))
                other.enqueue(MockResponse().setResponseCode(302).addHeader("Location", original.url("/returned.srt")))
                original.enqueue(MockResponse().setBody("subtitle"))
                request(factory, DataSpec.Builder().setUri(assertNotNull(authority.mark(url))).build())
                val first = original.take()
                val same = original.take()
                val foreign = other.take()
                val returned = original.take()
                assertEquals("/entry.srt", first.path)
                assertEquals("/same.srt", same.path)
                assertEquals("/other.srt", foreign.path)
                assertEquals("/returned.srt", returned.path)
                for (request in listOf(first, same)) {
                    assertEquals("fixture-subtitle-only", request.getHeader("Authorization"))
                    assertEquals("fixture-cookie=1", request.getHeader("Cookie"))
                    assertEquals("fixture-key", request.getHeader("X-Api-Key"))
                    assertEquals("https://fixture.invalid/", request.getHeader("Referer"))
                    assertEquals("fixture-subtitle-ua", request.getHeader("User-Agent"))
                }
                for (request in listOf(foreign, returned)) {
                    assertNotEquals("fixture-subtitle-ua", request.getHeader("User-Agent"))
                    for (header in listOf("Authorization", "Cookie", "X-Api-Key", "Referer", "X-Media")) {
                        assertNull(request.getHeader(header), "subtitle explicit header must not cross origin")
                    }
                }
            }
        }
    }

    @Test
    fun routingRestoresExactUrlAndTransportRangeWithoutInheritedCredentials() {
        val media = RecordingFactory()
        val subtitle = RecordingFactory(mapOf("ETag" to listOf("\"fixture-strong\"")))
        val authority = SubtitleRouteAuthority()
        val factory = SubtitleRoutingDataSourceFactory(media, subtitle, authority)
        val original = "https://fixture.invalid/sub.srt?sig=a%2Bb%3D&nuvio_type=subtitle#local"
        val marked = assertNotNull(authority.mark(original))
        assertEquals(original, authority.resolve(marked)?.toString())
        assertFalse(marked.toString().contains("fixture.invalid"))
        val source = factory.createDataSource()
        // Establish exact successful same-origin response provenance first.
        source.open(DataSpec.Builder().setUri(marked).build())
        source.close()
        source.open(DataSpec.Builder().setUri(marked).setPosition(5).setLength(8)
            .setHttpRequestHeaders(mapOf(
                "Authorization" to "fixture-inherited",
                "Cookie" to "fixture-inherited",
                "If-Range" to "\"fixture-strong\"",
                "Icy-MetaData" to "1",
            )).build())
        assertEquals(marked, source.uri)
        source.close()
        val opened = subtitle.opened.last()
        assertEquals(original, opened.uri.toString())
        assertEquals(5L, opened.position)
        assertEquals(8L, opened.length)
        assertEquals(mapOf("If-Range" to "\"fixture-strong\"", "Icy-MetaData" to "1"), opened.httpRequestHeaders)
        assertTrue(media.opened.isEmpty())
    }

    @Test
    fun malformedOrAlteredInternalMarkerDoesNotReachEitherDelegateAndLocalUriStaysLocal() {
        val media = RecordingFactory()
        val subtitle = RecordingFactory()
        val authority = SubtitleRouteAuthority()
        val factory = SubtitleRoutingDataSourceFactory(media, subtitle, authority)
        val marked = assertNotNull(authority.mark("https://fixture.invalid/sub.srt"))
        val token = assertNotNull(marked.getQueryParameter("token"))
        val tampered = (if (token.first() == 'A') "B" else "A") + token.drop(1)
        val invalid = listOf(
            Uri.parse("nuvio-subtitle://external-v1"),
            marked.buildUpon().clearQuery().appendQueryParameter("token", tampered).build(),
            marked.buildUpon().appendQueryParameter("token", token).build(),
            marked.buildUpon().appendQueryParameter("other", "x").build(),
            marked.buildUpon().appendPath("unexpected").build(),
            marked.buildUpon().fragment("unexpected").build(),
        )
        for (uri in invalid) {
            val source = factory.createDataSource()
            try {
                assertFailsWith<IOException> { source.open(DataSpec.Builder().setUri(uri).build()) }
            } finally { source.close() }
        }
        assertTrue(media.opened.isEmpty())
        assertTrue(subtitle.opened.isEmpty())

        val local = "content://fixture.provider/subtitle"
        assertEquals(local, startupSubtitleConfigurations(listOf(StreamSubtitle(local, "en"))).single().uri.toString())
        assertNull(authority.mark(local))
        val real = Uri.parse("https://fixture.invalid/video?nuvio_type=subtitle")
        val source = factory.createDataSource()
        source.open(DataSpec.Builder().setUri(real).build())
        source.close()
        assertEquals(real, media.opened.single().uri)
        assertTrue(subtitle.opened.isEmpty())
    }

    @Test
    fun anotherSourceOrRetiredSelectionCannotReplayValidMarkerEvenAtSameUrl() {
        val media = RecordingFactory()
        val subtitle = RecordingFactory()
        val first = SubtitleRouteAuthority()
        val replacement = SubtitleRouteAuthority()
        val url = "https://fixture.invalid/sub.srt"
        val firstMarker = assertNotNull(first.mark(url))
        val replacementMarker = assertNotNull(replacement.mark(url))
        assertNotEquals(firstMarker, replacementMarker)
        val oldFactory = SubtitleRoutingDataSourceFactory(media, subtitle, first)
        val newFactory = SubtitleRoutingDataSourceFactory(media, subtitle, replacement)

        fun reject(factory: DataSource.Factory, uri: Uri) {
            val source = factory.createDataSource()
            try { assertFailsWith<IOException> { source.open(DataSpec.Builder().setUri(uri).build()) } }
            finally { source.close() }
        }
        reject(newFactory, firstMarker)
        reject(oldFactory, replacementMarker)
        first.retainOnly(emptyList())
        reject(oldFactory, firstMarker)
        val next = assertNotNull(first.mark(url))
        assertNotEquals(firstMarker, next)
        reject(oldFactory, firstMarker)
        first.retire()
        assertNull(first.mark(url))
        reject(oldFactory, next)
        assertTrue(media.opened.isEmpty())
        assertTrue(subtitle.opened.isEmpty())
    }

    @Test
    fun sameOriginConditionalRetryPreservesExactObservedValidatorAndRange() {
        MockWebServer().use { original ->
            val authority = SubtitleRouteAuthority()
            val marker = assertNotNull(authority.mark(original.url("/resume.srt").toString()))
            val factory = factory(authority) { emptyList() }
            val spec = DataSpec.Builder().setUri(marker).setPosition(1).setLength(2)
                .setHttpRequestHeaders(mapOf("If-Range" to "\"fixture-strong\"")).build()
            assertFailsWith<IOException> { request(factory, spec) }
            assertEquals(0, original.requestCount, "unknown validator provenance must not reach network")
            original.enqueue(MockResponse().setBody("abc").addHeader("ETag", "\"fixture-strong\""))
            request(factory, DataSpec.Builder().setUri(marker).build())
            original.take()
            original.enqueue(MockResponse().setResponseCode(206)
                .addHeader("Content-Range", "bytes 1-2/3").addHeader("ETag", "\"fixture-strong\"").setBody("xx"))
            request(factory, spec)
            val actual = original.take()
            assertEquals("bytes=1-2", actual.getHeader("Range"))
            assertEquals("\"fixture-strong\"", actual.getHeader("If-Range"))
        }
    }

    @Test
    fun conditionalRetryMustNotForwardValidatorToDifferentSameOriginResource() {
        for (destination in listOf("/other.srt?proof=one", "/resume.srt?proof=two")) {
            MockWebServer().use { original ->
                val authority = SubtitleRouteAuthority()
                val marker = assertNotNull(authority.mark(original.url("/resume.srt?proof=one").toString()))
                val factory = factory(authority) { emptyList() }
                original.enqueue(MockResponse().setBody("abc").addHeader("ETag", "\"fixture-strong\""))
                request(factory, DataSpec.Builder().setUri(marker).build())
                original.take()

                original.enqueue(MockResponse().setResponseCode(302).addHeader("Location", original.url(destination)))
                // If the wrong-resource request is ever sent, finish promptly
                // so the test observes the violation rather than a socket timeout.
                original.enqueue(MockResponse().setResponseCode(206)
                    .addHeader("Content-Range", "bytes 1-2/3").addHeader("ETag", "\"fixture-strong\"").setBody("xx"))
                val retry = DataSpec.Builder().setUri(marker).setPosition(1).setLength(2)
                    .setHttpRequestHeaders(mapOf("If-Range" to "\"fixture-strong\"")).build()
                assertFailsWith<IOException> { request(factory, retry) }
                val allowed = original.take()
                assertEquals("/resume.srt?proof=one", allowed.path)
                assertEquals("\"fixture-strong\"", allowed.getHeader("If-Range"))
                assertEquals(2, original.requestCount, "validator must not reach a different same-origin resource")
            }
        }
    }

    @Test
    fun redirectedCdnConditionalRetryUsesExactPriorTargetAndNeverLeaksValidatorOrCredentials() {
        MockWebServer().use { original ->
            MockWebServer().use { cdn ->
                MockWebServer().use { foreign ->
                    val authority = SubtitleRouteAuthority()
                    val url = original.url("/entry.srt").toString()
                    val final = cdn.url("/signed.srt?proof=fixture%2Btoken")
                    val marker = assertNotNull(authority.mark(url))
                    val factory = factory(authority) {
                        listOf(StreamSubtitle(url, "en", headers = mapOf("Authorization" to "fixture-subtitle-only", "X-Api-Key" to "fixture-key")))
                    }
                    original.enqueue(MockResponse().setResponseCode(302).addHeader("Location", final))
                    cdn.enqueue(MockResponse().setBody("abc").addHeader("ETag", "\"fixture-cdn\""))
                    request(factory, DataSpec.Builder().setUri(marker).build())
                    assertEquals("fixture-subtitle-only", original.take().getHeader("Authorization"))
                    assertNull(cdn.take().getHeader("Authorization"))
                    val retry = DataSpec.Builder().setUri(marker).setPosition(1).setLength(2)
                        .setHttpRequestHeaders(mapOf("If-Range" to "\"fixture-cdn\"")).build()
                    cdn.enqueue(MockResponse().setResponseCode(206).addHeader("Content-Range", "bytes 1-2/3")
                        .addHeader("ETag", "\"fixture-cdn\"").setBody("xx"))
                    request(factory, retry)
                    val resumed = cdn.take()
                    assertEquals(1, original.requestCount, "CDN validator must not be sent to original origin")
                    assertEquals(final.encodedPath + "?" + final.encodedQuery, resumed.path)
                    assertEquals("bytes=1-2", resumed.getHeader("Range"))
                    assertEquals("\"fixture-cdn\"", resumed.getHeader("If-Range"))
                    assertNull(resumed.getHeader("Authorization"))
                    assertNull(resumed.getHeader("X-Api-Key"))
                    cdn.enqueue(MockResponse().setResponseCode(302).addHeader("Location", foreign.url("/foreign.srt")))
                    assertFailsWith<IOException> { request(factory, retry) }
                    assertEquals("\"fixture-cdn\"", cdn.take().getHeader("If-Range"))
                    assertEquals(0, foreign.requestCount)
                    assertEquals(1, original.requestCount)
                }
            }
        }
    }

    @Test
    fun rangeOnlyCdnRedirectStillResumesAndStripsExplicitHeaders() {
        MockWebServer().use { original ->
            MockWebServer().use { cdn ->
                val authority = SubtitleRouteAuthority()
                val url = original.url("/entry.srt").toString()
                val marker = assertNotNull(authority.mark(url))
                val factory = factory(authority) {
                    listOf(StreamSubtitle(url, "en", headers = mapOf("Authorization" to "fixture-subtitle-only")))
                }
                original.enqueue(MockResponse().setResponseCode(302).addHeader("Location", cdn.url("/range.srt")))
                cdn.enqueue(MockResponse().setResponseCode(206).addHeader("Content-Range", "bytes 1-2/3").setBody("xx"))
                request(factory, DataSpec.Builder().setUri(marker).setPosition(1).setLength(2).build())
                assertEquals("bytes=1-2", original.take().getHeader("Range"))
                val resumed = cdn.take()
                assertEquals("bytes=1-2", resumed.getHeader("Range"))
                assertNull(resumed.getHeader("Authorization"))
                assertNull(resumed.getHeader("If-Range"))
            }
        }
    }

    @Test
    fun recurringValidatorAcrossDifferentResponseTargetsCannotAuthorizeConditionalRetry() {
        MockWebServer().use { original ->
            MockWebServer().use { firstCdn ->
                MockWebServer().use { secondCdn ->
                    val authority = SubtitleRouteAuthority()
                    val marker = assertNotNull(authority.mark(original.url("/entry.srt").toString()))
                    val factory = factory(authority) { emptyList() }
                    val full = DataSpec.Builder().setUri(marker).build()
                    original.enqueue(MockResponse().setBody("abc").addHeader("ETag", "\"fixture-reused\""))
                    request(factory, full)
                    original.take()
                    original.enqueue(MockResponse().setResponseCode(302).addHeader("Location", firstCdn.url("/one.srt")))
                    firstCdn.enqueue(MockResponse().setBody("def").addHeader("ETag", "\"fixture-other\""))
                    request(factory, full)
                    original.take()
                    firstCdn.take()
                    original.enqueue(MockResponse().setResponseCode(302).addHeader("Location", secondCdn.url("/two.srt")))
                    secondCdn.enqueue(MockResponse().setBody("ghi").addHeader("ETag", "\"fixture-reused\""))
                    request(factory, full)
                    original.take()
                    secondCdn.take()

                    // The first origin's validator now recurs at a different target.
                    // Queue a valid response so an incorrect network request fails
                    // the assertion promptly rather than waiting on a fixture timeout.
                    secondCdn.enqueue(MockResponse().setResponseCode(206)
                        .addHeader("Content-Range", "bytes 1-2/3").addHeader("ETag", "\"fixture-reused\"").setBody("hi"))
                    val conditional = DataSpec.Builder().setUri(marker).setPosition(1).setLength(2)
                        .setHttpRequestHeaders(mapOf("If-Range" to "\"fixture-reused\"")).build()
                    assertFailsWith<IOException> { request(factory, conditional) }
                    assertEquals(3, original.requestCount)
                    assertEquals(1, firstCdn.requestCount)
                    assertEquals(1, secondCdn.requestCount)
                }
            }
        }
    }

    @Test
    fun retainingActualConfigurationsDoesNotAcquireOwnerFenceUntilAdmission() {
        var ownerChecks = 0
        val authority = SubtitleRouteAuthority { action -> ownerChecks++; action(); true }
        authority.retainOnly(emptyList())
        assertEquals(0, ownerChecks)
        val marker = assertNotNull(authority.mark("https://fixture.invalid/sub.srt"))
        assertEquals(1, ownerChecks)
        authority.retainOnly(listOf(marker))
        assertEquals(1, ownerChecks)
        assertNotNull(authority.resolve(marker))
        authority.retainOnly(emptyList())
        assertEquals(2, ownerChecks)
        assertNull(authority.resolve(marker))
    }

    @Test
    fun revokedOwnerCannotRegainAuthorityEvenIfSameOwnerSignalReturns() {
        var currentOwner = true
        val authority = SubtitleRouteAuthority { action -> if (currentOwner) { action(); true } else false }
        val url = "https://fixture.invalid/sub.srt"
        val marker = assertNotNull(authority.mark(url))
        currentOwner = false
        assertNull(authority.resolve(marker))
        currentOwner = true
        assertNull(authority.resolve(marker))
        assertNull(authority.mark(url))
    }

    private fun factory(authority: SubtitleRouteAuthority, subtitles: () -> List<StreamSubtitle>): DataSource.Factory =
        PlatformPlaybackDataSourceFactory.create(
            context = RuntimeEnvironment.getApplication(),
            defaultRequestHeaders = mapOf(
                "Authorization" to "fixture-media-only",
                "Cookie" to "fixture-media-cookie=1",
                "X-Media" to "fixture-media",
            ),
            defaultResponseHeaders = mapOf("X-Fixture-Response" to "media-override"),
            useYoutubeChunkedPlayback = false,
            externalSubtitlesProvider = subtitles,
            subtitleRouteAuthority = authority,
        )

    private fun request(factory: DataSource.Factory, spec: DataSpec): Map<String, List<String>> {
        val source = factory.createDataSource()
        try {
            source.open(spec)
            val buffer = ByteArray(32)
            while (source.read(buffer, 0, buffer.size) > 0) Unit
            return source.responseHeaders
        } finally { source.close() }
    }

    private fun Map<String, List<String>>.header(name: String): List<String>? =
        entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    private fun MockWebServer.take(): RecordedRequest =
        assertNotNull(takeRequest(5, TimeUnit.SECONDS))

    private class RecordingFactory(private val headers: Map<String, List<String>> = emptyMap()) : DataSource.Factory {
        val opened = mutableListOf<DataSpec>()
        override fun createDataSource(): DataSource = object : DataSource {
            private var uri: Uri? = null
            override fun addTransferListener(transferListener: TransferListener) = Unit
            override fun open(dataSpec: DataSpec): Long {
                opened += dataSpec
                uri = dataSpec.uri
                return 0L
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = -1
            override fun getUri(): Uri? = uri
            override fun getResponseHeaders(): Map<String, List<String>> = headers
            override fun close() { uri = null }
        }
    }
}
