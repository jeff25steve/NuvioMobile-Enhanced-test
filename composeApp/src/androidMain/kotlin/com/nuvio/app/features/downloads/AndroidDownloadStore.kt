package com.nuvio.app.features.downloads

import android.util.AtomicFile
import android.util.Log
import com.nuvio.app.features.player.SubtitleAddonRequest
import com.nuvio.app.features.servers.ServerStorage
import com.nuvio.app.features.streams.StreamSubtitle
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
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
    val validatorFingerprint: String? = null,
    @Transient val resumeKey: DownloadResumeKey? = null,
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

@Serializable
private data class PersistedDownloadSourceData(
    val sourceUrl: String = "",
    val sourceHeaders: Map<String, String> = emptyMap(),
    val sourceResponseHeaders: Map<String, String> = emptyMap(),
    val sourceSubtitles: List<StreamSubtitle> = emptyList(),
    val subtitleRequests: List<SubtitleAddonRequest> = emptyList(),
    val resumeKey: String? = null,
) {
    val isEmpty: Boolean
        get() = sourceUrl.isBlank() && sourceHeaders.isEmpty() &&
            sourceResponseHeaders.isEmpty() && sourceSubtitles.isEmpty() && subtitleRequests.isEmpty() &&
            resumeKey == null

    override fun toString(): String = "PersistedDownloadSourceData(redacted)"
}

/** Keyed resume cannot start unless its secret survives the encrypted source write. */
internal class DownloadResumeKeyPersistenceException : IOException("Unable to persist download resume key")

