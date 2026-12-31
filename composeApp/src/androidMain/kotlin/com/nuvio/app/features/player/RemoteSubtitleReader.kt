package com.nuvio.app.features.player

import kotlinx.coroutines.CancellationException
import okhttp3.Call
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale

internal enum class RemoteSubtitleFailure {
    INVALID_URI,
    OWNER_CHANGED,
    HTTP_STATUS,
    TOO_LARGE,
    EMPTY_BODY,
    TRANSPORT,
}

/** Intentionally contains neither a remote URL, response text, header values nor an unsafe cause. */
internal class RemoteSubtitleReadException(
    val reason: RemoteSubtitleFailure,
    val statusCode: Int? = null,
) : IOException("Remote subtitle ${reason.name.lowercase(Locale.ROOT)}" +
    (statusCode?.let { " (HTTP $it)" } ?: ""))

/** Opaque per-call admission; redirect/retry exchanges must still own the original source. */
internal class RemoteSubtitleRequestAdmission(private val admit: () -> Boolean) {
    fun requireCurrent() {
        if (!admit()) throw RemoteSubtitleReadException(RemoteSubtitleFailure.OWNER_CHANGED)
    }

    override fun toString(): String = "RemoteSubtitleRequestAdmission"
}

/**
 * A GET-only remote subtitle reader shared by text consumers and a future private mpv
 * file downloader. The supplied call factory must use the dedicated origin-scoped
 * subtitle transport, never a playback source's HTTP defaults or a generic addon client.
 *
 * The caller owns any output stream and uncommitted temp file; a failed/cancelled
 * copy never represents a successful partial subtitle. No URL or content is logged.
 */
internal class RemoteSubtitleReader(
    private val newCall: (Request) -> Call,
    private val maxTextBytes: Long = 16L * 1024L * 1024L,
    private val maxFileBytes: Long = 20L * 1024L * 1024L,
) {
    init {
        require(maxTextBytes in 1L..(16L * 1024L * 1024L))
        require(maxFileBytes in 1L..(20L * 1024L * 1024L))
    }

    /**
     * Preserve the existing addon text path's declared charset/default UTF-8.
     * Reject over-limit responses rather than render a truncated subtitle.
     */
    suspend fun readText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        admit: () -> Boolean = { true },
    ): String =
        read(url, headers, maxTextBytes, defaultAccept = "application/json", admit = admit) { body ->
            val output = ByteArrayOutputStream(minOf(maxTextBytes, 16L * 1024L).toInt())
            body.byteStream().use { copyBounded(it, output, maxTextBytes, admit) }
            val bytes = output.toByteArray()
            val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
            val decoded = try {
                String(bytes, charset)
            } catch (_: Exception) {
                String(bytes, Charsets.UTF_8)
            }
            if (decoded.isBlank()) throw RemoteSubtitleReadException(RemoteSubtitleFailure.EMPTY_BODY)
            decoded
        }

    /** Preserve raw binary/legacy encoded bytes exactly; enforce the owner's reserved byte limit. */
    suspend fun copyFile(
        url: String,
        headers: Map<String, String> = emptyMap(),
        output: OutputStream,
        maxBytes: Long = maxFileBytes,
        admit: () -> Boolean = { true },
    ): Long {
        require(maxBytes in 1L..maxFileBytes)
        return read(url, headers, maxBytes, defaultAccept = null, admit = admit) { body ->
            body.byteStream().use { input ->
                copyBounded(input, output, maxBytes, admit).also {
                    if (it == 0L) throw RemoteSubtitleReadException(RemoteSubtitleFailure.EMPTY_BODY)
                }
            }
        }
    }

    private suspend fun <T> read(
        url: String,
        headers: Map<String, String>,
        maxBytes: Long,
        defaultAccept: String?,
        admit: () -> Boolean,
        consume: (ResponseBody) -> T,
    ): T {
        try {
            checkAdmission(admit)
            val request = remoteSubtitleRequest(url, headers, defaultAccept, admit)
            checkAdmission(admit)
            val call = newCall(request)
            // Existing structured watcher cancels the real call while either headers
            // or the blocking body read is outstanding, then waits for it to unwind.
            return cancellableSubtitleCacheRead(cancelRead = call::cancel) {
                try {
                    checkAdmission(admit)
                    call.execute().use { response ->
                        checkAdmission(admit)
                        if (!response.isSuccessful || response.code == 206) {
                            throw RemoteSubtitleReadException(RemoteSubtitleFailure.HTTP_STATUS, response.code)
                        }
                        val body = response.body
                        if (body.contentLength() > maxBytes) {
                            throw RemoteSubtitleReadException(RemoteSubtitleFailure.TOO_LARGE)
                        }
                        consume(body).also { checkAdmission(admit) }
                    }
                } catch (failure: RemoteSubtitleReadException) {
                    if (failure.reason == RemoteSubtitleFailure.OWNER_CHANGED) call.cancel()
                    throw failure
                }
            }.also { checkAdmission(admit) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: RemoteSubtitleReadException) {
            throw failure
        } catch (_: Exception) {
            // OkHttp and filesystem exception messages can include sensitive URL/path
            // material. Do not retain an unsanitized throwable as this error's cause.
            throw RemoteSubtitleReadException(RemoteSubtitleFailure.TRANSPORT)
        }
    }

    private fun checkAdmission(admit: () -> Boolean) {
        if (!admit()) throw RemoteSubtitleReadException(RemoteSubtitleFailure.OWNER_CHANGED)
    }

    private fun copyBounded(
        input: InputStream,
        output: OutputStream,
        maxBytes: Long,
        admit: () -> Boolean,
    ): Long {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            checkAdmission(admit)
            val read = input.read(buffer)
            checkAdmission(admit)
            if (read < 0) return total
            if (read == 0) continue
            if (read.toLong() > maxBytes - total) {
                throw RemoteSubtitleReadException(RemoteSubtitleFailure.TOO_LARGE)
            }
            output.write(buffer, 0, read)
            total += read
        }
    }
}

/** Strict shared remote URI/header policy; never admit local/content/custom schemes. */
private fun remoteSubtitleRequest(
    url: String,
    headers: Map<String, String>,
    defaultAccept: String?,
    admit: () -> Boolean,
): Request {
    val parsed = validatedRemoteSubtitleHttpAddress(url)?.parsedUrl
        ?: throw RemoteSubtitleReadException(RemoteSubtitleFailure.INVALID_URI)
    val builder = Request.Builder().url(parsed).get()
        .tag(RemoteSubtitleRequestAdmission::class.java, RemoteSubtitleRequestAdmission(admit))
    defaultAccept?.let { builder.header("Accept", it) }
    sanitizeSubtitleProviderHeaders(headers).forEach { (name, value) ->
        builder.header(name, value)
    }
    return builder.build()
}
