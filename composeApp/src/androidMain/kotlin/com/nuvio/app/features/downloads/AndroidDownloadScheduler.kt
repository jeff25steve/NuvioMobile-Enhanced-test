package com.nuvio.app.features.downloads

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.net.Network
import android.os.Build
import android.os.PersistableBundle
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.nuvio.app.features.servers.ServerStorage
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool



/**
 * Serializes work per key without retaining one Mutex forever for every file ever seen.
 * The reference count includes both holders and waiters, so an entry cannot be reclaimed
 * while another coroutine still holds a reference to that same mutex.
 */
internal class KeyedMutex<K : Any> {
    private class Entry {
        val mutex = Mutex()
        var users = 0
    }

    private val entries = ConcurrentHashMap<K, Entry>()

    suspend fun <T> withLock(key: K, action: suspend () -> T): T {
        val entry = entries.compute(key) { _, current ->
            (current ?: Entry()).also { it.users++ }
        }!!
        return try {
            entry.mutex.withLock { action() }
        } finally {
            entries.compute(key) { _, current ->
                if (current !== entry) {
                    current
                } else {
                    entry.users--
                    if (entry.users == 0 && entry.mutex.tryLock()) {
                        entry.mutex.unlock()
                        null
                    } else {
                        entry
                    }
                }
            }
        }
    }
}

/** Retire the existing writer before its caller releases the per-file lock. */
internal suspend fun retireDownloadSubtitlePreparation(subtitles: Job) =
    withContext(NonCancellable) { subtitles.cancelAndJoin() }

internal object AndroidDownloadSchedulerLifecycleLock {
    private val monitor = Any()

    fun <T> withLock(block: () -> T): T = synchronized(monitor, block)
}

