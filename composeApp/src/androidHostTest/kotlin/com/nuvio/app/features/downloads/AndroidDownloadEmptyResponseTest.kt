package com.nuvio.app.features.downloads

import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.Collections
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import okhttp3.OkHttp
import okhttp3.Request

class AndroidDownloadEmptyResponseTest {
    private data class Reply(val status: String, val headers: String, val body: String = "")

    private suspend fun <T> serve(replies: List<Reply>, block: suspend (String, List<List<String>>) -> T): T = coroutineScope {
        ServerSocket(0,1,InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout=5000
            val requests=Collections.synchronizedList(mutableListOf<List<String>>())
            val serving=async(Dispatchers.IO) {
                for (reply in replies) {
                    server.accept().use { socket ->
                        socket.soTimeout=5000
                        val input=socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                        assertTrue(assertNotNull(input.readLine()).startsWith("GET "))
                        val headers=mutableListOf<String>()
                        while(true) { val line=assertNotNull(input.readLine()); if(line.isEmpty()) break else headers+=line }
                        requests += headers
                        val output=socket.getOutputStream()
                        output.write(("HTTP/1.1 ${reply.status}\r\nConnection: close\r\n${reply.headers}\r\n\r\n"+reply.body).toByteArray(Charsets.US_ASCII))
                        output.flush()
                    }
                }
            }
            try { block("http://127.0.0.1:${server.localPort}/video",requests) }
            finally { serving.cancelAndJoin() }
        }
    }

    private suspend fun rejectEmpty(reply: Reply) {
        val dir=Files.createTempDirectory("download-empty-red").toFile()
        val partial=File(dir,"movie.part").apply { writeText("HELLO") }
        var admissions=0
        try {
            serve(listOf(reply)) { url,_ ->
                val error=assertFailsWith<EmptyDownloadResponseException> {
                    transferAndroidDownload(downloadItem(url),FileDownloadSink(partial),null,resumeKey=DownloadResumeKey.generate(),
                        onHeaders={_,_,_->admissions++},onProgress={_,_->})
                }
                assertEquals(DownloadFailureKind.EmptyResponse.message, projectAndroidDownloadFailure(error))
                assertFalse(shouldRetryAndroidDownload(error,0))
            }
            assertEquals("HELLO",partial.readText())
            assertEquals(0,admissions)
        } finally {dir.deleteRecursively()}
    }

    @Test fun noContent204CannotCompleteOrDisplacePartial() = runBlocking {
        rejectEmpty(Reply("204 No Content","Content-Length: 0"))
    }

    @Test fun declaredEmpty200CannotCompleteOrDisplacePartial() = runBlocking {
        rejectEmpty(Reply("200 OK","Content-Length: 0"))
    }

    @Test fun cleanUnknownLengthEofIsNotACompletedVideo() = runBlocking {
        rejectEmpty(Reply("200 OK","Transfer-Encoding: chunked","0\r\n\r\n"))
    }

    @Test fun nonemptyUnknownLengthStillCompletesNormally() = runBlocking {
        val dir=Files.createTempDirectory("download-unknown-good").toFile()
        val output=File(dir,"movie.part")
        try {
            serve(listOf(Reply("200 OK","Transfer-Encoding: chunked","5\r\nHELLO\r\n0\r\n\r\n"))) { url,_ ->
                var admitted=false
                transferAndroidDownload(downloadItem(url),FileDownloadSink(output),null,resumeKey=DownloadResumeKey.generate(),
                    onHeaders={total,_,_->assertNull(total); admitted=true},onProgress={_,_->})
                assertTrue(admitted)
            }
            assertEquals("HELLO",output.readText())
        } finally {dir.deleteRecursively()}
    }

    @Test fun positiveLengthPrematureEofRetainsOldPartialAndRetryableIo() = runBlocking {
        val dir=Files.createTempDirectory("download-empty-truncated").toFile()
        val partial=File(dir,"movie.part").apply { writeText("HELLO") }
        var admissions=0
        try {
            serve(listOf(Reply("200 OK","Content-Length: 10"))) { url,_ ->
                val error=assertFailsWith<IOException> {
                    transferAndroidDownload(downloadItem(url),FileDownloadSink(partial),null,resumeKey=DownloadResumeKey.generate(),
                        onHeaders={_,_,_->admissions++},onProgress={_,_->})
                }
                assertTrue(shouldRetryAndroidDownload(error,0))
            }
            assertEquals("HELLO",partial.readText())
            assertEquals(0,admissions)
        } finally {dir.deleteRecursively()}
    }

