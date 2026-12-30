package com.nuvio.app.features.player

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.MockWebServer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class RemoteSubtitleSharedTransportTest {
    @Test
    fun actualSharedSubtitleTransportKeepsOriginalHeadersButStripsEveryCredentialOnRedirect() = runBlocking {
        MockWebServer().use { original ->
            MockWebServer().use { foreign ->
                original.enqueue(MockResponse().setResponseCode(302).setHeader("Location", original.url("/same.srt")))
                original.enqueue(MockResponse().setResponseCode(302).setHeader("Location", foreign.url("/foreign.srt")))
                foreign.enqueue(MockResponse().setResponseCode(302).setHeader("Location", original.url("/returned.srt")))
                original.enqueue(MockResponse().setBody("fixture subtitle text"))
                val reader = RemoteSubtitleReader(newCall = PlayerPlaybackNetworking::createSubtitleHttpCall)
                val credentials = mapOf(
                    "Authorization" to "fixture-token",
                    "Cookie" to "fixture-cookie=1",
                    "X-Api-Key" to "fixture-key",
                    "Referer" to "https://private.example/",
                    "User-Agent" to "fixture-custom-ua",
                )
                assertEquals("fixture subtitle text", reader.readText(original.url("/entry.srt").toString(), credentials))
                val entry = assertNotNull(original.takeRequest(5, TimeUnit.SECONDS))
                val same = assertNotNull(original.takeRequest(5, TimeUnit.SECONDS))
                val other = assertNotNull(foreign.takeRequest(5, TimeUnit.SECONDS))
                val returned = assertNotNull(original.takeRequest(5, TimeUnit.SECONDS))
                for (request in listOf(entry, same)) {
                    credentials.forEach { (name, value) -> assertEquals(value, request.getHeader(name)) }
                    assertEquals(listOf("fixture-custom-ua"), request.headers.values("User-Agent"))
                }
                for (request in listOf(other, returned)) {
                    for (name in credentials.keys - "User-Agent") assertNull(request.getHeader(name))
                    assertFalse(request.getHeader("User-Agent") == "fixture-custom-ua")
                }
            }
        }
    }

    @Test
    fun revokedOwnerNeverSendsHeadersOnEvenASameOriginFollowupExchange() = runBlocking {
        MockWebServer().use { server ->
            val ownerCurrent = AtomicBoolean(true)
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.path == "/entry.srt") {
                        ownerCurrent.set(false)
                        MockResponse().setResponseCode(302).setHeader("Location", server.url("/follow.srt"))
                    } else {
                        MockResponse().setBody("must not reach revoked source")
                    }
            }
            val reader = RemoteSubtitleReader(newCall = PlayerPlaybackNetworking::createSubtitleHttpCall)
            val failure = assertFailsWith<RemoteSubtitleReadException> {
                reader.readText(
                    server.url("/entry.srt").toString(),
                    mapOf("Authorization" to "fixture-token", "Cookie" to "fixture-cookie=1"),
                    admit = ownerCurrent::get,
                )
            }
            assertEquals(RemoteSubtitleFailure.OWNER_CHANGED, failure.reason)
            val entry = assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            assertEquals("fixture-token", entry.getHeader("Authorization"))
            // Existing origin isolation alone is insufficient here: the follow-up
            // has the same origin. Revoking the owner must stop it before the wire.
            assertNull(server.takeRequest(500, TimeUnit.MILLISECONDS))
        }
    }
}
