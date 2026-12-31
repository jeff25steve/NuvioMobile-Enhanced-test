package com.nuvio.app.features.downloads

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import com.nuvio.app.core.network.SharedOkHttpClient
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

internal val downloadHttpClient = SharedOkHttpClient.base.newBuilder()
    .connectTimeout(60, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .writeTimeout(60, TimeUnit.SECONDS)
    .followRedirects(true)
    .followSslRedirects(true)
    .isolateDownloadRedirectHeaders()
    .build()

internal class DownloadHttpException(val statusCode: Int) : IOException("Download failed: HTTP $statusCode")

internal class EmptyDownloadResponseException : IOException("Download response is empty")

internal class InvalidDownloadRangeException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

internal suspend fun transferAndroidDownload(
    item: DownloadItem,
    sink: DownloadSink,
    validator: String?,
    resumeKey: DownloadResumeKey,
    validatorFingerprint: String? = null,
    client: OkHttpClient = downloadHttpClient,
    onHeaders: (totalBytes: Long?, validator: String?, fingerprint: String?) -> Unit,
    onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
): Unit = coroutineScope {
    val activeCall = AtomicReference<Call?>()
    val transfer = async(Dispatchers.IO) {
        try {
            require(File(item.fileName).name == item.fileName && item.fileName.isNotBlank())
            val resumeValidator = validator?.takeIf(::isStrongDownloadEntityTag)
                ?.takeIf { isDownloadRepresentationFingerprint(validatorFingerprint) }
            var offset = sink.length()
            var hasOldPartial = offset > 0L
            if (offset > 0L && resumeValidator == null) {
                // A legacy ETag alone cannot identify the resource that wrote
                // the partial. Keep its bytes until a valid full response is
                // admitted, but never send a conditional request without proof.
                offset = 0L
            }
            var restarted = false

            while (true) {
                ensureActive()
                val exchange = DownloadRepresentationExchange(
                    key = resumeKey,
                    offset = offset,
                    validator = resumeValidator,
                    expectedFingerprint = validatorFingerprint,
                )
                val request = Request.Builder().url(item.sourceUrl).apply {
                    item.sourceHeaders.forEach { (key, value) ->
                        if (!key.equals("Range", true) && !key.equals("If-Range", true) &&
                            !key.equals("Accept-Encoding", true)) header(key, value)
                    }
                    header("Accept-Encoding", "identity")
                    tag(DownloadRepresentationExchange::class.java, exchange)
                }.build()
                val call = client.newCall(request)
                activeCall.set(call)
                ensureActive()
                call.execute().use { response ->
                    val sentRange = exchange.sentRangeFor(response.request.url)
                    if (response.code == 416 && offset > 0L && sentRange && !restarted) {
                        val responseFingerprint = exchange.fingerprintFor(response.request.url)
                        if (isVerifiedCompleteDownloadEof(
                                offset = offset,
                                savedTotalBytes = item.totalBytes,
                                savedStrongEtag = resumeValidator,
                                expectedFingerprint = validatorFingerprint,
                                responseFingerprint = responseFingerprint,
                                responseEtags = response.headers.values("ETag"),
                                contentRanges = response.headers.values("Content-Range"),
                            ) && sink.length() == offset
                        ) {
                            // A worker can retire after writing the last byte
                            // but before finalization. Only an exact admitted
                            // wire representation, strong validator and total
                            // permit completion without fetching it again.
                            ensureActive()
                            sink.open(append = true).use { it.fd.sync() }
                            ensureActive()
                            if (sink.length() == offset) {
                                onHeaders(offset, resumeValidator, responseFingerprint)
                                ensureActive()
                                onProgress(offset, offset)
                                ensureActive()
                                return@async
                            }
                        }
                        // Every ambiguous or changed response retains the
                        // existing unconditional full restart path.
                        offset = 0L
                        restarted = true
                        return@use
                    }
                    if (!response.isSuccessful) throw DownloadHttpException(response.code)
                    val resumed = response.code == 206
                    if (resumed && (offset == 0L || !sentRange)) {
                        throw InvalidDownloadRangeException(
                            "Server returned partial content without a requested byte range",
                        )
                    }
                    val range = if (resumed) {
                        response.header("Content-Range")?.let(::parseDownloadContentRange)
                    } else {
                        null
                    }
                    if (resumed && (range == null || range.firstByte != offset)) {
                        throw InvalidDownloadRangeException("Server returned an invalid download range")
                    }
                    val startingBytes = if (resumed) offset else 0L
                    val body = response.body
                    val contentLength = body.contentLength().takeIf { it >= 0L }
                    if (!resumed && contentLength == 0L) throw EmptyDownloadResponseException()
                    // Reject confirmed manifests or HTML before new proof or
                    // truncation can displace an existing resumable partial.
                    requireDirectDownloadResponse(response)
                    if (!resumed && (contentLength == null || hasOldPartial)) {
                        // An unknown length is not an empty body. Observe one
                        // actual byte without consuming it before admitting an
                        // unknown-length video or replacing prior data.
                        if (!body.source().request(1L)) {
                            if (contentLength != null) {
                                throw IOException("Download ended before all bytes were received")
                            }
                            throw EmptyDownloadResponseException()
                        }
                        ensureActive()
                    }
                    val expectedRangeBytes = range?.byteCount
                    if (expectedRangeBytes != null && contentLength != null && contentLength != expectedRangeBytes) {
                        throw InvalidDownloadRangeException(
                            "Server response length does not match Content-Range",
                        )
                    }
                    val totalBytes = range?.completeLength ?: contentLength?.let { startingBytes + it }
                    val responseEtags = response.headers.values("ETag")
                    if (resumed && offset > 0L) {
                        val savedStrongEtag = resumeValidator
                            ?: throw InvalidDownloadRangeException("A resumed download has no strong saved ETag")
                        if (
                            !isCompatibleResumedDownloadResponse(
                                savedStrongEtag = savedStrongEtag,
                                responseEtags = responseEtags,
                                savedTotalBytes = item.totalBytes,
                                responseTotalBytes = totalBytes,
                            )
                        ) {
                            if (restarted) {
                                throw InvalidDownloadRangeException(
                                    "The server returned a different representation after a download restart",
                                )
                            }
                            try {
                                sink.truncate(0L)
                            } catch (truncateError: Exception) {
                                throw InvalidDownloadRangeException(
                                    "Could not discard the old partial download after its representation changed",
                                    truncateError,
                                )
                            }
                            hasOldPartial = false
                            offset = 0L
                            restarted = true
                            onProgress(0L, null)
                            return@use
                        }
                    }
                    val responseValidator = responseEtags.singleOrNull()?.takeIf(::isStrongDownloadEntityTag)
                    if (!resumed && hasOldPartial) {
                        // A full response replaces the old bytes, including after a 416 retry.
                        // Persist its validator only after the old partial is durably cleared.
                        try {
                            sink.truncate(0L)
                        } catch (truncateError: Exception) {
                            throw InvalidDownloadRangeException(
                                "Could not discard the old partial before replacing the download",
                                truncateError,
                            )
                        }
                        ensureActive()
                    }
                    val responseFingerprint = responseValidator?.let {
                        exchange.fingerprintFor(response.request.url)
                    }
                    onHeaders(totalBytes, responseValidator, responseFingerprint)
                    var downloaded = startingBytes
                    var responseBytesRead = 0L
                    onProgress(downloaded, totalBytes)
                    body.byteStream().use { input ->
                        sink.open(append = resumed && offset > 0L).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                val size = input.read(buffer)
                                if (size == -1) break
                                output.write(buffer, 0, size)
                                responseBytesRead += size
                                downloaded += size
                                if (expectedRangeBytes != null && responseBytesRead > expectedRangeBytes) {
                                    break
                                }
                                onProgress(downloaded, totalBytes)
                            }
                            output.fd.sync()
                        }
                    }
                    if (expectedRangeBytes != null && responseBytesRead != expectedRangeBytes) {
                        try {
                            sink.truncate(startingBytes)
                        } catch (rollbackError: Exception) {
                            throw InvalidDownloadRangeException(
                                "Invalid partial response and its downloaded bytes could not be rolled back",
                                rollbackError,
                            )
                        }
                        onProgress(startingBytes, totalBytes)
                        ensureActive()
                        throw InvalidDownloadRangeException(
                            "Server response length does not match Content-Range",
                        )
                    }
                    ensureActive()
                    if (totalBytes != null && downloaded != totalBytes) {
                        throw IOException("Download ended before all bytes were received")
                    }
                    return@async
                }
            }
        } catch (error: Exception) {
            // Closing a cancelled HTTP call throws IOException from its blocking read.
            ensureActive()
            throw error
        }
    }
    try {
        transfer.await()
    } finally {
        activeCall.get()?.cancel()
    }
}


