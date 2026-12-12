package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import okhttp3.Request
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicReference

class PlaybackDrmLicenseNetworkPolicyTest {
    @Test
    fun sameOriginRequiresMatchingHttpSchemeHostAndEffectivePort() {
        assertTrue(hasSameHttpOrigin("https://media.example:443/index.mpd", "https://MEDIA.example/license"))
        assertTrue(hasSameHttpOrigin("http://media.example/index.mpd", "http://media.example:80/license"))
        assertFalse(hasSameHttpOrigin("https://media.example/index.mpd", "http://media.example/license"))
        assertFalse(hasSameHttpOrigin("https://media.example/index.mpd", "https://license.example/license"))
        assertFalse(hasSameHttpOrigin("https://media.example:8443/index.mpd", "https://media.example/license"))
        assertFalse(hasSameHttpOrigin("ftp://media.example/index.mpd", "ftp://media.example/license"))
    }

    @Test
    fun externalLicenseUrlMustUseTlsAndCannotContainUserInfoOrFragment() {
        assertTrue(isSafeDrmLicenseUrl("https://license.example.com/widevine"))
        assertTrue(isSafeDrmLicenseUrl("https://license.example.com:8443/widevine?token=short-lived"))
        assertFalse(isSafeDrmLicenseUrl("http://license.example.com/widevine"))
        assertFalse(isSafeDrmLicenseUrl("https://user:password@license.example.com/widevine"))
        assertFalse(isSafeDrmLicenseUrl("https://license.example.com/widevine#fragment"))
        assertFalse(isSafeDrmLicenseUrl("file:///private/license"))
    }

    @Test
    fun licenseClientDoesNotFollowRedirectsOrForwardStreamCredentialsCrossOrigin() {
        val server = ServerSocket(0)
        val capturedRequest = AtomicReference<String?>()
        val serverFailure = AtomicReference<Throwable?>()
        val serverThread = Thread {
            try {
                server.accept().use { socket ->
                    socket.soTimeout = 2_000
                    val requestLines = buildList {
                        val reader = socket.getInputStream().bufferedReader()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            add(line)
                        }
                    }
                    capturedRequest.set(requestLines.joinToString("\n"))
                    val response = buildString {
                        append("HTTP/1.1 302 Found\r\n")
                        append("Location: http://127.0.0.1:${server.localPort}/redirected\r\n")
                        append("Content-Length: 0\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    socket.getOutputStream().write(response.toByteArray(Charsets.ISO_8859_1))
                    socket.getOutputStream().flush()
                }
            } catch (error: Throwable) {
                serverFailure.set(error)
            } finally {
                runCatching { server.close() }
            }
        }
        serverThread.start()

        val client = createDrmLicenseHttpClient(
            sourceUrl = "https://stream.example.com/index.mpd",
            licenseUrl = "https://license.example.com/widevine",
            requestHeaders = mapOf("Authorization" to "Bearer stream-token"),
        )

        try {
            client.newCall(
                Request.Builder()
                    .url("http://127.0.0.1:${server.localPort}/license")
                    .build(),
            ).execute().use { response ->
                assertEquals(302, response.code)
            }
            serverThread.join(2_000)
            assertFalse(serverThread.isAlive, "License test server did not finish")
            assertEquals(null, serverFailure.get())
            val request = capturedRequest.get()
            assertNotNull(request)
            assertFalse(request.contains("Authorization:", ignoreCase = true))
        } finally {
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
            runCatching { server.close() }
        }
    }
}