internal class AndroidDownloadStore(
    private val directory: File,
    private val readResumeKeyProof: (String) -> String? = ServerStorage::read,
) {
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
            validatorFingerprint = previous?.validatorFingerprint?.takeIf { previous?.resumeKey != null },
            resumeKey = previous?.resumeKey ?: DownloadResumeKey.generate(),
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
        transform(current).withSafeFailureMessage().also { updated ->
            require(updated.generation == current.generation) {
                "A download update cannot replace its transfer generation"
            }
            require(updated.item.fileName == current.item.fileName) {
                "A download update cannot change its persisted file identity"
            }
            save(updated)
        }
    }

    // The failed encrypted write/readback cannot safely be retried by saving the
    // same source while reporting failure. Retire only this active generation,
    // clear the proof and leave the encrypted sidecar untouched.
    fun failResumeKeyPersistence(fileName: String, generation: String): AndroidDownloadTransfer? =
        synchronized(lock) {
            val current = get(fileName)?.takeIf {
                it.generation == generation && it.item.status == DownloadStatus.Downloading
            } ?: return@synchronized null
            val failed = current.copy(
                validator = null,
                validatorFingerprint = null,
                resumeKey = null,
                item = current.item.copy(
                    status = DownloadStatus.Failed,
                    errorMessage = DownloadFailureKind.Storage.message,
                    updatedAtEpochMs = System.currentTimeMillis(),
                ),
            )
            try {
                writeTransferRecord(
                    recordFile(fileName),
                    failed.copy(item = failed.item.copy(subtitleRequests = emptyList())),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Storage may also be unavailable for the ordinary record.
                // Publish the terminal error in memory; no bytes are admitted.
                // A later restore of the old record must re-admit its proof.
                Log.w("NuvioDownloads", "Unable to persist failed download state")
            }
            stateFlow.value = stateFlow.value + (fileName to failed)
            failed
        }

    fun remove(fileName: String, generation: String): AndroidDownloadTransfer? = synchronized(lock) {
        val current = get(fileName)?.takeIf { it.generation == generation } ?: return@synchronized null
        ServerStorage.write(sourceStorageKey(fileName), null)
        AtomicFile(recordFile(fileName)).delete()
        stateFlow.value = stateFlow.value - fileName
        current
    }

    private fun save(transfer: AndroidDownloadTransfer) {
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create download state directory" }
        require(transfer.validatorFingerprint == null ||
            (transfer.resumeKey != null && transfer.validator != null &&
                isDownloadRepresentationFingerprint(transfer.validatorFingerprint))) {
            "Invalid download representation proof"
        }
        val sourcePayload = PersistedDownloadSourceData(
            sourceUrl = transfer.item.sourceUrl,
            sourceHeaders = transfer.item.sourceHeaders,
            sourceResponseHeaders = transfer.item.sourceResponseHeaders,
            sourceSubtitles = transfer.item.sourceSubtitles,
            subtitleRequests = transfer.item.subtitleRequests,
            resumeKey = transfer.resumeKey?.encodeForEncryptedStorage(),
        )
        val sourceJson = sourcePayload.takeUnless { it.isEmpty }?.let { json.encodeToString(it) }
        val storageKey = sourceStorageKey(transfer.item.fileName)
        if (sourcePayload.resumeKey == null) {
            if (ServerStorage.read(storageKey) != sourceJson) ServerStorage.write(storageKey, sourceJson)
        } else {
            // The keyed proof must never be published before its secret can be
            // recovered. Neither provider exceptions nor raw source data may
            // escape this new key-admission failure path.
            try {
                if (ServerStorage.read(storageKey) != sourceJson) {
                    ServerStorage.write(storageKey, sourceJson)
                    if (readResumeKeyProof(storageKey) != sourceJson) {
                        throw DownloadResumeKeyPersistenceException()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                throw DownloadResumeKeyPersistenceException()
            }
        }

        // These fields are @Transient on DownloadItem by design. Credentials, signed URLs and
        // subtitle headers live separately in the AES-GCM / Android Keystore-backed store.
        // Subtitle addon request URLs can contain user-specific query credentials. Keep them
        // in the encrypted sidecar just like source URLs and headers, never in the AtomicFile JSON.
        writeTransferRecord(
            recordFile(transfer.item.fileName),
            transfer.copy(item = transfer.item.copy(subtitleRequests = emptyList())),
        )
        stateFlow.value = stateFlow.value + (transfer.item.fileName to transfer)
    }

    private fun writeTransferRecord(path: File, transfer: AndroidDownloadTransfer) {
        val file = AtomicFile(path)
        val output = file.startWrite()
        try {
            output.write(json.encodeToString(transfer).toByteArray())
            file.finishWrite(output)
        } catch (error: Throwable) {
            file.failWrite(output)
            throw error
        }
    }

    private fun load(): Map<String, AndroidDownloadTransfer> = directory.listFiles().orEmpty()
        .filter { it.name.endsWith(".json") || it.name.endsWith(".json.bak") }
        .map { File(it.path.removeSuffix(".bak")) }
        .distinct()
        .mapNotNull { file ->
            runCatching {
                val rawTransfer = json.decodeFromString<AndroidDownloadTransfer>(
                    AtomicFile(file).readFully().decodeToString(),
                )
                val transfer = rawTransfer.withSafeFailureMessage()
                val storageKey = sourceStorageKey(transfer.item.fileName)
                val storedPayload = runCatching { ServerStorage.read(storageKey) }
                    .getOrNull()
                    ?.let { runCatching { json.decodeFromString<PersistedDownloadSourceData>(it) }.getOrNull() }
                // Migrate subtitle addon URLs from pre-sidecar records into encrypted storage.
                val legacyPayload = if (storedPayload == null && transfer.item.subtitleRequests.isNotEmpty()) {
                    PersistedDownloadSourceData(subtitleRequests = transfer.item.subtitleRequests)
                } else {
                    null
                }
                val payload = storedPayload ?: legacyPayload
                val resumeKey = DownloadResumeKey.fromEncryptedStorage(payload?.resumeKey)
                val restoredProof = transfer.validatorFingerprint?.takeIf {
                    resumeKey != null && transfer.validator != null && isDownloadRepresentationFingerprint(it)
                }
                val restored = transfer.copy(
                    validatorFingerprint = restoredProof,
                    resumeKey = resumeKey,
                    item = payload?.let {
                        transfer.item.copy(
                            sourceUrl = it.sourceUrl,
                            sourceHeaders = it.sourceHeaders,
                            sourceResponseHeaders = it.sourceResponseHeaders,
                            sourceSubtitles = it.sourceSubtitles,
                            subtitleRequests = it.subtitleRequests,
                        )
                    } ?: transfer.item,
                )
                if (transfer.item.subtitleRequests.isNotEmpty() || transfer !== rawTransfer) {
                    runCatching {
                        if (storedPayload == null && legacyPayload != null) {
                            ServerStorage.write(storageKey, json.encodeToString(legacyPayload))
                        }
                        writeTransferRecord(
                            file,
                            restored.copy(item = restored.item.copy(subtitleRequests = emptyList())),
                        )
                    }
                }
                // Older versions lost transient source data when serializing active transfers.
                // Never redeliver such a record to a worker with an empty source URL.
                if (restored.item.status == DownloadStatus.Downloading && restored.item.sourceUrl.isBlank()) {
                    restored.copy(item = restored.item.copy(
                        status = DownloadStatus.Paused,
                        errorMessage = "Download source unavailable. Resume to retry.",
                    ))
                } else restored
            }.getOrNull()
        }.associateBy { it.item.fileName }

    private fun AndroidDownloadTransfer.withSafeFailureMessage(): AndroidDownloadTransfer {
        val safe = safeDownloadFailureMessage(item.errorMessage)
        return if (safe == item.errorMessage) this else copy(item = item.copy(errorMessage = safe))
    }

    private fun sourceStorageKey(fileName: String): String =
        "android_download_source_v1:${sha256(directory.absolutePath + "\u0000" + fileName)}"

    private fun recordFile(fileName: String): File = File(directory, "${sha256(fileName)}.json")

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