private val unsatisfiedDownloadContentRange = Regex("bytes \\*/([0-9]+)", RegexOption.IGNORE_CASE)

/** A 416 length by itself never proves the local partial is complete. */
private fun isVerifiedCompleteDownloadEof(
    offset: Long,
    savedTotalBytes: Long?,
    savedStrongEtag: String?,
    expectedFingerprint: String?,
    responseFingerprint: String?,
    responseEtags: List<String>,
    contentRanges: List<String>,
): Boolean {
    if (offset <= 0L || savedTotalBytes != offset || savedStrongEtag == null ||
        !isDownloadRepresentationFingerprint(expectedFingerprint) ||
        responseFingerprint != expectedFingerprint
    ) return false
    val currentLength = contentRanges.singleOrNull()?.trim()?.let { value ->
        unsatisfiedDownloadContentRange.matchEntire(value)?.groupValues?.get(1)?.toLongOrNull()
    } ?: return false
    if (currentLength != offset) return false
    return isCompatibleResumedDownloadResponse(
        savedStrongEtag = savedStrongEtag,
        responseEtags = responseEtags,
        savedTotalBytes = savedTotalBytes,
        responseTotalBytes = currentLength,
    )
}

internal fun isCompatibleResumedDownloadResponse(
    savedStrongEtag: String,
    responseEtags: List<String>,
    savedTotalBytes: Long?,
    responseTotalBytes: Long?,
): Boolean {
    if (!isStrongDownloadEntityTag(savedStrongEtag)) return false
    // The saved strong validator was present on the original response. RFC 9110
    // requires a 206 response to include ETag whenever it would be sent on a 200
    // response, so an omitted or ambiguous validator cannot safely authorize append.
    if (responseEtags.size != 1 || responseEtags.single() != savedStrongEtag) {
        return false
    }
    val previousLength = savedTotalBytes?.takeIf { it > 0L }
    val responseLength = responseTotalBytes?.takeIf { it > 0L }
    return previousLength == null || responseLength == null || previousLength == responseLength
}

private fun isStrongDownloadEntityTag(value: String): Boolean =
    value.length >= 2 && value.first() == '"' && value.last() == '"' &&
        value.substring(1, value.lastIndex).all { character ->
            character == '!' || character in '#'..'~' || character.code in 0x80..0xFF
        }
