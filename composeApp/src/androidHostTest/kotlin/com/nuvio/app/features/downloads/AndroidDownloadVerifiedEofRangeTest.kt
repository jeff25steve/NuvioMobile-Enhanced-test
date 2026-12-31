package com.nuvio.app.features.downloads

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.nio.file.Files
import java.util.Collections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

import okhttp3.OkHttp
import okhttp3.Request

class AndroidDownloadVerifiedEofRangeTest {
    private data class Reply(val status:String,val headers:String,val body:String="")
    private val complete416=Reply("416 Range Not Satisfiable","Content-Range: bytes */5\r\nETag: \"v1\"\r\nContent-Length: 0")
    private val full=Reply("200 OK","ETag: \"v2\"\r\nContent-Length: 5","WORLD")

    private suspend fun <T> serve(replies:List<Reply>, block:suspend(String,List<List<String>>)->T):T = coroutineScope {
        ServerSocket(0,1,InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout=5000
            val requests=Collections.synchronizedList(mutableListOf<List<String>>())
            val serving=async(Dispatchers.IO) {
                for (reply in replies) {
                    val socket=try{server.accept()}catch(error:SocketException){if(server.isClosed)return@async else throw error}
                    socket.use {
                        it.soTimeout=5000
                        val input=it.getInputStream().bufferedReader(Charsets.US_ASCII)
                        assertTrue(assertNotNull(input.readLine()).startsWith("GET "))
                        val headers=mutableListOf<String>()
                        while(true){val line=assertNotNull(input.readLine()); if(line.isEmpty())break else headers+=line}
                        requests+=headers
                        val output=it.getOutputStream()
                        output.write(("HTTP/1.1 ${reply.status}\r\nConnection: close\r\n${reply.headers}\r\n\r\n"+reply.body).toByteArray(Charsets.US_ASCII))
                        output.flush()
                    }
                }
            }
            try { block("http://127.0.0.1:${server.localPort}/video",requests) }
            finally { server.close(); serving.cancelAndJoin() }
        }
    }

    private class RecordingSink(private val file:File,private val beforeAppend:(()->Unit)?=null):DownloadSink {
        private val delegate=FileDownloadSink(file)
        var appendOpens=0
        var replacementOpens=0
        var truncations=0
        override fun length()=delegate.length()
        override fun open(append:Boolean):FileOutputStream {
            if(append){appendOpens++;beforeAppend?.invoke()}else replacementOpens++
            return delegate.open(append)
        }
        override fun truncate(length:Long){truncations++;delegate.truncate(length)}
    }

    private fun proof(key:DownloadResumeKey,url:String):String {
        val target=Request.Builder().url(url).build().url
        return key.fingerprint(Request.Builder().url(url)
            .header("Host","${target.host}:${target.port}")
            .header("Connection","Keep-Alive")
            .header("User-Agent","okhttp/${OkHttp.VERSION}")
            .header("Accept-Encoding","identity")
            .header("Authorization","Bearer test").build())
    }

    @Test fun exactVerifiedEof416CompletesWithoutFetchingOrReplacingWholeVideo()=runBlocking {
        val dir=Files.createTempDirectory("download-eof-proof").toFile()
        val partial=File(dir,"movie.part").apply{writeText("HELLO")}
        val sink=RecordingSink(partial)
        try {
            serve(listOf(complete416,full)){url,requests->
                val key=DownloadResumeKey.generate()
                val fingerprint=proof(key,url)
                val headers=mutableListOf<Triple<Long?,String?,String?>>()
                val progress=mutableListOf<Pair<Long,Long?>>()
                transferAndroidDownload(downloadItem(url).copy(totalBytes=5L),sink,"\"v1\"",
                    resumeKey=key,validatorFingerprint=fingerprint,
                    onHeaders={total,validator,identity->headers+=Triple(total,validator,identity)},
                    onProgress={bytes,total->progress+=bytes to total})
                assertEquals(1,requests.size)
                assertTrue(requests.single().any{it.equals("Range: bytes=5-",ignoreCase=true)})
                assertTrue(requests.single().any{it.equals("If-Range: \"v1\"",ignoreCase=true)})
                assertEquals(listOf<Triple<Long?,String?,String?>>(Triple(5L,"\"v1\"",fingerprint)),headers)
                assertEquals(listOf<Pair<Long,Long?>>(5L to 5L),progress)
            }
            assertEquals("HELLO",partial.readText())
            assertEquals(0,sink.truncations)
            assertEquals(0,sink.replacementOpens)
            assertEquals(1,sink.appendOpens)
        }finally{dir.deleteRecursively()}
    }

