package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import kotlinx.io.IOException

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Consume a response incrementally through EOF, retaining at most [maxBytes]
 * plus one sentinel byte. The sentinel lets callers reject inaccurate or
 * missing Content-Length values without buffering an unbounded response.
 *
 * Null means the response exceeded the configured limit.
 */
@OptIn(InternalAPI::class)
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }
    val response = ByteArray(maxBytes + 1)
    var bytesRead = 0
    try {
        // awaitContent() is the channel-level synchronization point. Unlike
        // checking isClosedForRead first, it still exposes bytes already
        // buffered when the producer closes the channel.
        while (bytesRead < response.size && channel.awaitContent()) {
            val count = channel.readBuffer.readAtMostTo(response, bytesRead, response.size)
            if (count <= 0) {
                throw IOException("Response channel reported content without readable bytes")
            }
            bytesRead += count
            if (bytesRead > maxBytes) {
                channel.cancel(null)
                return null
            }
        }

        channel.closedCause?.let { throw it }
        return response.copyOf(bytesRead)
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
        channel.cancel(null)
        throw IOException("Response exceeds size limit")
    }
    val response = readBoundedResponseBytes(channel, maxBytes)
        ?: throw IOException("Response exceeds size limit")
    return response.decodeToString()
}
