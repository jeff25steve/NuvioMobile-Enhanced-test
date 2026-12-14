package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.io.IOException

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Read a streamed body through EOF while retaining at most [maxBytes] plus one
 * overflow sentinel byte. awaitContent() is the channel-level synchronization
 * point: it remains true while closed channels still have buffered bytes.
 *
 * Null means the body exceeded the configured limit.
 */
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }
    val bytes = ByteArray(maxBytes + 1)
    var total = 0
    try {
        while (true) {
            // readAvailable() may return as soon as the currently buffered
            // chunk is consumed. Await the next chunk (or EOF) before deciding
            // that the response is complete.
            if (!channel.awaitContent()) {
                channel.closedCause?.let { throw it }
                return bytes.copyOf(total)
            }

            val count = channel.readAvailable(bytes, total, bytes.size - total)
            if (count == -1) {
                channel.closedCause?.let { throw it }
                return bytes.copyOf(total)
            }
            if (count == 0) continue

            total += count
            if (total > maxBytes) {
                channel.cancel(IOException("Response exceeds size limit"))
                return null
            }
        }
    } catch (cause: Throwable) {
        channel.cancel(cause)
        throw cause
    }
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
