package com.nuvio.app.features.catalog

import android.app.Application
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.CustomPosterUrlStorage
import com.nuvio.app.features.addons.AddonHttpClientProvider
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.HomeCatalogSettingsStorage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.MockWebServer
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CatalogPaginationRetryRepositoryTest {
    @BeforeTest
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        AddonHttpClientProvider.initialize(context)
        HomeCatalogSettingsStorage.initialize(context)
        HomeCatalogSettingsStorage.savePayload("")
        HomeCatalogSettingsRepository.clearLocalState()
        CustomPosterUrlStorage.initialize(context)
        CustomPosterUrlStorage.savePattern(null)
        CustomPosterUrlRepository.clearLocalState()
        CatalogRepository.clear()
    }

    @AfterTest
    fun cleanup() {
        CatalogRepository.clear()
        HomeCatalogSettingsRepository.clearLocalState()
        CustomPosterUrlRepository.clearLocalState()
    }

    @Test
    fun failedContinuationRetainsRowsAndRetriesOnlyItsExactCurrentCursor(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Cache-Control", "no-store")
                .setBody("""{"metas":[{"id":"one","type":"movie","name":"First title"}]}"""))
            server.enqueue(MockResponse().setResponseCode(500).setBody("Synthetic interrupted continuation"))
            server.enqueue(MockResponse().setHeader("Cache-Control", "no-store")
                .setBody("""{"metas":[{"id":"two","type":"movie","name":"Second title"}]}"""))

            val target = CatalogTarget.Addon(
                manifestUrl = server.url("/manifest.json").toString(),
                contentType = "movie",
                catalogId = "sample",
                supportsPagination = true,
            )
            val owner = CatalogStateOwner(target, HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent)
            withTimeout(15_000) {
                CatalogRepository.load(target, force = true)
                val first = CatalogRepository.uiState.first {
                    it.owner == owner && !it.isLoading && it.items.size == 1
                }
                assertEquals(1, first.nextSkip)
                CatalogRepository.loadMore(owner, first.publicationGeneration)
                val failed = CatalogRepository.uiState.first {
                    it.owner == owner && !it.isLoading && it.errorMessage != null
                }
                assertEquals(first.items, failed.items)
                assertEquals(first.nextSkip, failed.nextSkip)
                assertFalse(failed.canLoadMore)
                assertTrue(failed.canRetryPagination)
                assertFalse(failed.errorMessage.orEmpty().contains(target.manifestUrl))
                assertEquals(CatalogReconnectAction.RetryFailedPage, failed.reconnectAction())

                // The near-tail observer, stale generation, wrong cursor and another route
                // must not admit replacement work.
                CatalogRepository.loadMore(owner, failed.publicationGeneration)
                CatalogRepository.retryPage(owner, first.publicationGeneration, failed.nextSkip)
                CatalogRepository.retryPage(owner, failed.publicationGeneration, 99)
                CatalogRepository.retryPage(CatalogStateOwner(target.copy(catalogId = "other"), false),
                    failed.publicationGeneration, failed.nextSkip)
                assertEquals(failed, CatalogRepository.uiState.value)

                CatalogRepository.retryPage(owner, failed.publicationGeneration, failed.nextSkip)
                val recovered = CatalogRepository.uiState.first {
                    it.owner == owner && !it.isLoading && it.items.size == 2
                }
                assertEquals(listOf("one", "two"), recovered.items.map { it.id })
                assertEquals(2, recovered.nextSkip)
                assertNull(recovered.errorMessage)
                assertTrue(recovered.canLoadMore)
                assertFalse(recovered.canRetryPagination)

                assertEquals(3, server.requestCount)
                assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
                val continuation = assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
                val retried = assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
                assertEquals(continuation.path, retried.path)
                assertEquals("no-cache", retried.getHeader("Cache-Control"))

                CatalogRepository.clear()
                CatalogRepository.retryPage(owner, failed.publicationGeneration, failed.nextSkip)
                assertEquals(CatalogUiState(), CatalogRepository.uiState.value)
            }
        }
    }

    @Test
    fun reconnectChecksCurrentAdmissionWithoutAnOlderUiSnapshot(): Unit = runBlocking {
        val continuationEntered = CountDownLatch(1)
        val releaseContinuation = CountDownLatch(1)
        val starts = AtomicInteger()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    when (starts.incrementAndGet()) {
                        1 -> MockResponse().setHeader("Cache-Control", "no-store")
                            .setBody("""{"metas":[{"id":"one","type":"movie","name":"First title"}]}""")
                        2 -> {
                            continuationEntered.countDown()
                            releaseContinuation.await(10, TimeUnit.SECONDS)
                            MockResponse().setResponseCode(500)
                        }
                        else -> MockResponse().setHeader("Cache-Control", "no-store")
                            .setBody("""{"metas":[{"id":"two","type":"movie","name":"Second title"}]}""")
                    }
            }
            val target = CatalogTarget.Addon(server.url("/manifest.json").toString(), "movie", "sample", supportsPagination = true)
            val owner = CatalogStateOwner(target, HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent)
            try {
                withTimeout(15_000) {
                    CatalogRepository.load(target, force = true)
                    val first = CatalogRepository.uiState.first { it.owner == owner && !it.isLoading && it.items.size == 1 }
                    CatalogRepository.loadMore(owner, first.publicationGeneration)
                    assertTrue(continuationEntered.await(5, TimeUnit.SECONDS))
                    val admitted = CatalogRepository.uiState.value
                    assertTrue(admitted.isLoading)
                    assertEquals(1, admitted.nextSkip)

                    // A UI observer could still hold 'first'. Reconnect must use the
                    // actual admitted continuation instead of resetting to page zero.
                    CatalogRepository.reconnect(owner)
                    assertEquals(admitted, CatalogRepository.uiState.value)
                    CatalogRepository.reconnect(CatalogStateOwner(target.copy(catalogId = "other"), false))
                    assertEquals(admitted, CatalogRepository.uiState.value)
                    releaseContinuation.countDown()
                    val failed = CatalogRepository.uiState.first { it.owner == owner && it.canRetryPagination }
                    assertEquals(1, failed.nextSkip)
                    CatalogRepository.reconnect(owner)
                    val recovered = CatalogRepository.uiState.first { it.owner == owner && !it.isLoading && it.items.size == 2 }
                    assertEquals(listOf("one", "two"), recovered.items.map { it.id })

                    assertEquals(3, server.requestCount)
                    assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
                    val continuation = assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
                    val retried = assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
                    assertEquals(continuation.path, retried.path)
                }
            } finally {
                releaseContinuation.countDown()
            }
        }
    }
}