internal class AndroidDownloadScheduler private constructor(
    val context: Context,
    val store: AndroidDownloadStore,
    private val scheduledJobExists: ((Int) -> Boolean)?,
) {
    constructor(context: Context, scheduledJobExists: ((Int) -> Boolean)? = null) : this(
        context, AndroidDownloadStore(File(context.filesDir, "download-transfers")), scheduledJobExists,
    )

    internal constructor(context: Context, store: AndroidDownloadStore) : this(context, store, null)

    val directory = File(context.filesDir, "downloads")
    private val locks = KeyedMutex<String>()
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        ServerStorage.initialize(context)
        AndroidDownloadExport.initialize(context)
    }

    fun enqueue(item: DownloadItem): AndroidDownloadTransfer {
        val exportTreeUri = DownloadsSettingsRepository.run {
            ensureLoaded()
            downloadLocationUri.value
        }?.takeIf { it.isNotBlank() }
        var stalePartialUri: String? = null
        val result = AndroidDownloadSchedulerLifecycleLock.withLock {
            try {
                val previous = store.get(item.fileName)
                var transfer = store.begin(item, exportTreeUri)
                stalePartialUri = previous?.takeIf { it.item.id == item.id }?.partialDocumentUri
                    ?.takeIf { it != transfer.partialDocumentUri }
                val existing = previous?.generation == transfer.generation
                if (existing && Build.VERSION.SDK_INT >= 34) {
                    // A persisted store row is not proof that JobScheduler still owns the job.
                    // Recreate the generation when the system job disappeared; this also makes
                    // any late callback from the old job harmless.
                    if (hasScheduledJob(transfer.jobId)) return@withLock transfer
                    store.pauseIfDownloading(item.fileName, transfer.generation)
                    transfer = store.begin(item, exportTreeUri)
                }
                try {
                    if (Build.VERSION.SDK_INT >= 34) {
                        check(jobScheduler().schedule(buildJob(transfer)) == JobScheduler.RESULT_SUCCESS) {
                            "Android could not start the download. Open the app and try again."
                        }
                    } else {
                        val work = OneTimeWorkRequestBuilder<DownloadsTransferWorker>()
                            .setInputData(workDataOf(FILE_NAME to item.fileName, GENERATION to transfer.generation))
                            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (mobileDataAllowed()) NetworkType.CONNECTED else NetworkType.UNMETERED).build())
                            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                            .build()
                        val operation = WorkManager.getInstance(context).enqueueUniqueWork(
                            workName(transfer), if (existing) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE, work,
                        )
                        operation.result.addListener({
                            try {
                                operation.result.get()
                            } catch (error: Exception) {
                                fail(transfer, error)
                                notifyCurrent(item.fileName)
                            }
                        }, ContextCompat.getMainExecutor(context))
                    }
                } catch (error: Exception) {
                    if (Build.VERSION.SDK_INT >= 34) {
                        store.update(item.fileName, transfer.generation) {
                            it.copy(item = it.item.copy(status = DownloadStatus.Queued, errorMessage = null))
                        }
                        cancelScheduled(transfer)
                        Log.w(TAG, "Download is queued until the app returns to foreground", error)
                    } else {
                        fail(transfer, error)
                    }
                }
                store.get(item.fileName) ?: transfer
            } catch (error: DownloadResumeKeyPersistenceException) {
                // A failed begin publishes no new generation. If a redelivery
                // attempted to pause/rebegin an existing active job, retire only
                // the admitted row while still under the lifecycle lock.
                store.get(item.fileName)?.takeIf {
                    it.item.id == item.id && it.item.status == DownloadStatus.Downloading
                }?.let { active ->
                    store.failResumeKeyPersistence(active.item.fileName, active.generation)?.let { failed ->
                        try {
                            cancelScheduled(active)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            Log.w(TAG, "Unable to cancel failed download job")
                        }
                        // A notification failure must not replace the typed
                        // error that releases the common queue operation.
                        try {
                            DownloadsLiveStatusPlatform.notifyTransfer(failed.item)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            Log.w(TAG, "Unable to notify failed download state")
                        }
                    }
                }
                throw error
            }
        }
        stalePartialUri?.let { stale ->
            cleanupScope.launch { AndroidDownloadExport.delete(stale) }
        }
        return result
    }

    fun enqueueOrReportFailure(
        item: DownloadItem,
        onFailure: (String) -> Unit,
    ): AndroidDownloadTransfer? = try {
        enqueue(item)
    } catch (error: DownloadResumeKeyPersistenceException) {
        onFailure(projectAndroidDownloadFailure(error))
        null
    }

    @RequiresApi(34)
    private fun hasScheduledJob(jobId: Int): Boolean =
        scheduledJobExists?.invoke(jobId) ?: jobScheduler().allPendingJobs.any { it.id == jobId }

    @RequiresApi(34)
    internal fun buildJob(transfer: AndroidDownloadTransfer): JobInfo =
        JobInfo.Builder(transfer.jobId, ComponentName(context, DownloadsTransferJobService::class.java))
            .setUserInitiated(true)
            .setRequiredNetworkType(if (mobileDataAllowed()) JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_UNMETERED)
            .setPersisted(true)
            .setEstimatedNetworkBytes(transfer.item.totalBytes ?: JobInfo.NETWORK_BYTES_UNKNOWN.toLong(), 0L)
            .setBackoffCriteria(30_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .setExtras(PersistableBundle().apply {
                putString(FILE_NAME, transfer.item.fileName)
                putString(GENERATION, transfer.generation)
            })
            .build()

    private fun mobileDataAllowed(): Boolean {
        DownloadsSettingsRepository.ensureLoaded()
        return DownloadsSettingsRepository.allowMobileDataDownloads.value
    }

    @RequiresApi(34)
    private fun jobScheduler(): JobScheduler =
        context.getSystemService(JobScheduler::class.java).forNamespace(JOB_NAMESPACE)

    fun restore(item: DownloadItem): DownloadItem {
        var transfer = store.get(item.fileName)?.takeIf { it.item.id == item.id }
            ?: return if (item.status == DownloadStatus.Downloading) {
                item.copy(status = DownloadStatus.Paused, errorMessage = null)
            } else item
        if (transfer.item.status == DownloadStatus.Downloading && Build.VERSION.SDK_INT >= 34 &&
            !hasScheduledJob(transfer.jobId)) {
            // A restored store row does not prove that Android still owns its user-initiated job.
            // Pause and require an explicit resume instead of silently scheduling a new job.
            transfer = pause(item.fileName, transfer.generation) ?: store.get(item.fileName) ?: transfer
        }
        return transfer.item
    }

    fun reschedule(fileName: String) {
        AndroidDownloadSchedulerLifecycleLock.withLock {
            val transfer = store.get(fileName) ?: return@withLock
            if (transfer.item.status != DownloadStatus.Downloading) return@withLock
            val scheduled = if (Build.VERSION.SDK_INT >= 34) {
                try {
                    jobScheduler().schedule(buildJob(transfer)) == JobScheduler.RESULT_SUCCESS
                } catch (error: Exception) {
                    Log.w(TAG, "Could not reschedule download $fileName", error)
                    false
                }
            } else false
            if (!scheduled) pauseLocked(fileName, transfer.generation)
        }
    }

    fun pause(fileName: String) {
        AndroidDownloadSchedulerLifecycleLock.withLock {
            val transfer = store.get(fileName) ?: return@withLock
            pauseLocked(fileName, transfer.generation)
        }
    }

    fun pause(fileName: String, generation: String): AndroidDownloadTransfer? =
        AndroidDownloadSchedulerLifecycleLock.withLock {
            pauseLocked(fileName, generation)
        }

    private fun pauseLocked(fileName: String, generation: String): AndroidDownloadTransfer? {
        val transfer = store.get(fileName)?.takeIf { it.generation == generation } ?: return null
        val paused = store.pauseIfDownloading(fileName, generation)
        if (paused != null) {
            cancelScheduled(transfer)
            DownloadsLiveStatusPlatform.notifyTransfer(paused.item)
            return paused
        }

        // The transfer may have completed or failed while the pause request was waiting
        // for the store lock. Return that terminal state instead of rewinding it.
        return store.get(fileName)?.takeIf { it.generation == generation }
    }

    fun remove(fileName: String) {
        val transfer = AndroidDownloadSchedulerLifecycleLock.withLock {
            val current = store.get(fileName)
            val removed = current?.let { store.remove(fileName, it.generation) }
            removed?.let(::cancelScheduled)
            removed
        }
        transfer?.let { DownloadsLiveStatusPlatform.removeNotification(it.item.id) }
        cleanupScope.launch {
            locks.withLock(fileName) {
                if (store.get(fileName) == null) {
                    File(directory, "$fileName.part").delete()
                    // Wait behind the worker's per-file lock, then remove a final file too:
                    // the worker may have passed its final active check just before cancellation.
                    File(directory, fileName).delete()
                    transfer?.partialDocumentUri?.let(AndroidDownloadExport::delete)
                    DownloadSubtitleStorage(File(directory, fileName).toURI().toString()).remove()
                }
            }
        }
    }

    private fun cancelScheduled(transfer: AndroidDownloadTransfer) {
        // Callers must hold AndroidDownloadSchedulerLifecycleLock across the state change and this cancellation.
        if (Build.VERSION.SDK_INT >= 34) jobScheduler().cancel(transfer.jobId)
        else WorkManager.getInstance(context).cancelUniqueWork(workName(transfer))
    }

    suspend fun execute(
        requestedTransfer: AndroidDownloadTransfer,
        network: Network? = null,
        onProgress: (AndroidDownloadTransfer) -> Unit,
    ): Boolean = locks.withLock(requestedTransfer.item.fileName) {
        // A redelivery can capture the same generation while the prior worker
        // still owns this lock. Its proof/source/length may have changed before
        // that worker settled the partial. Read the actual current record only
        // after acquiring the file lock; an old snapshot cannot admit bytes.
        val transfer = store.get(requestedTransfer.item.fileName)?.takeIf {
            it.generation == requestedTransfer.generation &&
                it.item.status == DownloadStatus.Downloading
        } ?: return@withLock false
        val fileName = transfer.item.fileName
        if (!isActive(transfer)) return@withLock false
        val destination = File(directory, fileName)
        val client = if (network != null) {
            downloadHttpClient.newBuilder()
                .socketFactory(network.socketFactory)
                .dns { network.getAllByName(it).toList() }
                .connectionPool(ConnectionPool())
                .build()
        } else downloadHttpClient
        var subtitlePreparation: Job? = null
        try {
            // Legacy scheduled records have no keyed representation proof. Persist
            // a new key before the first network request, never invent a proof
            // for bytes downloaded under the old record.
            val resumeKey = transfer.resumeKey ?: updateActive(transfer) {
                if (it.resumeKey != null) it else it.copy(
                    resumeKey = DownloadResumeKey.generate(),
                    validatorFingerprint = null,
                )
            }?.takeIf { it.item.status == DownloadStatus.Downloading }?.resumeKey ?: return@withLock false
            val resumeFingerprint = transfer.validatorFingerprint.takeIf { transfer.resumeKey != null }
            val subtitles = CoroutineScope(currentCoroutineContext()).launch {
                try {
                    DownloadSubtitles.prepare(transfer.item, destination.toURI().toString())
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w(TAG, "Subtitle preparation failed for $fileName", error)
                }
            }
            subtitlePreparation = subtitles
            var lastProgressAt = 0L
            var lastReportedProgressBytes = -1L
            var hasReportedProgressReset = false
            val onHeaders: (Long?, String?, String?) -> Unit = { total, validator, fingerprint ->
                val updated = updateActive(transfer) {
                    check(it.resumeKey === resumeKey) { "Download resume key changed" }
                    it.copy(
                        validator = validator,
                        validatorFingerprint = fingerprint,
                        item = it.item.copy(totalBytes = total),
                    )
                }
                if (updated == null || updated.item.status != DownloadStatus.Downloading ||
                    updated.resumeKey !== resumeKey || updated.validator != validator ||
                    updated.validatorFingerprint != fingerprint
                ) throw CancellationException("Download retired before response admission")
            }
            val reportProgress: (Long, Long?) -> Unit = { bytes, total ->
                val now = SystemClock.elapsedRealtime()
                val progressWasReset = bytes < lastReportedProgressBytes ||
                    (!hasReportedProgressReset && bytes < transfer.item.downloadedBytes)
                if (progressWasReset) hasReportedProgressReset = true
                if (
                    progressWasReset ||
                    now - lastProgressAt >= 1_000L ||
                    bytes == total
                ) {
                    lastProgressAt = now
                    lastReportedProgressBytes = bytes
                    updateActive(transfer) {
                        it.copy(
                            retryCount = if (bytes > it.item.downloadedBytes) 0 else it.retryCount,
                            item = it.item.copy(downloadedBytes = bytes, totalBytes = total),
                        )
                    }?.let(onProgress)
                }
            }

            val exportFolder = transfer.exportTreeUri?.let { treeUri ->
                AndroidDownloadExport.writableFolder(treeUri).also {
                    if (it == null) Log.w(TAG, "Download location unavailable, keeping $fileName in app storage")
                }
            }
            val partialDocument = if (exportFolder != null && !destination.isFile) {
                directPartial(transfer, exportFolder)
            } else null
            if (!isActive(transfer)) return@withLock false

            if (partialDocument != null) {
                transferAndroidDownload(
                    item = transfer.item,
                    sink = AndroidDownloadExport.sink(partialDocument),
                    validator = transfer.validator,
                    resumeKey = resumeKey,
                    validatorFingerprint = resumeFingerprint,
                    client = client,
                    onHeaders = onHeaders,
                    onProgress = reportProgress,
                )
                currentCoroutineContext().ensureActive()
                subtitles.join()
                updateActive(transfer) { current ->
                    val finalUri = AndroidDownloadExport.finalizePartial(partialDocument, fileName).toString()
                    runCatching { AndroidDownloadExport.moveSubtitles(destination, finalUri) }
                    val bytes = runCatching { AndroidDownloadExport.sink(finalUri).length() }
                        .getOrDefault(current.item.downloadedBytes)
                    current.copy(
                        partialDocumentUri = null,
                        validator = null,
                        validatorFingerprint = null,
                        resumeKey = null,
                        item = current.item.copy(
                            status = DownloadStatus.Completed,
                            localFileUri = finalUri,
                            downloadedBytes = bytes,
                            totalBytes = bytes,
                            errorMessage = null,
                        ),
                    )
                }
                return@withLock false
            }

            val partialFile = File(directory, "$fileName.part")
            if (!destination.isFile) {
                transferAndroidDownload(
                    item = transfer.item,
                    sink = FileDownloadSink(partialFile),
                    validator = transfer.validator,
                    resumeKey = resumeKey,
                    validatorFingerprint = resumeFingerprint,
                    client = client,
                    onHeaders = onHeaders,
                    onProgress = reportProgress,
                )
            }
            currentCoroutineContext().ensureActive()
            if (!isActive(transfer)) return@withLock false
            subtitles.join()
            if (!destination.isFile && !partialFile.renameTo(destination)) {
                throw IOException("Could not finalize the downloaded file")
            }
            val bytes = destination.length()
            val exportedUri = exportFolder?.let { AndroidDownloadExport.copyInto(it, destination).toString() }
            val completed = updateActive(transfer) { current ->
                if (exportedUri != null) {
                    AndroidDownloadExport.moveSubtitles(destination, exportedUri)
                    destination.delete()
                }
                current.copy(
                    validator = null,
                    validatorFingerprint = null,
                    resumeKey = null,
                    item = current.item.copy(
                    status = DownloadStatus.Completed,
                    localFileUri = exportedUri ?: destination.toURI().toString(),
                    downloadedBytes = bytes,
                    totalBytes = bytes,
                    errorMessage = null,
                ))
            }
            if (exportedUri != null && completed?.item?.localFileUri != exportedUri) {
                AndroidDownloadExport.delete(exportedUri)
            }
            false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: DownloadResumeKeyPersistenceException) {
            currentCoroutineContext().ensureActive()
            store.failResumeKeyPersistence(fileName, transfer.generation)
            false
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            if (!isActive(transfer)) return@withLock false
            val retry = shouldRetryAndroidDownload(error, transfer.retryCount)
            try {
                if (retry) updateActive(transfer) { it.copy(retryCount = it.retryCount + 1) }
                else fail(transfer, error)
                retry
            } catch (_: DownloadResumeKeyPersistenceException) {
                currentCoroutineContext().ensureActive()
                store.failResumeKeyPersistence(fileName, transfer.generation)
                false
            }
        } finally {
            // The subtitle child may be finishing synchronous storage I/O.
            // Keep the per-file lock until it can no longer recreate sidecars
            // after remove() obtains that same lock for cleanup.
            subtitlePreparation?.let { retireDownloadSubtitlePreparation(it) }
            if (network != null) withContext(NonCancellable + Dispatchers.IO) { client.connectionPool.evictAll() }
        }
    }

    private fun directPartial(
        transfer: AndroidDownloadTransfer,
        folder: androidx.documentfile.provider.DocumentFile,
    ): String? {
        val current = store.get(transfer.item.fileName)?.takeIf { it.generation == transfer.generation }
            ?: return null
        if (!current.directWrite) return null
        current.partialDocumentUri?.takeIf(AndroidDownloadExport::exists)?.let { return it }
        if (File(directory, "${transfer.item.fileName}.part").isFile) return null
        val created = AndroidDownloadExport.createPartial(folder, transfer.item.fileName)
        val usable = created?.takeIf(AndroidDownloadExport::probeDirectWrite)
        if (created != null && usable == null) AndroidDownloadExport.delete(created.toString())
        val updated = updateActive(transfer) {
            it.copy(partialDocumentUri = usable?.toString(), directWrite = usable != null)
        }
        if (updated?.partialDocumentUri != usable?.toString()) {
            usable?.let { AndroidDownloadExport.delete(it.toString()) }
            return null
        }
        if (usable == null) Log.i(TAG, "Download location can't be written in place, staging ${transfer.item.fileName}")
        return usable?.toString()
    }

    fun isActive(transfer: AndroidDownloadTransfer): Boolean = store.get(transfer.item.fileName)?.let {
        it.generation == transfer.generation && it.item.status == DownloadStatus.Downloading
    } == true

    fun fail(transfer: AndroidDownloadTransfer, error: Exception) {
        try {
            updateActive(transfer) {
                it.copy(item = it.item.copy(status = DownloadStatus.Failed, errorMessage = projectAndroidDownloadFailure(error)))
            }
        } catch (_: DownloadResumeKeyPersistenceException) {
            store.failResumeKeyPersistence(transfer.item.fileName, transfer.generation)
        }
    }

    fun notifyCurrent(fileName: String) {
        store.get(fileName)?.let { DownloadsLiveStatusPlatform.notifyTransfer(it.item) }
    }

    private fun updateActive(
        transfer: AndroidDownloadTransfer,
        update: (AndroidDownloadTransfer) -> AndroidDownloadTransfer,
    ): AndroidDownloadTransfer? = store.update(transfer.item.fileName, transfer.generation) {
        if (it.item.status == DownloadStatus.Downloading) {
            update(it).let { changed -> changed.copy(item = changed.item.copy(updatedAtEpochMs = System.currentTimeMillis())) }
        } else it
    }

    private fun workName(transfer: AndroidDownloadTransfer) = "nuvio-download-${transfer.jobId}"

    companion object {
        const val FILE_NAME = "download_file_name"
        const val GENERATION = "download_generation"
        const val JOB_NAMESPACE = "nuvio-downloads"
        private const val TAG = "NuvioDownloads"
    }
}

internal fun shouldRetryAndroidDownload(error: Exception, retries: Int): Boolean =
    retries < 4 && when (error) {
        is InvalidDownloadRangeException, is DownloadResumeKeyPersistenceException -> false
        is DownloadHttpException -> error.statusCode == 408 || error.statusCode == 429 || error.statusCode in 500..599
        is IOException -> true
        else -> false
    }
