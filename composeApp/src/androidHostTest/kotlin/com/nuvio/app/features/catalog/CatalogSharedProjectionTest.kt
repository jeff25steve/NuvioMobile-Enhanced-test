package com.nuvio.app.features.catalog

import android.app.Application
import com.nuvio.app.features.addons.AddonHttpClientProvider
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CatalogSharedProjectionTest {
    @Test
    fun coalescedConsumersShareOnlyTheExactProjectionOfTheSameResponse(): Unit = runBlocking {
        AddonHttpClientProvider.initialize(RuntimeEnvironment.getApplication())
        val requestEntered = CountDownLatch(1)
        val releaseBody = CountDownLatch(1)
        val body = """
            {"metas":[
               {"id":"a","type":"movie","name":"First","description":"A","genres":["Drama"]},
               {"id":"a","type":"movie","name":"Duplicate"},
               null,
               {"id":"b","type":"movie","name":"Second"},
               {"id":"c","type":"movie","name":"Third"}
            ]}
        """.trimIndent()

        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requestEntered.countDown()
                    if (!releaseBody.await(10, TimeUnit.SECONDS)) {
                        return MockResponse().setResponseCode(500)
                    }
                    return MockResponse().setHeader("Cache-Control", "no-store").setBody(body)
                }
            }
            val url = server.url("/manifest.json").toString()
            try {
                withTimeout(15_000) {
                    val first = async(start = CoroutineStart.UNDISPATCHED) {
                        fetchCatalogPage(url, "movie", "sample", maxItems = 2, forceRefresh = true)
                    }
                    assertTrue(requestEntered.await(5, TimeUnit.SECONDS), "First transport did not start")
                    // The first transport cannot complete until releaseBody. UNDISPATCHED
                    // joins both additional consumers before letting the response arrive.
                    val second = async(start = CoroutineStart.UNDISPATCHED) {
                        fetchCatalogPage(url, "movie", "sample", maxItems = 2, forceRefresh = true)
                    }
                    val full = async(start = CoroutineStart.UNDISPATCHED) {
                        fetchCatalogPage(url, "movie", "sample", forceRefresh = true)
                    }
                    releaseBody.countDown()

                    val limited = first.await()
                    val unrestricted = full.await()
                    assertEquals(1, server.requestCount)
                    assertEquals(listOf("a", "b"), limited.items.map { it.id })
                    assertEquals(listOf("a", "b", "c"), unrestricted.items.map { it.id })
                    assertEquals(5, limited.rawItemCount)
                    assertEquals(5, unrestricted.nextSkip)
                    assertEquals(limited.items, unrestricted.items.take(2))
                    assertSame(limited.items, second.await().items)

                    // A completed response is not a new long-lived parsed-page cache.
                    val next = fetchCatalogPage(url, "movie", "sample", maxItems = 2, forceRefresh = true)
                    assertEquals(2, server.requestCount)
                    assertEquals(limited, next)
                    assertNotSame(limited.items, next.items)
                }
            } finally {
                releaseBody.countDown()
            }
        }
    }
}
