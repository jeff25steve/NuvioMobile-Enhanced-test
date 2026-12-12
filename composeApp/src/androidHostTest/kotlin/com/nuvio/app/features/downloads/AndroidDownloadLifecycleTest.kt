package com.nuvio.app.features.downloads

import android.app.job.JobInfo
import android.app.job.JobScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidDownloadLifecycleTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun scheduledDownloadsArePersistedUserInitiatedTransfers() {
        val context = RuntimeEnvironment.getApplication()
        val scheduler = AndroidDownloadScheduler(context)
        val transfer = AndroidDownloadStore(temporary.newFolder()).begin(downloadItem())

        val job = scheduler.buildJob(transfer)

        assertTrue(job.isUserInitiated)
        assertTrue(job.isPersisted)
        assertNotNull(job.requiredNetwork)
        assertEquals(JobInfo.NETWORK_BYTES_UNKNOWN.toLong(), job.estimatedNetworkDownloadBytes)
        assertEquals(transfer.generation, job.extras.getString(AndroidDownloadScheduler.GENERATION))
        assertEquals(transfer.item.fileName, job.extras.getString(AndroidDownloadScheduler.FILE_NAME))
        assertEquals(DownloadsTransferJobService::class.java.name, job.service.className)
        assertEquals(2, job.extras.size())
    }

    @Test
    fun completedManagedTransfersAreExcludedFromNotificationTracking() {
        val transfers = DownloadStatus.values().mapIndexed { index, status ->
            AndroidDownloadTransfer(
                item = downloadItem(id = status.name).copy(
                    fileName = "${status.name}.mkv",
                    status = status,
                ),
                jobId = index,
                generation = status.name,
            )
        }

        assertEquals(
            setOf("Downloading", "Paused", "Failed"),
            activeManagedNotificationIds(transfers),
        )
    }

    @Test
    fun transferStateAndCredentialsSurviveProcessRecreation() {
        val directory = temporary.newFolder()
        val store = AndroidDownloadStore(directory)
        val transfer = store.begin(downloadItem())
        store.update(transfer.item.fileName, transfer.generation) {
            it.copy(validator = "\"v1\"", item = it.item.copy(downloadedBytes = 12L, totalBytes = 100L))
        }

        val restored = assertNotNull(AndroidDownloadStore(directory).get(transfer.item.fileName))

        assertEquals(DownloadStatus.Downloading, restored.item.status)
        assertEquals(12L, restored.item.downloadedBytes)
        assertEquals(transfer.item.sourceHeaders, restored.item.sourceHeaders)
        assertEquals("\"v1\"", restored.validator)
        assertEquals(transfer.generation, restored.generation)
        assertEquals(transfer.jobId, restored.jobId)
    }

    @Test
    fun enqueueRecreatesAnActiveStoreRecordWhosePersistedSystemJobDisappeared() {
        val context = RuntimeEnvironment.getApplication()
        val scheduler = AndroidDownloadScheduler(context)
        val item = downloadItem().copy(fileName = "missing-system-job.mkv")
        val original = scheduler.store.begin(item)

        val enqueued = scheduler.enqueue(item)

        assertNotEquals(original.generation, enqueued.generation)
        assertEquals(DownloadStatus.Downloading, enqueued.item.status)
        val jobs = context.getSystemService(JobScheduler::class.java)
            .forNamespace(AndroidDownloadScheduler.JOB_NAMESPACE)
        assertNotNull(jobs.getPendingJob(enqueued.jobId))
    }

    @Test
    fun enqueueReusesAnExistingPendingSystemJobWithoutChangingGeneration() {
        val context = RuntimeEnvironment.getApplication()
        val scheduler = AndroidDownloadScheduler(context)
        val item = downloadItem().copy(fileName = "already-scheduled.mkv")

        val first = scheduler.enqueue(item)
        val second = scheduler.enqueue(item)

        assertEquals(first.generation, second.generation)
        assertEquals(first.jobId, second.jobId)
        val jobs = context.getSystemService(JobScheduler::class.java)
            .forNamespace(AndroidDownloadScheduler.JOB_NAMESPACE)
        assertNotNull(jobs.getPendingJob(first.jobId))
    }

    @Test
    fun restoreKeepsAnActiveTransferWhenItsSystemJobIsScheduled() {
        val context = RuntimeEnvironment.getApplication()
        val scheduler = AndroidDownloadScheduler(context)
        val item = downloadItem().copy(fileName = "scheduled-restore.mkv")
        val transfer = scheduler.store.begin(item)
        val jobs = context.getSystemService(JobScheduler::class.java)
            .forNamespace(AndroidDownloadScheduler.JOB_NAMESPACE)
        assertEquals(JobScheduler.RESULT_SUCCESS, jobs.schedule(scheduler.buildJob(transfer)))

        assertEquals(DownloadStatus.Downloading, scheduler.restore(item).status)
        assertEquals(transfer, scheduler.store.get(item.fileName))
    }

    @Test
    fun missingSystemJobIsPausedInsteadOfSilentlyRescheduling() {
        val scheduler = AndroidDownloadScheduler(RuntimeEnvironment.getApplication())
        val transfer = scheduler.store.begin(downloadItem().copy(fileName = "stopped.mkv"))

        assertEquals(DownloadStatus.Paused, scheduler.restore(transfer.item).status)
    }

    @Test
    fun staleWorkerCannotOverwriteAResumedTransfer() {
        val store = AndroidDownloadStore(temporary.newFolder())
        val first = store.begin(downloadItem())
        store.update(first.item.fileName, first.generation) { it.copy(item = it.item.copy(status = DownloadStatus.Paused)) }
        val resumed = store.begin(first.item)

        store.update(first.item.fileName, first.generation) { it.copy(item = it.item.copy(status = DownloadStatus.Failed)) }

        assertNotEquals(first.generation, resumed.generation)
        assertEquals(resumed, store.get(first.item.fileName))
    }

    @Test
    fun pauseIfDownloadingOnlyTransitionsTheMatchingActiveGeneration() {
        val store = AndroidDownloadStore(temporary.newFolder())
        val transfer = store.begin(downloadItem())

        val paused = assertNotNull(store.pauseIfDownloading(transfer.item.fileName, transfer.generation))

        assertEquals(DownloadStatus.Paused, paused.item.status)
        assertNull(store.pauseIfDownloading(transfer.item.fileName, transfer.generation))
        assertEquals(paused, store.get(transfer.item.fileName))
    }

    @Test
    fun pauseIfDownloadingCannotRewindACompletedTransfer() {
        val store = AndroidDownloadStore(temporary.newFolder())
        val transfer = store.begin(downloadItem())
        val completed = assertNotNull(
            store.update(transfer.item.fileName, transfer.generation) {
                it.copy(
                    item = it.item.copy(
                        status = DownloadStatus.Completed,
                        localFileUri = "content://downloads/document/final",
                        downloadedBytes = 100L,
                        totalBytes = 100L,
                    ),
                )
            },
        )

        assertNull(store.pauseIfDownloading(transfer.item.fileName, transfer.generation))

        assertEquals(completed, store.get(transfer.item.fileName))
        assertEquals(DownloadStatus.Completed, store.get(transfer.item.fileName)?.item?.status)
    }

    @Test
    fun stalePauseCannotChangeAResumedGeneration() {
        val store = AndroidDownloadStore(temporary.newFolder())
        val original = store.begin(downloadItem())
        store.update(original.item.fileName, original.generation) {
            it.copy(item = it.item.copy(status = DownloadStatus.Paused))
        }
        val resumed = store.begin(original.item)

        assertNull(store.pauseIfDownloading(original.item.fileName, original.generation))

        assertNotEquals(original.generation, resumed.generation)
        assertEquals(resumed, store.get(original.item.fileName))
    }

    @Test
    fun schedulerPauseReturnsTheCompletedStateInsteadOfRewindingIt() {
        val scheduler = AndroidDownloadScheduler(RuntimeEnvironment.getApplication())
        val transfer = scheduler.store.begin(downloadItem())
        val completed = assertNotNull(
            scheduler.store.update(transfer.item.fileName, transfer.generation) {
                it.copy(
                    item = it.item.copy(
                        status = DownloadStatus.Completed,
                        localFileUri = "content://downloads/document/final",
                        downloadedBytes = 100L,
                        totalBytes = 100L,
                    ),
                )
            },
        )

        val result = scheduler.pause(transfer.item.fileName, transfer.generation)

        assertEquals(completed, result)
        assertEquals(DownloadStatus.Completed, result?.item?.status)
        assertEquals(completed, scheduler.store.get(transfer.item.fileName))
    }

    @Test
    fun backgroundExecutionDoesNotNeedRepositoryOrActivityCallbacks(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("complete video"))
            val scheduler = AndroidDownloadScheduler(context)
            val item = downloadItem(server.url("/video").toString(), "background").copy(fileName = "background.mkv")
            val transfer = scheduler.store.begin(item)

            assertFalse(scheduler.execute(transfer) { })

            val recreated = AndroidDownloadScheduler(context)
            val restored = recreated.restore(item)
            assertEquals(DownloadStatus.Completed, restored.status)
            assertEquals("complete video", File(recreated.directory, item.fileName).readText())
            assertEquals(14L, restored.downloadedBytes)
            assertNotNull(restored.localFileUri)
        }
    }

    @Test
    fun pausedTransferIsNotRestartedBySystemRedelivery(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val scheduler = AndroidDownloadScheduler(context)
        val transfer = scheduler.store.begin(downloadItem().copy(fileName = "paused.mkv"))
        scheduler.store.update(transfer.item.fileName, transfer.generation) {
            it.copy(item = it.item.copy(status = DownloadStatus.Paused))
        }

        assertFalse(scheduler.execute(transfer) { error("Paused download must not transfer data") })
        assertEquals(DownloadStatus.Paused, scheduler.restore(transfer.item).status)
    }

    @Test
    fun completedRenameIsRecoveredAfterProcessDeathBeforeStateCommit(): Unit = runBlocking {
        val scheduler = AndroidDownloadScheduler(RuntimeEnvironment.getApplication())
        val transfer = scheduler.store.begin(downloadItem().copy(fileName = "finalized.mkv"))
        scheduler.directory.mkdirs()
        File(scheduler.directory, transfer.item.fileName).writeText("final data")

        assertFalse(scheduler.execute(transfer) { })

        assertEquals(DownloadStatus.Completed, scheduler.store.get(transfer.item.fileName)?.item?.status)
        assertEquals(10L, scheduler.store.get(transfer.item.fileName)?.item?.downloadedBytes)
    }

    @Test
    fun cancellingWorkerAfterUserPauseKeepsPausedStateAndPartialBytes(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val scheduler = AndroidDownloadScheduler(context)
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setBody("abcdefghij")
                    .throttleBody(1, 10, TimeUnit.SECONDS),
            )
            val item = downloadItem(server.url("/video").toString(), "pause-cancel")
                .copy(fileName = "pause-cancel.mkv")
            val transfer = scheduler.store.begin(item)
            val worker = androidx.work.testing.TestListenableWorkerBuilder<DownloadsTransferWorker>(context)
                .setInputData(
                    androidx.work.workDataOf(
                        AndroidDownloadScheduler.FILE_NAME to item.fileName,
                        AndroidDownloadScheduler.GENERATION to transfer.generation,
                    ),
                )
                .setForegroundUpdater { _, _, _ ->
                    androidx.work.impl.utils.futures.SettableFuture.create<Void>().apply { set(null) }
                }
                .build()

            val running = async(Dispatchers.Default) { worker.doWork() }
            try {
                withContext(Dispatchers.IO) { assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)) }
                val partial = File(scheduler.directory, "${item.fileName}.part")
                withTimeout(5_000L) {
                    while (partial.length() == 0L) delay(10L)
                }

                val paused = assertNotNull(scheduler.pause(item.fileName, transfer.generation))
                assertEquals(DownloadStatus.Paused, paused.item.status)
                running.cancelAndJoin()

                val persisted = assertNotNull(scheduler.store.get(item.fileName))
                assertEquals(DownloadStatus.Paused, persisted.item.status)
                assertTrue(partial.length() > 0L, "A user pause must preserve resumable partial bytes")
                assertFalse(File(scheduler.directory, item.fileName).exists())
            } finally {
                running.cancelAndJoin()
            }
        }
    }

    @Test
    fun schedulerLifecycleLockSerializesCriticalSectionsAcrossThreads() {
        val firstEntered = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val secondAttempting = CountDownLatch(1)
        val secondEntered = CountDownLatch(1)

        val first = Thread {
            AndroidDownloadSchedulerLifecycleLock.withLock {
                firstEntered.countDown()
                releaseFirst.await(5, TimeUnit.SECONDS)
            }
        }.apply { start() }

        assertTrue(firstEntered.await(2, TimeUnit.SECONDS))
        val second = Thread {
            secondAttempting.countDown()
            AndroidDownloadSchedulerLifecycleLock.withLock { secondEntered.countDown() }
        }.apply { start() }

        try {
            assertTrue(secondAttempting.await(2, TimeUnit.SECONDS))
            val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (secondEntered.count > 0L &&
                second.state != Thread.State.BLOCKED &&
                System.nanoTime() < deadlineNanos
            ) {
                Thread.yield()
            }
            assertEquals(Thread.State.BLOCKED, second.state)
        } finally {
            releaseFirst.countDown()
        }

        assertTrue(secondEntered.await(2, TimeUnit.SECONDS))
        first.join(2_000)
        second.join(2_000)
        assertFalse(first.isAlive)
        assertFalse(second.isAlive)
    }
}