    @Test fun missingConflictingOrIncomplete416EvidenceRetainsFullRestart()=runBlocking {
        val variants=listOf(
            Triple("Content-Range: bytes */5",5L,"HELLO"),
            Triple("Content-Range: bytes */5\r\nETag: W/\"v1\"",5L,"HELLO"),
            Triple("Content-Range: bytes */5\r\nETag: \"different\"",5L,"HELLO"),
            Triple("Content-Range: bytes */5\r\nETag: \"v1\"\r\nETag: \"v1\"",5L,"HELLO"),
            Triple("ETag: \"v1\"",5L,"HELLO"),
            Triple("Content-Range: bytes */5\r\nContent-Range: bytes */5\r\nETag: \"v1\"",5L,"HELLO"),
            Triple("Content-Range: bytes */6\r\nETag: \"v1\"",5L,"HELLO"),
            Triple("Content-Range: bytes 0-4/5\r\nETag: \"v1\"",5L,"HELLO"),
            Triple("Content-Range: bytes */9223372036854775808\r\nETag: \"v1\"",5L,"HELLO"),
            Triple("Content-Range: bytes */5\r\nETag: \"v1\"",null,"HELLO"),
            Triple("Content-Range: bytes */5\r\nETag: \"v1\"",6L,"HELLO"),
            Triple("Content-Range: bytes */5\r\nETag: \"v1\"",5L,"HE")
        )
        for((fields,storedTotal,oldBytes) in variants){
            val dir=Files.createTempDirectory("download-eof-fallback").toFile()
            val partial=File(dir,"movie.part").apply{writeText(oldBytes)}
            val sink=RecordingSink(partial)
            try {
                serve(listOf(Reply("416 Range Not Satisfiable","$fields\r\nContent-Length: 0"),full)){url,requests->
                    val key=DownloadResumeKey.generate()
                    transferAndroidDownload(downloadItem(url).copy(totalBytes=storedTotal),sink,"\"v1\"",
                        resumeKey=key,validatorFingerprint=proof(key,url),onHeaders={_,_,_->},onProgress={_,_->})
                    assertEquals(2,requests.size)
                    assertTrue(requests.first().any{it.equals("Range: bytes=${oldBytes.length}-",ignoreCase=true)})
                    assertTrue(requests.last().none{it.startsWith("Range:",ignoreCase=true)||it.startsWith("If-Range:",ignoreCase=true)})
                }
                assertEquals("WORLD",partial.readText())
                assertEquals(0,sink.appendOpens)
                assertEquals(1,sink.replacementOpens)
            }finally{dir.deleteRecursively()}
        }
    }

    @Test fun unadmittedRangeNeverUses416AsProof()=runBlocking {
        val dir=Files.createTempDirectory("download-eof-untrusted").toFile()
        val partial=File(dir,"movie.part").apply{writeText("HELLO")}
        try {
            serve(listOf(complete416)){url,requests->
                val error=assertFailsWith<DownloadHttpException>{
                    transferAndroidDownload(downloadItem(url).copy(totalBytes=5L),FileDownloadSink(partial),"\"v1\"",
                        resumeKey=DownloadResumeKey.generate(),validatorFingerprint="0".repeat(64),
                        onHeaders={_,_,_->error("untrusted416 cannot publish")},onProgress={_,_->})
                }
                assertEquals(416,error.statusCode)
                assertEquals(1,requests.size)
                assertTrue(requests.single().none{it.startsWith("Range:",ignoreCase=true)})
            }
            assertEquals("HELLO",partial.readText())
        }finally{dir.deleteRecursively()}
    }

    @Test fun changedSinkLengthDuringDurabilityCheckRestartsInsteadOfCompleting()=runBlocking {
        val dir=Files.createTempDirectory("download-eof-sink-change").toFile()
        val partial=File(dir,"movie.part").apply{writeText("HELLO")}
        val sink=RecordingSink(partial){partial.writeText("HE")}
        try {
            serve(listOf(complete416,full)){url,requests->
                val key=DownloadResumeKey.generate()
                transferAndroidDownload(downloadItem(url).copy(totalBytes=5L),sink,"\"v1\"",
                    resumeKey=key,validatorFingerprint=proof(key,url),onHeaders={_,_,_->},onProgress={_,_->})
                assertEquals(2,requests.size)
            }
            assertEquals("WORLD",partial.readText())
            assertEquals(1,sink.appendOpens)
        }finally{dir.deleteRecursively()}
    }

    @Test fun retiredExactEofCannotPublishCompletionOrDiscardBytes()=runBlocking {
        val dir=Files.createTempDirectory("download-eof-retire").toFile()
        val partial=File(dir,"movie.part").apply{writeText("HELLO")}
        var requestCount=0
        try {
            serve(listOf(complete416,full)){url,requests->
                val key=DownloadResumeKey.generate()
                assertFailsWith<CancellationException>{
                    transferAndroidDownload(downloadItem(url).copy(totalBytes=5L),FileDownloadSink(partial),"\"v1\"",
                        resumeKey=key,validatorFingerprint=proof(key,url),
                        onHeaders={_,_,_->throw CancellationException("fixture retired")},onProgress={_,_->error("retired")})
                }
                requestCount=requests.size
            }
            assertEquals("HELLO",partial.readText())
            assertEquals(1,requestCount)
        }finally{dir.deleteRecursively()}
    }

    @Test fun unsyncableExactEofCannotPublishCompletionOrDiscardBytes()=runBlocking {
        val dir=Files.createTempDirectory("download-eof-unsyncable").toFile()
        val partial=File(dir,"movie.part").apply{writeText("HELLO")}
        try {
            serve(listOf(complete416,full)){url,requests->
                val key=DownloadResumeKey.generate()
                val error=assertFailsWith<IOException>{
                    transferAndroidDownload(downloadItem(url).copy(totalBytes=5L),RecordingSink(partial){throw IOException("fixture durability failure")},"\"v1\"",
                        resumeKey=key,validatorFingerprint=proof(key,url),onHeaders={_,_,_->error("unsyncable")},onProgress={_,_->error("unsyncable")})
                }
                assertTrue(shouldRetryAndroidDownload(error,0))
                assertEquals(1,requests.size)
            }
            assertEquals("HELLO",partial.readText())
        }finally{dir.deleteRecursively()}
    }
}
