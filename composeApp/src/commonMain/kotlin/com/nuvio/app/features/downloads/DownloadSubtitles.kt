package com.nuvio.app.features.downloads

import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.player.PlayerSubtitleCueParser
import com.nuvio.app.features.player.loadAddonSubtitles
import com.nuvio.app.features.streams.StreamSubtitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement

internal object DownloadSubtitles {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun prepare(item: DownloadItem, localVideoUri: String): Unit = withContext(Dispatchers.Default) {
        val storage = DownloadSubtitleStorage(localVideoUri)
        val manifest = readManifest(storage)
        val saved = manifest.tracks.filter { storage.localFileUri(it.fileName) != null }.toMutableList()
        if (manifest.complete && saved.size == manifest.tracks.size) return@withContext
        var nextFileIndex = (saved.maxOfOrNull { it.fileName.substringBefore('.').toIntOrNull() ?: -1 } ?: -1) + 1
        val addonSubtitles = loadAddonSubtitles(item.subtitleRequests).map {
            StreamSubtitle(url = it.url, language = it.language, name = it.display)
        }
        val savedIdentities = saved.mapNotNull { it.sourceIdentity }.toHashSet()
        val pending = (item.sourceSubtitles + addonSubtitles)
            .distinctBy { it.url }
            .mapNotNull { subtitle ->
                if (!subtitle.url.startsWith("https://", true) && !subtitle.url.startsWith("http://", true)) {
                    return@mapNotNull null
                }
                val identity = downloadSubtitleSourceIdentity(subtitle.url)
                if (identity in savedIdentities) null else subtitle to identity
            }
        for (batch in pending.chunked(4)) {
            val fetched = coroutineScope {
                batch.map { (subtitle, identity) ->
                    async {
                        val body = try {
                            withTimeoutOrNull(15_000L) {
                                httpGetTextWithHeaders(subtitle.url, subtitle.headers.orEmpty())
                            }?.takeIf { it.isNotBlank() && PlayerSubtitleCueParser.parse(it, subtitle.url).isNotEmpty() }
                        } catch (error: Exception) {
                            if (error is CancellationException) throw error
                            null
                        }
                        Triple(subtitle, identity, body)
                    }
                }.awaitAll()
            }
            for ((subtitle, identity, body) in fetched) {
                currentCoroutineContext().ensureActive()
                if (body == null) continue
                val extension = PlayerSubtitleCueParser.fileExtension(body, subtitle.url)
                val fileName = "${nextFileIndex++}.$extension"
                try {
                    storage.write(fileName, body)
                    saved += DownloadedSubtitle(identity, fileName, subtitle.language, subtitle.name)
                    writeManifest(storage, SubtitleManifest(tracks = saved.toList()))
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                }
            }
        }
        currentCoroutineContext().ensureActive()
        runCatching {
            writeManifest(storage, SubtitleManifest(complete = true, tracks = saved))
        }
        Unit
    }

    fun localSubtitles(localVideoUri: String): List<StreamSubtitle> {
        if (!localVideoUri.startsWith("file:")) {
            // Exported Android videos retain their existing playback behavior;
            // still scrub an old private subtitle manifest if that row is opened.
            scrubExportedDownloadSubtitleManifest(localVideoUri)
            return emptyList()
        }
        return localSubtitles(DownloadSubtitleStorage(localVideoUri))
    }

    /**
     * Exported sidecars are private app files, not general content-provider
     * subtitles. Only the exact admitted current completed download can opt in.
     * Keep the existing file and external-player behavior unchanged.
     */
    fun localSubtitlesForPlayback(
        item: DownloadItem,
        localUri: String,
        allowExported: Boolean,
        currentItem: () -> DownloadItem?,
    ): List<StreamSubtitle> {
        if (localUri.startsWith("file:") || !allowExported) return localSubtitles(localUri)
        if (!localUri.startsWith("content://", ignoreCase = true) ||
            item.status != DownloadStatus.Completed || item.localFileUri != localUri ||
            currentItem() !== item
        ) return emptyList()
        val subtitles = readExportedDownloadSubtitles(localUri)
        return if (currentItem() === item) subtitles else emptyList()
    }

    internal fun localSubtitles(storage: DownloadSubtitleStorage): List<StreamSubtitle> =
        readManifest(storage).tracks.mapNotNull { track ->
            val uri = storage.localFileUri(track.fileName) ?: return@mapNotNull null
            StreamSubtitle(url = uri, language = track.language, name = track.name)
        }

    private fun writeManifest(storage: DownloadSubtitleStorage, manifest: SubtitleManifest) {
        val encoded = json.encodeToString(manifest)
        DownloadSubtitleManifestIo.withDirectory(storage.directoryIdentity) { storage.write("manifest.json", encoded) }
    }

    /** A moved legacy manifest can be scrubbed without opening or fetching subtitles. */
    internal fun scrubLegacyManifest(storage: DownloadSubtitleStorage) {
        readAdmittedManifest(storage)
    }

    private fun readAdmittedManifest(storage: DownloadSubtitleStorage): DownloadSubtitleManifestAdmission? {
        val raw = runCatching {
            DownloadSubtitleManifestIo.withDirectory(storage.directoryIdentity) { storage.read("manifest.json") }
        }.getOrNull() ?: return null
        val admitted = runCatching { admitDownloadSubtitleManifest(raw) }.getOrNull() ?: return null
        // Rewrite only an actually changed legacy record. Failure to rewrite
        // does not prevent already-downloaded local subtitles from playing.
        admitted.rewritten?.let { clean ->
            runCatching {
                DownloadSubtitleManifestIo.rewriteIfCurrent(
                    directory = storage.directoryIdentity,
                    expected = raw,
                    replacement = clean,
                    read = { storage.read("manifest.json") },
                    write = { storage.write("manifest.json", it) },
                )
            }
        }
        return admitted
    }

    private fun readManifest(storage: DownloadSubtitleStorage): SubtitleManifest {
        val admitted = readAdmittedManifest(storage) ?: return SubtitleManifest()
        return runCatching { json.decodeFromJsonElement<SubtitleManifest>(admitted.root) }
            .getOrNull() ?: SubtitleManifest()
    }
}

@Serializable
private data class SubtitleManifest(
    val complete: Boolean = false,
    val tracks: List<DownloadedSubtitle> = emptyList(),
)

@Serializable
private data class DownloadedSubtitle(
    val sourceIdentity: String? = null,
    val fileName: String,
    val language: String,
    val name: String? = null,
)

internal expect class DownloadSubtitleStorage(localVideoUri: String) {
    val directoryIdentity: String
    fun read(fileName: String): String?
    fun write(fileName: String, text: String)
    fun localFileUri(fileName: String): String?
    fun remove()
}

/** Only Android's existing private content-URI subtitle storage supports this migration. */
internal expect fun scrubExportedDownloadSubtitleManifest(localVideoUri: String)

/** Android-only lookup of app-private sidecars for an admitted exact exported URI. */
internal expect fun readExportedDownloadSubtitles(localVideoUri: String): List<StreamSubtitle>
