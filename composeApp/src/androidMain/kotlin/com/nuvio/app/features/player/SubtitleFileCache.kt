package com.nuvio.app.features.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import com.nuvio.app.core.diagnostics.SentryNetworkBreadcrumbInterceptor
import com.nuvio.app.core.network.SharedOkHttpClient
import com.nuvio.app.features.streams.redactedForLogs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest

/**
 * Downloads subtitle files from remote URLs to local cache and provides
 * content:// URIs via FileProvider so external players can read them.
 */
object SubtitleFileCache {
    private const val TAG = "SubtitleFileCache"
    private const val SUBTITLE_CACHE_DIR = "subtitles"
    internal const val MAX_SUBTITLE_FILE_BYTES = 20L * 1024L * 1024L

    fun isSubtitleContentLengthAllowed(contentLengthBytes: Long, maxBytes: Long): Boolean {
        require(maxBytes > 0L)
        return contentLengthBytes < 0L || contentLengthBytes <= maxBytes
    }

    fun copySubtitleStream(input: InputStream, output: OutputStream, maxBytes: Long): Long {
        require(maxBytes > 0L)
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var totalBytes = 0L
        while (true) {
            val bytesRead = input.read(buffer)
            if (bytesRead < 0) return totalBytes
            if (bytesRead == 0) continue
            if (bytesRead.toLong() > maxBytes - totalBytes) {
                throw IOException("Subtitle file exceeds the $maxBytes byte cache limit")
            }
            output.write(buffer, 0, bytesRead)
            totalBytes += bytesRead
        }
    }

    private var appContext: Context? = null
    private val okHttpClient: OkHttpClient by lazy {
        createSubtitleCacheHttpClient(SharedOkHttpClient.base)
    }

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    private val cacheDir: File?
        get() = appContext?.let { File(it.cacheDir, SUBTITLE_CACHE_DIR).also { dir -> dir.mkdirs() } }

