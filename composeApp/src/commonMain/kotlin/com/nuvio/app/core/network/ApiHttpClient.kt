package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.readBuffer
import kotlinx.io.*

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Read through EOF or until the single overflow sentinel byte is available.
 * Null means the body exceeded the configured limit.
 */
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }

    // Ktor's bounded readBuffer(Long) awaits content and then consumes the
    // readable buffer in the same iteration, even when that await observes
    // producer closure. This preserves a final flush that is already buffered
    // during the close transition. Read one sentinel byte beyond the limit so
    // both known- and unknown-length bodies are checked from actual bytes.
    val response = channel.readBuffer(maxBytes.toLong() + 1L)

    if (response.size > maxBytes.toLong()) {
        channel.cancel(IOException("Response exceeds size limit"))
        return null
    }

    // readBuffer(max) intentionally does not rethrow closeCause; do so only
    // after its buffered bytes have been drained.
    channel.closedCause?.let { throw it }
    return response.readByteArray()
}

internal suspend fun readBoundedResponseBody(
    channel: ByteReadChannel,
    contentLength: Long?,
    maxBytes: Int = API_RESPONSE_MAX_BYTES,
): String {
    if (maxBytes < 0 || maxBytes == Int.MAX_VALUE) throw IOException("Invalid response size limit")
    if (contentLength != null && contentLength > maxBytes.toLong()) {
        channel.cancel(IOException("Response exceeds size limit"))
        throw IOException("Response exceeds size limit")
    }
    val response = readBoundedResponseBytes(channel, maxBytes)
        ?: throw IOException("Response exceeds size limit")
    return response.decodeToString()
}
