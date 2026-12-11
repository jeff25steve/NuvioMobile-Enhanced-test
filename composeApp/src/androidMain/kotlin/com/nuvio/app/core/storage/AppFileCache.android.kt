package com.nuvio.app.core.storage

import android.content.Context
import java.io.File

internal actual object AppFileCache {
    private const val directoryName = "nuvio_file_cache"

    @Volatile
    private var root: File? = null

    fun initialize(context: Context) {
        root = context.cacheDir.resolve(directoryName)
    }

    actual fun read(path: String): String? =
        resolveContained(path)
            ?.takeIf { it.isFile && it.length() > 0L }
            ?.let { runCatching { it.readText() }.getOrNull() }

    actual fun write(path: String, payload: String) {
        val target = resolveContained(path) ?: return
        val directory = target.parentFile ?: return
        if (!directory.exists() && !directory.mkdirs()) return

        // Re-resolve after creating parent directories so a pre-existing symlink cannot
        // redirect the write outside the app-owned cache root.
        val safeTarget = resolveContained(path) ?: return
        val safeDirectory = safeTarget.parentFile?.takeIf(File::isDirectory) ?: return
        val temporary = runCatching { File.createTempFile("nuvio-", ".tmp", safeDirectory) }
            .getOrNull() ?: return

        try {
            temporary.writeText(payload)
            if (!temporary.renameTo(safeTarget)) {
                temporary.copyTo(safeTarget, overwrite = true)
            }
        } finally {
            temporary.delete()
        }
    }

    private fun resolveContained(path: String): File? = runCatching {
        if (path.isBlank() || File(path).isAbsolute || '\\' in path) return null
        val segments = path.split('/')
        if (segments.any { it.isBlank() || it == "." || it == ".." }) return null

        val cacheRoot = root?.canonicalFile ?: return null
        val target = File(cacheRoot, path).canonicalFile
        if (!target.path.startsWith(cacheRoot.path + File.separator)) return null
        target
    }.getOrNull()
}
