package com.nuvio.app.features.downloads

import org.junit.Rule

import androidx.work.ForegroundInfo
import androidx.work.ListenableWorker
import androidx.work.impl.utils.futures.SettableFuture
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 34])
class DownloadsTransferWorkerRecoveryTest {
    @get:Rule val serverStorageRule = ServerStorageTestRule()
    @Test
    fun transientHttpFailureReturnsRetryAndTheSameGenerationCanComplete(): Unit = kotlinx.coroutines.runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val scheduler = DownloadsPlatformDownloader.scheduler(context)
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503).setBody("temporarily unavailable"))
            server.enqueue(MockResponse().setBody("recovered video"))
            val item = downloadItem(server.url("/retry").toString(), "worker-retry")
                .copy(fileName = "worker-retry.mkv")
            val transfer = scheduler.store.begin(item)
            val input = workDataOf(
                AndroidDownloadScheduler.FILE_NAME to item.fileName,
                AndroidDownloadScheduler.GENERATION to transfer.generation,
            )

            val firstAttempt = worker(context, input)
            assertEquals(ListenableWorker.Result.retry(), firstAttempt.doWork())

            val retryState = assertNotNull(scheduler.store.get(item.fileName))
            assertEquals(transfer.generation, retryState.generation)
            assertEquals(DownloadStatus.Downloading, retryState.item.status)
            assertEquals(1, retryState.retryCount)
            assertEquals(1, server.requestCount)

            val secondAttempt = worker(context, input)
            assertEquals(ListenableWorker.Result.success(), secondAttempt.doWork())

            val completed = assertNotNull(scheduler.store.get(item.fileName))
            assertEquals(transfer.generation, completed.generation)
            assertEquals(DownloadStatus.Completed, completed.item.status)
            assertEquals("recovered video", java.io.File(scheduler.directory, item.fileName).readText())
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun staleWorkerGenerationCannotStartNetworkWorkAfterTransferIsResumed(): Unit = kotlinx.coroutines.runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val scheduler = DownloadsPlatformDownloader.scheduler(context)
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("must not be downloaded"))
            val item = downloadItem(server.url("/stale").toString(), "worker-stale")
                .copy(fileName = "worker-stale.mkv")
            val original = scheduler.store.begin(item)
            scheduler.store.update(item.fileName, original.generation) {
                it.copy(item = it.item.copy(status = DownloadStatus.Paused))
            }
            val resumed = scheduler.store.begin(item)
            assertNotEquals(original.generation, resumed.generation)

            val staleWorker = worker(
                context,
                workDataOf(
                    AndroidDownloadScheduler.FILE_NAME to item.fileName,
                    AndroidDownloadScheduler.GENERATION to original.generation,
                ),
            )

            assertEquals(ListenableWorker.Result.success(), staleWorker.doWork())

            assertEquals(0, server.requestCount)
            val current = assertNotNull(scheduler.store.get(item.fileName))
            assertEquals(resumed.generation, current.generation)
            assertEquals(DownloadStatus.Downloading, current.item.status)
        }
    }

    @Test
    fun duplicateDeliveryForCompletedGenerationDoesNotRepeatNetworkWork(): Unit = kotlinx.coroutines.runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val scheduler = DownloadsPlatformDownloader.scheduler(context)
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("completed exactly once"))
            val item = downloadItem(server.url("/duplicate").toString(), "worker-duplicate")
                .copy(fileName = "worker-duplicate.mkv")
            val transfer = scheduler.store.begin(item)
            val input = workDataOf(
                AndroidDownloadScheduler.FILE_NAME to item.fileName,
                AndroidDownloadScheduler.GENERATION to transfer.generation,
            )

            val firstDelivery = worker(context, input)
            assertEquals(ListenableWorker.Result.success(), firstDelivery.doWork())
            val completed = assertNotNull(scheduler.store.get(item.fileName))
            assertEquals(DownloadStatus.Completed, completed.item.status)
            assertEquals("completed exactly once", java.io.File(scheduler.directory, item.fileName).readText())
            assertEquals(1, server.requestCount)

            // WorkManager may redeliver the same generation after the transfer has committed.
            val duplicateDelivery = worker(context, input)
            assertEquals(ListenableWorker.Result.success(), duplicateDelivery.doWork())

            assertEquals(1, server.requestCount, "A completed generation must not issue another HTTP request")
            assertEquals(completed, scheduler.store.get(item.fileName))
            assertEquals("completed exactly once", java.io.File(scheduler.directory, item.fileName).readText())
        }
    }

    private fun worker(
        context: android.content.Context,
        input: androidx.work.Data,
    ) = TestListenableWorkerBuilder<DownloadsTransferWorker>(context)
        .setInputData(input)
        .setForegroundUpdater { _, _, _ ->
            SettableFuture.create<Void>().apply { set(null) }
        }
        .build()
}
