package com.nuvio.app.features.downloads

import android.net.Uri
import android.util.AtomicFile
import com.nuvio.app.features.streams.StreamSubtitle
import java.io.File
import java.net.URI

internal actual class DownloadSubtitleStorage actual constructor(localVideoUri: String) {
    private val directory = if (AndroidDownloadExport.isContentUri(localVideoUri)) {
        AndroidDownloadExport.subtitleDirectory(localVideoUri)
    } else {
        File(File(URI(localVideoUri)).path + ".subtitles")
    }

    actual val directoryIdentity: String get() = directory.absoluteFile.normalize().path

    actual fun read(fileName: String): String? =
        runCatching { AtomicFile(file(fileName)).readFully().decodeToString() }.getOrNull()

    actual fun write(fileName: String, text: String) {
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create subtitle directory" }
        val file = AtomicFile(file(fileName))
        val output = file.startWrite()
        try {
            output.write(text.toByteArray(Charsets.UTF_8))
            file.finishWrite(output)
        } catch (error: Throwable) {
            file.failWrite(output)
            throw error
        }
    }

    actual fun localFileUri(fileName: String): String? =
        file(fileName).takeIf { it.isFile }?.toURI()?.toString()

    actual fun remove() {
        DownloadSubtitleManifestIo.withDirectory(directoryIdentity) { directory.deleteRecursively() }
    }

    private fun file(fileName: String): File {
        require(fileName.isNotBlank() && File(fileName).name == fileName && fileName != "." && fileName != "..")
        return File(directory, fileName)
    }
}

internal actual fun scrubExportedDownloadSubtitleManifest(localVideoUri: String) {
    if (AndroidDownloadExport.isContentUri(localVideoUri)) {
        runCatching { DownloadSubtitles.scrubLegacyManifest(DownloadSubtitleStorage(localVideoUri)) }
    }
}

internal actual fun readExportedDownloadSubtitles(localVideoUri: String): List<StreamSubtitle> {
    if (!localVideoUri.startsWith("content://", ignoreCase = true) ||
        Uri.parse(localVideoUri).authority.isNullOrBlank()
    ) return emptyList()
    // DownloadSubtitleStorage hashes the exact content URI and reads only
    // app-private files. No provider open, permission grant, or remote request.
    return runCatching {
        DownloadSubtitles.localSubtitles(DownloadSubtitleStorage(localVideoUri))
    }.getOrDefault(emptyList())
}
