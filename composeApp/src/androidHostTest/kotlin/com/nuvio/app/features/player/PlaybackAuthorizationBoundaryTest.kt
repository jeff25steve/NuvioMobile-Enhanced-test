@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackAuthorizationBoundaryTest {
    private val fakeAuthorization = "Bearer synthetic-test-only"
    private val requestAuthorization = "Bearer synthetic-request-only"

    private fun factory() = PlayerPlaybackNetworking.createHttpDataSourceFactory(
        defaultHeaders = mapOf("Authorization" to fakeAuthorization),
        callTimeoutMs = 5_000,
    )

    @Test
    fun explicitRequestAndSameOriginFollowupKeepAuthorization() {
        withLoopbackServer { server ->
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/media"))
            server.enqueue(MockResponse().setBody("ok"))
            server.enqueue(MockResponse().setBody("ok"))
            val factory = factory()
            read(factory, server.url("/manifest").toString())
            assertEquals(fakeAuthorization, authorization(server))
            assertEquals(fakeAuthorization, authorization(server))

            read(factory, server.url("/next").toString(), mapOf("Authorization" to requestAuthorization))
            assertEquals(requestAuthorization, authorization(server))
        }
    }

    @Test
    fun originChangedFollowupDoesNotReceiveOriginalAuthorization() {
        withLoopbackServer { original ->
            withLoopbackServer { alternate ->
                original.enqueue(MockResponse().setResponseCode(302).addHeader("Location", alternate.url("/media")))
                alternate.enqueue(MockResponse().setBody("ok"))
                read(factory(), original.url("/manifest").toString())
                assertEquals(fakeAuthorization, authorization(original))
                assertNull(authorization(alternate))
            }
        }
    }

    private fun read(
        factory: DataSource.Factory,
        url: String,
        requestHeaders: Map<String, String> = emptyMap(),
    ) {
        val source = factory.createDataSource()
        try {
            val spec = DataSpec.Builder().setUri(url).setHttpRequestHeaders(requestHeaders).build()
            assertEquals(2L, source.open(spec))
            val bytes = ByteArray(2)
            var offset = 0
            while (offset < bytes.size) {
                val count = source.read(bytes, offset, bytes.size - offset)
                assertTrue(count > 0, "body ended before expected bytes")
                offset += count
            }
            assertEquals("ok", bytes.decodeToString())
        } finally {
            source.close()
        }
    }

    private fun authorization(server: MockWebServer): String? =
        assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)).getHeader("Authorization")

    private fun withLoopbackServer(block: (MockWebServer) -> Unit) {
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            block(server)
        }
    }
}
