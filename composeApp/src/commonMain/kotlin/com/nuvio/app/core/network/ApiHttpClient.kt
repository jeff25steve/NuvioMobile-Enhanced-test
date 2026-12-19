package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import kotlinx.io.Buffer
import kotlinx.io.IOException
import kotlinx.io.readByteArray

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
    var endOfInput = false
    try {
        while (remaining > 0L) {
            // Drain the currently buffered source before consulting EOF. Ktor 3.6.2
            // may report isClosedForRead/awaitContent=false while the final bytes
            // are still present in readBuffer (for example, when the producer closes
            // before this consumer starts). Only stop after that closed buffer drains.
            val source = channel.readBuffer
            val count = source.readAtMostTo(response, remaining)
            if (count > 0L) {
                remaining -= count
                continue
            }

            // Source.remaining is not part of the pinned kotlinx-io Source API.
            // A zero-byte drain means we must wait for more data or observe EOF.
            if (endOfInput) break
            if (!channel.awaitContent()) endOfInput = true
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
