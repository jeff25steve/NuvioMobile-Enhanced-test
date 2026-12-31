package com.nuvio.app.features.downloads

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.takeWhile
import java.io.File
import java.net.URI

internal actual object DownloadsPlatformDownloader {
    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var downloadScheduler: AndroidDownloadScheduler? = null

    private val observerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun initialize(context: Context) {
        val applicationContext = context.applicationContext
        appContext = applicationContext
        AndroidDownloadExport.initialize(applicationContext)
    }

    actual suspend fun prepareForStartup() {
        val context = appContext ?: return
        withContext(Dispatchers.IO) {
            scheduler(context)
        }
    }

    actual suspend fun preloadTransferStore() {
        val context = appContext ?: return
        withContext(Dispatchers.IO) {
            scheduler(context).store.transfers.value
        }
    }

    @Synchronized
    internal fun scheduler(context: Context): AndroidDownloadScheduler {
        val applicationContext = context.applicationContext
        appContext = applicationContext
        return downloadScheduler
            ?: AndroidDownloadScheduler(applicationContext).also { downloadScheduler = it }
    }

    internal fun managedTransfers(): List<AndroidDownloadTransfer> =
        downloadScheduler?.store?.transfers?.value?.values?.toList().orEmpty()

    actual fun restoreItem(item: DownloadItem): DownloadItem = downloadScheduler?.restore(item)
        ?: if (item.status == DownloadStatus.Downloading) item.copy(status = DownloadStatus.Paused) else item

    actual fun pauseRestoredItem(item: DownloadItem) {
        val context = appContext ?: return
        scheduler(context).pause(item.fileName)
    }

    actual fun clearUnfinishedTransfers() {
        val context = appContext ?: return
        val activeScheduler = scheduler(context)
        managedTransfers()
            .filter { it.item.status != DownloadStatus.Completed }
            .forEach { transfer -> activeScheduler.remove(transfer.item.fileName) }
    }

    actual fun start(
        request: DownloadPlatformRequest,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        onSuccess: (localFileUri: String, totalBytes: Long?) -> Unit,
        onFailure: (message: String) -> Unit,
        onPaused: () -> Unit,
        onQueued: () -> Unit,
    ): DownloadsTaskHandle {
        val scheduler = checkNotNull(downloadScheduler) { "Downloads are not initialized" }
        var failedStart: Job? = null
        val transfer = scheduler.enqueueOrReportFailure(request.item) { message ->
            // Use the ordinary asynchronous callback boundary. A synchronous
            // queue failure could recursively start every other queued item.
            failedStart = observerScope.launch { onFailure(message) }
        } ?: return object : DownloadsTaskHandle {
            override fun cancel() { failedStart?.cancel() }
        }
        val observer = observerScope.launch {
            scheduler.store.transfers.map { it[request.destinationFileName] }
                .distinctUntilChanged()
                .takeWhile { current ->
                    if (current == null || current.generation != transfer.generation) return@takeWhile false
                    val item = current.item
                    when (item.status) {
                        DownloadStatus.Queued -> onQueued()
                        DownloadStatus.Downloading -> onProgress(item.downloadedBytes, item.totalBytes)
                        DownloadStatus.Completed -> onSuccess(checkNotNull(item.localFileUri), item.totalBytes)
                        DownloadStatus.Failed -> onFailure(downloadFailureForCallback(item.errorMessage))
                        DownloadStatus.Paused -> onPaused()
                    }
                    item.status == DownloadStatus.Queued || item.status == DownloadStatus.Downloading
                }.collect()
        }
        return object : DownloadsTaskHandle {
            override fun cancel() {
                observer.cancel()
                val current = scheduler.pause(request.destinationFileName, transfer.generation) ?: return
                when (current.item.status) {
                    DownloadStatus.Queued -> onQueued()
                    DownloadStatus.Downloading -> Unit
                    DownloadStatus.Paused -> onPaused()
                    DownloadStatus.Completed -> {
                        val localFileUri = current.item.localFileUri?.takeIf { it.isNotBlank() }
                        if (localFileUri != null) {
                            onSuccess(localFileUri, current.item.totalBytes)
                        } else {
                            onFailure(downloadFailureForCallback(current.item.errorMessage))
                        }
                    }
                    DownloadStatus.Failed -> onFailure(downloadFailureForCallback(current.item.errorMessage))
                }
            }
        }
    }

    actual fun removeFile(localFileUri: String?): Boolean {
        if (localFileUri.isNullOrBlank()) return false
        if (AndroidDownloadExport.isContentUri(localFileUri)) {
            DownloadSubtitleStorage(localFileUri).remove()
            return AndroidDownloadExport.delete(localFileUri)
        }
        val file = localFileUri.toLocalFileOrNull() ?: return false
        return runCatching { file.delete() }.getOrDefault(false)
    }

    @Suppress("UNUSED_PARAMETER")
    actual fun removePartialFile(downloadId: String, destinationFileName: String): Boolean {
        val scheduler = downloadScheduler ?: return false
        scheduler.remove(destinationFileName)
        return true
    }

    actual fun resolveLocalFileUri(localFileUri: String?, destinationFileName: String): String? {
        if (localFileUri != null && AndroidDownloadExport.isContentUri(localFileUri)) {
            if (appContext != null && AndroidDownloadExport.exists(localFileUri)) return localFileUri
        }
        localFileUri
            ?.toLocalFileOrNull()
            ?.takeIf { it.exists() }
            ?.let { return it.toURI().toString() }

        val context = appContext ?: return null
        val fileName = destinationFileName.trim().takeIf { it.isNotBlank() }
            ?: localFileUri
                ?.toLocalFileOrNull()
                ?.name
                ?.takeIf { it.isNotBlank() }
            ?: return null
        val downloadsDir = File(context.filesDir, "downloads")
        val localFile = File(downloadsDir, fileName)
        return localFile.takeIf { it.exists() }?.toURI()?.toString()
    }

    actual fun openDownloadsDirectory(): Boolean {
        val context = appContext ?: return false
        val treeUri = DownloadsSettingsRepository.run {
            ensureLoaded()
            downloadLocationUri.value
        }
        val customUri = treeUri
            ?.takeIf { AndroidDownloadExport.writableFolder(it) != null }
            ?.let(AndroidDownloadExport::treeDocumentUri)
        val downloadsDir = File(context.filesDir, "downloads").apply { mkdirs() }
        val uri = customUri ?: runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                downloadsDir,
            )
        }.getOrNull() ?: return false

        val intents = listOf(
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "resource/folder")
            },
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "vnd.android.document/directory")
            },
            Intent(Intent.ACTION_VIEW).apply {
                data = uri
            },
        )

        return intents.any { intent ->
            intent.addCategory(Intent.CATEGORY_DEFAULT)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.addFlags(Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)

            runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
    }
}

private fun String.toLocalFileOrNull(): File? {
    return runCatching {
        if (startsWith("file:")) {
            File(URI(this))
        } else {
            File(this)
        }
    }.getOrNull()
}
