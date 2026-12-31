package com.nuvio.app.features.player

import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.Dispatchers
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.CountDownLatch
import java.util.zip.GZIPOutputStream
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RemoteSubtitleReaderTest {
    private val plainClient = OkHttpClient()

    @Test
    fun rejectsNonHttpAndControlUriBeforeCreatingAnyCall() = runBlocking {
        var calls = 0
        val reader = RemoteSubtitleReader(newCall = { calls++; plainClient.newCall(it) })
        listOf(
            "file:///private/secret.srt",
            "content://private/subtitle",
            "/private/absolute.srt",
            "data:text/plain,fake",
            "nuvio-subtitle://external-v1?token=fake",
            "https://",
            "https:subtitle.example/caption.srt",
            "https:/subtitle.example/caption.srt",
            "https://good.example\\@other.example/caption.srt",
            "https://provider:password@subtitle.example/caption.srt",
            "https://%73ubtitle.example/caption.srt",
            "https://subtitle.example/caption.srt?sig=%xx",
            "https://subtitle.example/raw space.srt",
            "https://subtitle.example/caption\n.srt",
        ).forEach { url ->
            val failure = assertFailsWith<RemoteSubtitleReadException> { reader.readText(url) }
            assertEquals(RemoteSubtitleFailure.INVALID_URI, failure.reason)
        }
        assertEquals(0, calls)
    }

    @Test
    fun textPreservesDeclaredCharsetSignedQueryAndOnlySafeExplicitHeaders() = runBlocking {
        MockWebServer().use { server ->
            val bytes = "café".toByteArray(Charsets.ISO_8859_1)
            server.enqueue(MockResponse().setHeader("Content-Type", "text/plain; charset=ISO-8859-1")
                .setBody(Buffer().write(bytes)))
            val url = server.url("/captions.srt?sig=a%2Bb&nuvio_type=subtitle&sig=c%2Fd%5Ce").toString()
            val reader = RemoteSubtitleReader(newCall = plainClient::newCall)
            assertEquals("café", reader.readText(url, mapOf(
                "Authorization" to "fixture-subtitle-only",
                "Cookie" to "fixture-cookie=value",
                "User-Agent" to "fixture-UA",
                "Accept" to "text/plain",
                "Range" to "bytes=999-",
                "If-Range" to "fixture-invalid",
                "Host" to "untrusted.example",
                "Accept-Encoding" to "identity",
                "X-Invalid" to "line\nbreak",
            )))
            val request = assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            assertEquals("/captions.srt?sig=a%2Bb&nuvio_type=subtitle&sig=c%2Fd%5Ce", request.path)
            assertEquals("fixture-subtitle-only", request.getHeader("Authorization"))
            assertEquals("fixture-cookie=value", request.getHeader("Cookie"))
            assertEquals("fixture-UA", request.getHeader("User-Agent"))
            assertEquals(listOf("fixture-UA"), request.headers.values("User-Agent"))
            assertEquals("text/plain", request.getHeader("Accept"))
            assertNull(request.getHeader("Range"))
            assertNull(request.getHeader("If-Range"))
            assertFalse(request.getHeader("Host") == "untrusted.example")
            assertEquals("gzip", request.getHeader("Accept-Encoding")) // transport negotiation, not metadata
            assertNull(request.getHeader("X-Invalid"))
        }
    }

    @Test
    fun rawFileCopyIsExactAndBothKnownAndChunkedOversizeFailClosed() = runBlocking {
        MockWebServer().use { server ->
            val reader = RemoteSubtitleReader(newCall = plainClient::newCall, maxTextBytes = 8, maxFileBytes = 8)
            val payload = byteArrayOf(0, 1, -1, 0x7f)
            server.enqueue(MockResponse().setBody(Buffer().write(payload)))
            val out = ByteArrayOutputStream()
            assertEquals(4L, reader.copyFile(server.url("/binary.sub").toString(), output = out, maxBytes = 8))
            assertContentEquals(payload, out.toByteArray())

            server.enqueue(MockResponse().setBody("123456789"))
            val known = assertFailsWith<RemoteSubtitleReadException> {
                reader.readText(server.url("/large.srt").toString())
            }
            assertEquals(RemoteSubtitleFailure.TOO_LARGE, known.reason)
            server.enqueue(MockResponse().setChunkedBody("123456789", 2))
            val chunked = assertFailsWith<RemoteSubtitleReadException> {
                reader.copyFile(server.url("/large.sub").toString(), output = ByteArrayOutputStream(), maxBytes = 8)
            }
            assertEquals(RemoteSubtitleFailure.TOO_LARGE, chunked.reason)

            val compressed = ByteArrayOutputStream().also { raw ->
                GZIPOutputStream(raw).use { it.write("a".repeat(256).toByteArray()) }
            }.toByteArray()
            server.enqueue(MockResponse().setHeader("Content-Encoding", "gzip").setBody(Buffer().write(compressed)))
            val decoded = assertFailsWith<RemoteSubtitleReadException> {
                reader.readText(server.url("/compressed.srt").toString())
            }
            assertEquals(RemoteSubtitleFailure.TOO_LARGE, decoded.reason)
        }
    }

    @Test
    fun failureDiagnosticsNeverIncludeSignedUriHeaderOrResponseBody() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(401).setBody("fixture-private-body"))
            val reader = RemoteSubtitleReader(newCall = plainClient::newCall)
            val url = server.url("/captions.srt?signature=fixture-private-url").toString()
            val failure = assertFailsWith<RemoteSubtitleReadException> {
                reader.readText(url, mapOf("Authorization" to "fixture-private-header"))
            }
            assertEquals(RemoteSubtitleFailure.HTTP_STATUS, failure.reason)
            assertEquals(401, failure.statusCode)
            assertNull(failure.cause)
            assertFalse(failure.toString().contains("fixture-private"))

            // Whole-body readers never request Range; an unsolicited partial response
            // must not be admitted as a complete subtitle file or text script.
            server.enqueue(MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-3/8").setBody("part"))
            val partial = assertFailsWith<RemoteSubtitleReadException> {
                reader.copyFile(url, output = ByteArrayOutputStream())
            }
            assertEquals(RemoteSubtitleFailure.HTTP_STATUS, partial.reason)
            assertEquals(206, partial.statusCode)
        }
    }

    @Test
    fun cancellingWaitForResponseCancelsUnderlyingCall() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val call = AtomicReference<Call>()
            val reader = RemoteSubtitleReader(newCall = { plainClient.newCall(it).also(call::set) })
            val job = async { reader.readText(server.url("/blocked.srt").toString()) }
            withContext(Dispatchers.IO) { assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)) }
            withTimeout(5_000) { job.cancelAndJoin() }
            assertTrue(job.isCancelled)
            assertTrue(assertNotNull(call.get()).isCanceled())
        }
    }

    @Test
    fun cancellingDuringBodyReadCancelsUnderlyingCallBeforeCopyCompletion() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("x".repeat(64)).throttleBody(1, 200, TimeUnit.MILLISECONDS))
            val bodyStarted = CountDownLatch(1)
            val client = plainClient.newBuilder().eventListener(object : EventListener() {
                override fun responseBodyStart(call: Call) {
                    bodyStarted.countDown()
                }
            }).build()
            val call = AtomicReference<Call>()
            val reader = RemoteSubtitleReader(newCall = { client.newCall(it).also(call::set) })
            val job = async { reader.copyFile(server.url("/slow.srt").toString(), output = ByteArrayOutputStream()) }
            withContext(Dispatchers.IO) { assertTrue(bodyStarted.await(5, TimeUnit.SECONDS)) }
            withTimeout(5_000) { job.cancelAndJoin() }
            assertTrue(job.isCancelled)
            assertTrue(assertNotNull(call.get()).isCanceled())
        }
    }


    @Test
    fun revokedOwnerNeverCreatesCallAndMidBodyRevocationAbortsWholeResult() = runBlocking {
        MockWebServer().use { server ->
            val admitted = AtomicBoolean(false)
            val calls = AtomicInteger()
            val bodyStarted = CountDownLatch(1)
            val client = plainClient.newBuilder().eventListener(object : EventListener() {
                override fun responseBodyStart(call: Call) {
                    bodyStarted.countDown()
                }
            }).build()
            val call = AtomicReference<Call>()
            val reader = RemoteSubtitleReader(newCall = {
                calls.incrementAndGet()
                client.newCall(it).also(call::set)
            })
            val url = server.url("/owned.srt").toString()
            val blocked = assertFailsWith<RemoteSubtitleReadException> {
                reader.readText(url, admit = admitted::get)
            }
            assertEquals(RemoteSubtitleFailure.OWNER_CHANGED, blocked.reason)
            assertEquals(0, calls.get())

            admitted.set(true)
            server.enqueue(MockResponse().setBody("x".repeat(64)).throttleBody(1, 200, TimeUnit.MILLISECONDS))
            val output = ByteArrayOutputStream()
            val result = async { runCatching {
                reader.copyFile(url, output = output, admit = admitted::get)
            } }
            withContext(Dispatchers.IO) { assertTrue(bodyStarted.await(5, TimeUnit.SECONDS)) }
            admitted.set(false)
            val failure = withTimeout(5_000) { result.await().exceptionOrNull() }
            val typed = assertIs<RemoteSubtitleReadException>(failure)
            assertEquals(RemoteSubtitleFailure.OWNER_CHANGED, typed.reason)
            assertTrue(assertNotNull(call.get()).isCanceled())
            assertTrue(output.size() < 64) // caller must delete any uncommitted temp prefix
        }
    }

}
