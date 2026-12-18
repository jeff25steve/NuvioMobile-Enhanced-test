package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import kotlinx.io.Buffer
import kotlinx.io.IOException
import kotlinx.io.readByteArray
import kotlinx.io.readTo

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Reads a streamed body through EOF while retaining at most [maxBytes] plus one
 * overflow sentinel byte. Null means the body exceeded the configured limit.
 */
@OptIn(InternalAPI::class)
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }

    // Ktor 3.6.2's readBuffer(max) stops as soon as isClosedForRead becomes true.
    // awaitContent() first publishes any final buffered bytes, then this narrow
    // InternalAPI access drains the channel's Source even across that close edge.
    // Keep the opt-in isolated here; do not use readBuffer(max) or readAvailable().
    val response = Buffer()
    var remaining = maxBytes.toLong() + 1L
    try {
        while (remaining > 0L && channel.awaitContent()) {
            val source = channel.readBuffer
            val available = source.remaining
            if (available <= 0L) {
                throw IOException("Channel reported content without readable bytes")
            }

            val count = minOf(remaining, available)
            source.readTo(response, count)
            remaining -= count
        }

        channel.closedCause?.let { throw it }
        if (response.size > maxBytes.toLong()) {
            channel.cancel(IOException("Response exceeds size limit"))
            return null
        }
        return response.readByteArray()
    } catch (cause: Throwable) {
        channel.cancel(cause)
        throw cause
    } finally {
        response.close()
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