    /**
     * Downloads subtitle files and returns updated [SubtitleInput] list with
     * content:// URIs instead of HTTP URLs.
     *
     * Subtitles that fail to download are silently skipped (not included in result).
     * Returns null if no subtitles could be downloaded.
     */
    internal suspend fun <T> cacheSubtitleOrSkip(
        onFailure: (Exception) -> Unit,
        block: suspend () -> T,
    ): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        onFailure(error)
        null
    }

    suspend fun cacheSubtitles(subtitles: List<SubtitleInput>): List<SubtitleInput>? {
        if (subtitles.isEmpty()) return null
        val context = appContext ?: return null

        // Keep caller-owned file:// sources intact while pruning stale cache entries.
        // A source may itself live in this directory; deleting it first makes the
        // subsequent local-file copy fail before the external player can be launched.
        clearCache(localSubtitleSourceFiles(subtitles))

        val cached = subtitles.mapNotNull { input ->
            val localUri = cacheSubtitleOrSkip(
                onFailure = { error -> Log.w(TAG, "Error caching subtitle: ${input.name}", error) },
            ) {
                downloadToCache(context, input)
            }
            if (localUri != null) {
                input.copy(url = localUri.toString())
            } else {
                Log.w(TAG, "Failed to download subtitle: ${input.name}")
                null
            }
        }

        return cached.ifEmpty { null }
    }

    /**
     * Downloads a single subtitle file and returns a content:// URI.
     */
    private suspend fun downloadToCache(context: Context, input: SubtitleInput): Uri? =
        withContext(Dispatchers.IO) {
            val dir = cacheDir ?: return@withContext null
            val extension = guessExtension(input.url)
            // Providers commonly reuse generic names such as "English.srt". Include a
            // non-reversible source fingerprint so distinct tracks cannot overwrite each other.
            val filename = subtitleCacheFileName(input.lang, input.name, input.url, extension)
            val file = File(dir, filename)

            try {
                if (input.url.startsWith("file:")) {
                    val sourceFile = File(URI(input.url))
                    if (!isSubtitleContentLengthAllowed(sourceFile.length(), MAX_SUBTITLE_FILE_BYTES)) {
                        Log.w(TAG, "Skipping oversized local subtitle file: ${input.name}")
                        return@withContext null
                    }
                    sourceFile.inputStream().use { inputStream ->
                        file.outputStream().use { outputStream ->
                            copySubtitleStream(inputStream, outputStream, MAX_SUBTITLE_FILE_BYTES)
                        }
                    }
                    return@withContext FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                }
                val request = Request.Builder().url(input.url).build()
                val call = okHttpClient.newCall(request)
                val downloaded = cancellableSubtitleCacheRead(cancelRead = call::cancel) {
                    call.execute().use { response ->
                        if (!response.isSuccessful) {
                            Log.w(TAG, "HTTP ${response.code} downloading subtitle: ${input.url.redactedForLogs()}")
                            return@use false
                        }

                        val body = response.body ?: return@use false
                        if (!isSubtitleContentLengthAllowed(body.contentLength(), MAX_SUBTITLE_FILE_BYTES)) {
                            Log.w(TAG, "Skipping oversized subtitle response: ${input.url.redactedForLogs()}")
                            return@use false
                        }
                        file.outputStream().use { output ->
                            body.byteStream().use { inputStream ->
                                copySubtitleStream(inputStream, output, MAX_SUBTITLE_FILE_BYTES)
                            }
                        }
                        true
                    }
                }
                if (!downloaded) return@withContext null

                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            } catch (cancelled: CancellationException) {
                file.delete()
                throw cancelled
            } catch (e: Exception) {
                Log.w(TAG, "Failed to cache subtitle: ${input.url.redactedForLogs()}", e)
                file.delete()
                null
            }
        }

    /** Removes cached subtitle files without deleting any local sources being imported. */
    fun clearCache() = clearCache(emptySet())

    private fun clearCache(preservedFiles: Set<File>) {
        try {
            val files = cacheDir?.listFiles()?.toList().orEmpty()
            filesToDelete(files, preservedFiles).forEach { it.delete() }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to clear subtitle cache", e)
        }
    }

    private fun localSubtitleSourceFiles(subtitles: List<SubtitleInput>): Set<File> =
        subtitles.mapNotNull { subtitle ->
            if (!subtitle.url.startsWith("file:")) return@mapNotNull null
            runCatching { File(URI(subtitle.url)).canonicalFile }.getOrNull()
        }.toSet()

    internal fun filesToDelete(
        cacheFiles: List<File>,
        preservedFiles: Set<File>,
    ): List<File> {
        val preservedPaths = preservedFiles.mapTo(hashSetOf()) { normalizedPath(it) }
        return cacheFiles.filter { normalizedPath(it) !in preservedPaths }
    }

    private fun normalizedPath(file: File): String =
        runCatching { file.canonicalPath }.getOrElse { file.absolutePath }

    private fun guessExtension(url: String): String {
        val path = url.substringBefore('?').substringBefore('#').trimEnd('/')
        return when {
            path.endsWith(".vtt", ignoreCase = true) -> "vtt"
            path.endsWith(".ass", ignoreCase = true) -> "ass"
            path.endsWith(".ssa", ignoreCase = true) -> "ssa"
            path.endsWith(".ttml", ignoreCase = true) -> "ttml"
            path.endsWith(".dfxp", ignoreCase = true) -> "dfxp"
            else -> "srt"
        }
    }

    private fun sanitizeFilename(name: String): String =
        name.replace(Regex("[^a-zA-Z0-9._\\-]"), "_").take(80)

    internal fun subtitleCacheFileName(
        language: String,
        name: String,
        sourceUrl: String,
        extension: String,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(sourceUrl.toByteArray(Charsets.UTF_8))
            .take(6)
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        return "${sanitizeFilename("${language}_${name}")}_${digest}.${sanitizeFilename(extension)}"
    }
}


/** Derive subtitle-specific diagnostics from the app client without allocating another pool. */
internal fun createSubtitleCacheHttpClient(baseClient: OkHttpClient): OkHttpClient =
    baseClient.newBuilder()
        .addInterceptor(SentryNetworkBreadcrumbInterceptor())
        .build()
