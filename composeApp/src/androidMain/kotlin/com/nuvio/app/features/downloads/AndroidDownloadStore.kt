package com.nuvio.app.features.downloads

import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class AndroidDownloadTransfer(
    val item: DownloadItem,
    val jobId: Int,
    val generation: String,
    val validator: String? = null,
    val retryCount: Int = 0,
    val exportTreeUri: String? = null,
    val partialDocumentUri: String? = null,
    val directWrite: Boolean = true,
)

/**
 * Returns the lowest unused positive identifier for a persisted download job.
 *
 * Uses a Long cursor so even a store containing Int.MAX_VALUE cannot wrap the allocator.
 */
internal fun nextAvailableDownloadJobId(usedJobIds: Collection<Int>): Int {
    val used = usedJobIds.asSequence()
        .filter { it > 0 }
        .toHashSet()
    var candidate = 1L
    while (candidate <= Int.MAX_VALUE && candidate.toInt() in used) {
        candidate++
    }
    check(candidate <= Int.MAX_VALUE) { "No positive download job IDs remain" }
    return candidate.toInt()
}

internal class AndroidDownloadStore(private val directory: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()
    private val state = lazy(LazyThreadSafetyMode.SYNCHRONIZED) { MutableStateFlow(load()) }
    private val stateFlow get() = state.value
    internal val isLoaded: Boolean get() = state.isInitialized()
    val transfers get() = stateFlow.asStateFlow()

    fun get(fileName: String): AndroidDownloadTransfer? = stateFlow.value[fileName]

    fun begin(item: DownloadItem, exportTreeUri: String? = null): AndroidDownloadTransfer = synchronized(lock) {
        val previous = get(item.fileName)?.takeIf { it.item.id == item.id }
        if (previous?.item?.status == DownloadStatus.Downloading) return@synchronized previous
        val transfer = AndroidDownloadTransfer(
            item = item.copy(status = DownloadStatus.Downloading, errorMessage = null, localFileUri = null),
            jobId = previous?.jobId ?: nextAvailableDownloadJobId(stateFlow.value.values.map { it.jobId }),
            generation = UUID.randomUUID().toString(),
            validator = previous?.validator,
            exportTreeUri = exportTreeUri,
            partialDocumentUri = previous?.takeIf { it.exportTreeUri == exportTreeUri }?.partialDocumentUri,
            directWrite = previous?.takeIf { it.exportTreeUri == exportTreeUri }?.directWrite ?: true,
        )
        save(transfer)
        transfer
    }

    fun pauseIfDownloading(fileName: String, generation: String): AndroidDownloadTransfer? =
        synchronized(lock) {
            val current = get(fileName)?.takeIf { it.generation == generation }
                ?: return@synchronized null
            if (current.item.status != DownloadStatus.Downloading) return@synchronized null

            current.copy(
                item = current.item.copy(status = DownloadStatus.Paused, errorMessage = null),
            ).also(::save)
        }

    fun update(
        fileName: String,
        generation: String,
        transform: (AndroidDownloadTransfer) -> AndroidDownloadTransfer,
    ): AndroidDownloadTransfer? = synchronized(lock) {
        val current = get(fileName)?.takeIf { it.generation == generation } ?: return@synchronized null
        transform(current).also { updated ->
            require(updated.generation == current.generation) {
                "A download update cannot replace its transfer generation"
            }
            require(updated.item.fileName == current.item.fileName) {
                "A download update cannot change its persisted file identity"
            }
            save(updated)
        }
    }

    fun remove(fileName: String, generation: String): AndroidDownloadTransfer? = synchronized(lock) {
        val current = get(fileName)?.takeIf { it.generation == generation } ?: return@synchronized null
        AtomicFile(recordFile(fileName)).delete()
        stateFlow.value = stateFlow.value - fileName
        current
    }

    private fun save(transfer: AndroidDownloadTransfer) {
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create download state directory" }
        val file = AtomicFile(recordFile(transfer.item.fileName))
        val output = file.startWrite()
        try {
            output.write(json.encodeToString(transfer).toByteArray())
            file.finishWrite(output)
        } catch (error: Throwable) {
            file.failWrite(output)
            throw error
        }
        stateFlow.value = stateFlow.value + (transfer.item.fileName to transfer)
    }

    private fun load(): Map<String, AndroidDownloadTransfer> = directory.listFiles().orEmpty()
        .filter { it.name.endsWith(".json") || it.name.endsWith(".json.bak") }
        .map { File(it.path.removeSuffix(".bak")) }
        .distinct()
        .mapNotNull { file ->
            runCatching {
                json.decodeFromString<AndroidDownloadTransfer>(AtomicFile(file).readFully().decodeToString())
            }.getOrNull()
        }.associateBy { it.item.fileName }

    private fun recordFile(fileName: String): File {
        val key = MessageDigest.getInstance("SHA-256").digest(fileName.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(directory, "$key.json")
    }
}