    @Test fun validRange416ThenEmptyFullResponseCannotDestroyPartial() = runBlocking {
        val dir=Files.createTempDirectory("download-empty-416").toFile()
        val partial=File(dir,"movie.part").apply { writeText("HELLO") }
        var admissions=0
        try {
            serve(listOf(Reply("416 Range Not Satisfiable","Content-Length: 0"),Reply("200 OK","Content-Length: 0"))) { url,requests ->
                val key=DownloadResumeKey.generate()
                val host=Request.Builder().url(url).build().url
                val request=Request.Builder().url(url)
                    .header("Host","${host.host}:${host.port}")
                    .header("Connection","Keep-Alive")
                    .header("User-Agent","okhttp/${OkHttp.VERSION}")
                    .header("Accept-Encoding","identity")
                    .header("Authorization","Bearer test").build()
                val error=assertFailsWith<EmptyDownloadResponseException> {
                    transferAndroidDownload(downloadItem(url),FileDownloadSink(partial),"\"v1\"",
                        resumeKey=key,validatorFingerprint=key.fingerprint(request),
                        onHeaders={_,_,_->admissions++},onProgress={_,_->})
                }
                assertEquals(DownloadFailureKind.EmptyResponse.message,projectAndroidDownloadFailure(error))
                assertFalse(shouldRetryAndroidDownload(error,0))
                assertEquals(2,requests.size)
                assertTrue(requests[0].any{it.equals("Range: bytes=5-",ignoreCase=true)})
                assertTrue(requests[1].none{it.startsWith("Range:",ignoreCase=true)})
            }
            assertEquals("HELLO",partial.readText())
            assertEquals(0,admissions)
        } finally {dir.deleteRecursively()}
    }

    @Test fun cancellingFullRestartBeforeFirstByteRetainsPriorPartial() = runBlocking {
        val dir=Files.createTempDirectory("download-empty-paused").toFile()
        val partial=File(dir,"movie.part").apply { writeText("HELLO") }
        var admissions=0
        try {
            ServerSocket(0,1,InetAddress.getByName("127.0.0.1")).use { server ->
                server.soTimeout=5000
                val release=CompletableDeferred<Unit>()
                val readStarted=CompletableDeferred<Unit>()
                val serving=async(Dispatchers.IO) {
                    server.accept().use { socket ->
                        socket.soTimeout=5000
                        val input=socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                        assertTrue(assertNotNull(input.readLine()).startsWith("GET "))
                        while(assertNotNull(input.readLine()).isNotEmpty()) {}
                        val output=socket.getOutputStream()
                        output.write("HTTP/1.1 200 OK\r\nContent-Type: video/mp4\r\nContent-Length: 10\r\nConnection: keep-alive\r\n\r\n".toByteArray(Charsets.US_ASCII))
                        output.flush()
                        release.await()
                    }
                }
                val client=downloadHttpClient.newBuilder().addInterceptor { chain ->
                    val response=chain.proceed(chain.request())
                    val original=response.body
                    val wrapped=object:ResponseBody() {
                        private val buffered=object:ForwardingSource(original.source()) {
                            override fun read(sink:Buffer,byteCount:Long):Long {
                                readStarted.complete(Unit)
                                return super.read(sink,byteCount)
                            }
                        }.buffer()
                        override fun contentType()=original.contentType()
                        override fun contentLength()=original.contentLength()
                        override fun source():BufferedSource=buffered
                    }
                    response.newBuilder().body(wrapped).build()
                }.build()
                val worker=async(Dispatchers.Default) {
                    transferAndroidDownload(downloadItem("http://127.0.0.1:${server.localPort}/video"),FileDownloadSink(partial),null,
                        resumeKey=DownloadResumeKey.generate(),client=client,onHeaders={_,_,_->admissions++},onProgress={_,_->})
                }
                try {
                    withTimeout(5000L){readStarted.await()}
                    withTimeout(5000L){worker.cancelAndJoin()}
                    assertEquals("HELLO",partial.readText())
                    assertEquals(0,admissions)
                } finally {
                    release.complete(Unit)
                    worker.cancelAndJoin()
                    serving.cancelAndJoin()
                }
            }
        } finally {dir.deleteRecursively()}
    }
    @Test fun freshEmptyVideoNeverCreatesAFileOrPublishesHeaders() = runBlocking {
        val dir=Files.createTempDirectory("download-empty-fresh").toFile()
        val partial=File(dir,"movie.part")
        var admissions=0
        try {
            serve(listOf(Reply("200 OK","Content-Length: 0"))) { url,_ ->
                assertFailsWith<EmptyDownloadResponseException> {
                    transferAndroidDownload(downloadItem(url),FileDownloadSink(partial),null,resumeKey=DownloadResumeKey.generate(),
                        onHeaders={_,_,_->admissions++},onProgress={_,_->})
                }
            }
            assertFalse(partial.exists())
            assertEquals(0,admissions)
        } finally {dir.deleteRecursively()}
    }

}
