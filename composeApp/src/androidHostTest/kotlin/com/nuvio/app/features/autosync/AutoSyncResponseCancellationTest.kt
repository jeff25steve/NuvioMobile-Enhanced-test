package com.nuvio.app.features.autosync

import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.buffer
import okio.source

class AutoSyncResponseCancellationTest {
    @Test
    fun cancellationBetweenCallbackAndDispatchClosesUndeliveredBody() = runBlocking {
        val request = Request.Builder().url("https://example.com/").build()
        lateinit var callback: Callback
        val call = object : Call by OkHttpClient().newCall(request) {
            override fun enqueue(responseCallback: Callback) {
                callback = responseCallback
            }
        }
        var closed = false
        val stream = object : ByteArrayInputStream(byteArrayOf(1)) {
            override fun close() {
                closed = true
                super.close()
            }
        }
        val response = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(stream.source().buffer().asResponseBody())
            .build()

        val reader = launch(start = CoroutineStart.UNDISPATCHED) {
            call.awaitAutoSyncResponse().use { error("Cancelled reader received the body") }
        }
        // runBlocking queues the resumed reader until this coroutine yields.
        callback.onResponse(call, response)
        assertFalse(closed)
        reader.cancelAndJoin()
        assertTrue(closed, "The caller never reached use, so the callback must close the body")
    }
}
