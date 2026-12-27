package com.nuvio.app.features.player

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LatestArtworkWorkHttpTest {
    @Test
    fun cancellingObsoleteHttpCallAllowsLatestArtworkBeforeOldServerResponds() {
        MockWebServer().use { server ->
            val oldEntered = CountDownLatch(1)
            val releaseOld = CountDownLatch(1)
            val latestDone = CountDownLatch(1)
            val oldFailure = AtomicReference<Throwable?>()
            val latestResult = AtomicReference<String?>()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (request.path == "/old") {
                        oldEntered.countDown()
                        releaseOld.await(10, TimeUnit.SECONDS)
                        return MockResponse().setBody("obsolete")
                    }
                    return MockResponse().setBody("latest")
                }
            }
            val client = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()
            val old = client.newCall(Request.Builder().url(server.url("/old")).build())
            val latest = client.newCall(Request.Builder().url(server.url("/latest")).build())
            val work = LatestArtworkWork()
            try {
                work.replace(cancel = old::cancel, run = {
                    oldFailure.set(runCatching { old.execute().use { it.body?.string() } }.exceptionOrNull())
                })
                assertTrue(oldEntered.await(5, TimeUnit.SECONDS))
                work.replace(cancel = latest::cancel, run = {
                    try {
                        latestResult.set(latest.execute().use { it.body?.string() })
                    } finally {
                        latestDone.countDown()
                    }
                })
                // The old response remains blocked. Only actual cancellation can
                // release the serial worker early enough for the newest request.
                assertTrue(latestDone.await(5, TimeUnit.SECONDS))
                assertEquals("latest", latestResult.get())
                assertIs<IOException>(oldFailure.get())
                assertTrue(old.isCanceled())
                assertEquals(2, server.requestCount)
            } finally {
                releaseOld.countDown()
                work.close()
            }
        }
    }
}
