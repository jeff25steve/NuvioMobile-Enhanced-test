package com.nuvio.app.features.player

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpenSubtitlesHasherTest {
    @Test fun rejectsRepeatedHeadInsteadOfTail() {
        assertNull(hash("bytes 0-65535/131072"))
    }

    @Test fun rejectsChangedFileSize() {
        assertNull(hash("bytes 65536-131071/200000"))
    }

    @Test fun rejectsMissingRange() {
        assertNull(hash(null))
    }

    @Test fun rejectsShortBody() {
        assertNull(hash("bytes 65536-131071/131072", 65535))
    }

    @Test fun sumsLittleEndianWordsFromBothChunks() {
        assertEquals("0000000000020201", hash("Bytes 65536-131071/*"))
    }

    private fun hash(tailRange: String?, tailSize: Int = 65536): String? {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.use {
                if (it.requestMethod == "HEAD") {
                    it.responseHeaders.set("Content-Length", "131072")
                    it.sendResponseHeaders(200, -1)
                } else {
                    val head = it.requestHeaders.getFirst("Range") == "bytes=0-65535"
                    val range = if (head) "bytes 0-65535/131072" else tailRange
                    if (range != null) it.responseHeaders.set("Content-Range", range)
                    val body = ByteArray(if (head) 65536 else tailSize)
                    if (head) body[0] = 1 else body[body.size - 7] = 2
                    it.sendResponseHeaders(206, body.size.toLong())
                    it.responseBody.write(body)
                }
            }
        }
        server.start()
        return try {
            runBlocking {
                OpenSubtitlesHasher.compute("http://127.0.0.1:${server.address.port}/", emptyMap())?.hash
            }
        } finally {
            server.stop(0)
        }
    }
}
