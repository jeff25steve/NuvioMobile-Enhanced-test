package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.JsonObject
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.request
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class KtorBodylessResponseHostTest {
    @Test fun conditionalNotModifiedWithRepresentationLengthHasNoBody() = verify(
        HttpMethod.Get, "304 Not Modified", "Content-Length: 42\r\nETag: \"fixture\"", "", HttpStatusCode.NotModified, ""
    )

    @Test fun ordinaryNotModifiedWithZeroLengthHasNoBody() = verify(
        HttpMethod.Get, "304 Not Modified", "Content-Length: 0", "", HttpStatusCode.NotModified, ""
    )

    @Test fun headWithRepresentationLengthHasNoBody() = verify(
        HttpMethod.Head, "200 OK", "Content-Length: 42", "", HttpStatusCode.OK, ""
    )

    @Test fun ordinaryGetStillReceivesCompleteBody() = verify(
        HttpMethod.Get, "200 OK", "Content-Length: 7", "example", HttpStatusCode.OK, "example"
    )

    @Test fun ordinaryJsonContentNegotiationStillDeserializes() = verify(
        HttpMethod.Get, "200 OK", "Content-Length: 17\r\nContent-Type: application/json", "{\"value\":\"ready\"}",
        HttpStatusCode.OK, "{\"value\":\"ready\"}", readJson = true
    )

    private fun verify(method: HttpMethod, status: String, headers: String, wireBody: String,
                       expectedStatus: HttpStatusCode, expectedBody: String, readJson: Boolean = false) = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            val release = CountDownLatch(1)
            val serverFailure = AtomicReference<Throwable?>()
            val worker = thread(name = "ktor-bodyless-loopback-fixture", isDaemon = true) {
                try {
                    server.accept().use { socket ->
                        socket.soTimeout = 5_000
                        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.US_ASCII))
                        check(reader.readLine() == "${method.value} /fixture HTTP/1.1")
                        var line: String? = reader.readLine()
                        var count = 0
                        while (line != null && line.isNotEmpty()) {
                            check(++count <= 100)
                            line = reader.readLine()
                        }
                        check(line != null)
                        socket.getOutputStream().apply {
                            write("HTTP/1.1 $status\r\n$headers\r\nConnection: keep-alive\r\n\r\n$wireBody".toByteArray(Charsets.US_ASCII))
                            flush()
                        }
                        check(release.await(5, TimeUnit.SECONDS))
                    }
                } catch (failure: Throwable) {
                    serverFailure.set(failure)
                }
            }
            val client = HttpClient(OkHttp) {
                expectSuccess = false
                install(ContentNegotiation) { json() }
                engine {
                    config {
                        readTimeout(1500, TimeUnit.MILLISECONDS)
                        callTimeout(3, TimeUnit.SECONDS)
                    }
                }
            }
            try {
                val result = client.request("http://127.0.0.1:${server.localPort}/fixture") {
                    this.method = method
                    if (expectedStatus == HttpStatusCode.NotModified) header("If-None-Match", "\"fixture\"")
                }
                assertEquals(expectedStatus, result.status)
                assertEquals(expectedBody, if (readJson) result.body<JsonObject>().toString() else result.bodyAsText())
            } finally {
                release.countDown()
                client.close()
                worker.join(6_000)
                check(!worker.isAlive)
            }
            assertNull(serverFailure.get())
        }
        Unit
    }
}
