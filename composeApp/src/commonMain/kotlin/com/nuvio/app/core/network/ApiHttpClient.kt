package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.io.IOException

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Read a streamed body through EOF while retaining at most [maxBytes] plus one
 * overflow sentinel byte. Drain the channel's exposed buffer before checking
 * closure: Ktor's readAvailable() returns -1 as soon as the channel is closed,
 * even when the channel buffer still contains unread bytes.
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

    fun recordRead(count: Int): Boolean {
        if (count <= 0) return false
        total += count
        return total > maxBytes
    }

    try {
        while (true) {
            // Source.readAtMostTo can drain bytes that remain buffered after
            // the producer closes; readAvailable() cannot do that on its own.
            val buffered = channel.readBuffer.readAtMostTo(bytes, total, bytes.size)
            if (buffered > 0) {
                if (recordRead(buffered)) {
                    channel.cancel(IOException("Response exceeds size limit"))
                    return null
                }
                continue
            }

            if (channel.isClosedForRead) break

            // This suspends for the next chunk. If closure races with arrival,
            // it may return -1; the next iteration still drains the buffer.
            val count = channel.readAvailable(bytes, total, bytes.size - total)
            if (count > 0 && recordRead(count)) {
                channel.cancel(IOException("Response exceeds size limit"))
                return null
            }
        }

        channel.closedCause?.let { throw it }
        return bytes.copyOf(total)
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
