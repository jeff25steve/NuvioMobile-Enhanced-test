package com.nuvio.app.features.downloads

import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.Request
import okhttp3.Response
import okhttp3.Protocol

class AndroidDownloadResponseAdmissionTest {
    private suspend fun <T> respond(path: String, mime: String, bytes: ByteArray, action: suspend (String) -> T): T = coroutineScope {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            val response = async(Dispatchers.IO) {
                server.accept().use { socket ->
                    socket.soTimeout=5_000
                    val input=socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                    assertTrue(assertNotNull(input.readLine()).startsWith("GET "))
                    while (assertNotNull(input.readLine()).isNotEmpty()) {}
                    val out=socket.getOutputStream()
                    out.write("HTTP/1.1 200 OK\r\nContent-Type: $mime\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    out.write(bytes)
                    out.flush()
                }
            }
            try { action("http://127.0.0.1:${server.localPort}$path") }
            finally { response.cancelAndJoin() }
        }
    }

    private suspend fun reject(path: String, mime: String, body: String) {
        val dir=Files.createTempDirectory("download-manifest-red").toFile()
        val partial=File(dir,"movie.part").apply { writeText("HELLO") }
        var headers=0
        try {
            respond(path,mime,body.toByteArray()) { url ->
                val error = assertFailsWith<UnsupportedDownloadResponseException> {
                    transferAndroidDownload(downloadItem(url),FileDownloadSink(partial),null,
                        resumeKey=DownloadResumeKey.generate(),onHeaders={_,_,_->headers++},onProgress={_,_->})
                }
                assertEquals(DownloadFailureKind.UnsupportedFormat.message, projectAndroidDownloadFailure(error))
                assertFalse(shouldRetryAndroidDownload(error,0))
            }
            assertEquals(0,headers)
            assertEquals("HELLO",partial.readText())
        } finally {dir.deleteRecursively()}
    }

    @Test fun extensionlessHlsCannotReplacePartial() = runBlocking {
        reject("/signed","application/vnd.apple.mpegurl","#EXTM3U\n#EXT-X-VERSION:3\nsegment.ts\n")
    }

    @Test fun dashCannotReplacePartial() = runBlocking {
        reject("/signed","application/dash+xml","<?xml version=\"1.0\"?><MPD></MPD>")
    }

    @Test fun htmlErrorPageCannotReplacePartial() = runBlocking {
        reject("/video","text/html; charset=utf-8","<!DOCTYPE html><html>login required</html>")
    }

    @Test fun finalManifestPathCanConfirmMislabeledPlaylist() = runBlocking {
        reject("/master.m3u8?token=fixture-only","application/octet-stream","#EXTM3U\n#EXT-X-VERSION:3\n")
    }

    @Test fun mislabeledBinaryAndQueryTextRemainAdmitted() = runBlocking {
        val dir=Files.createTempDirectory("download-media-control").toFile()
        try {
            val payload=byteArrayOf(0,0,0,24,102,116,121,112,105,115,111,109,0,0,0,1,1,2,3,4)
            for ((path,mime) in listOf(
                "/movie.m3u8" to "application/vnd.apple.mpegurl",
                "/media?name=next.m3u8?value" to "application/octet-stream",
                "/movie" to "text/html",
            )) {
                val partial=File(dir,"movie.part")
                respond(path,mime,payload) { url ->
                    transferAndroidDownload(downloadItem(url),FileDownloadSink(partial),null,
                        resumeKey=DownloadResumeKey.generate(),onHeaders={_,_,_->},onProgress={_,_->})
                }
                assertContentEquals(payload,partial.readBytes())
                partial.delete()
            }
        } finally {dir.deleteRecursively()}
    }


    @Test fun misleadingMimeDoesNotWaitForProbeLimitBeforeStoringOrdinaryFirstByte() = runBlocking {
        val dir=Files.createTempDirectory("download-prefix-control").toFile()
        val partial=File(dir,"movie.part")
        try {
            ServerSocket(0,1,InetAddress.getByName("127.0.0.1")).use { server ->
                server.soTimeout=5000
                val prefixSent=CompletableDeferred<Unit>()
                val releaseResponse=CompletableDeferred<Unit>()
                val serving=async(Dispatchers.IO) {
                    server.accept().use { socket ->
                        socket.soTimeout=5000
                        val input=socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                        assertTrue(assertNotNull(input.readLine()).startsWith("GET "))
                        while(assertNotNull(input.readLine()).isNotEmpty()) {}
                        val output=socket.getOutputStream()
                        output.write("HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\nContent-Length: 10\r\nConnection: keep-alive\r\n\r\na".toByteArray(Charsets.US_ASCII))
                        output.flush()
                        prefixSent.complete(Unit)
                        releaseResponse.await()
                    }
                }
                val worker=async(Dispatchers.Default) {
                    transferAndroidDownload(downloadItem("http://127.0.0.1:${server.localPort}/media"),
                        FileDownloadSink(partial),null,resumeKey=DownloadResumeKey.generate(),
                        onHeaders={_,_,_->},onProgress={_,_->})
                }
                try {
                    withTimeout(5000L){prefixSent.await()}
                    withTimeout(5000L){while(partial.length()==0L) delay(10L)}
                    assertEquals("a",partial.readText())
                    assertTrue(worker.isActive)
                    withTimeout(5000L){worker.cancelAndJoin()}
                    assertEquals("a",partial.readText())
                } finally {
                    releaseResponse.complete(Unit)
                    worker.cancelAndJoin()
                    serving.cancelAndJoin()
                }
            }
        } finally {dir.deleteRecursively()}
    }

    @Test fun resumedMidFileBytesAreNeverProbedAsAFormatStart() {
        val payload="#EXTM3U\nordinary resumed data"
        val response=Response.Builder()
            .request(Request.Builder().url("https://fixture.invalid/movie.m3u8").build())
            .protocol(Protocol.HTTP_1_1).code(206).message("Partial Content")
            .body(payload.toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
            .build()
        response.use {
            requireDirectDownloadResponse(it)
            assertEquals(payload,it.body.string())
        }
    }

    @Test fun redirectedManifestPathUsesFinalExchangeAndPreservesPreviousBytes() = runBlocking {
        val dir = Files.createTempDirectory("download-final-redirect").toFile()
        val partial = File(dir, "movie.part").apply { writeText("HELLO") }
        var headers = 0
        try {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setResponseCode(302)
                    .setHeader("Location", server.url("/master.m3u8?token=fixture-only")))
                server.enqueue(MockResponse().setHeader("Content-Type", "application/octet-stream")
                    .setBody("#EXTM3U\n#EXT-X-VERSION:3\n"))
                val error = assertFailsWith<UnsupportedDownloadResponseException> {
                    transferAndroidDownload(
                        downloadItem(server.url("/signed").toString()), FileDownloadSink(partial),
                        validator = null, resumeKey = DownloadResumeKey.generate(),
                        onHeaders = { _, _, _ -> headers++ }, onProgress = { _, _ -> },
                    )
                }
                assertEquals(2, server.requestCount)
                assertEquals(0, headers)
                assertEquals("HELLO", partial.readText())
                assertEquals(DownloadFailureKind.UnsupportedFormat.message, downloadFailureForCallback(error.message))
                assertFalse(error.message.orEmpty().contains("fixture-only"))
                assertFalse(shouldRetryAndroidDownload(error, 0))
            }
        } finally { dir.deleteRecursively() }
    }

}
