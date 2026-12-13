package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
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
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }
    val buffer = ByteArray(maxBytes + 1)
    var size = 0
    try {
        while (size < buffer.size) {
            val count = channel.readAvailable(buffer, size, buffer.size - size)
            when {
                count == -1 -> break
                count == 0 -> continue
                else -> size += count
            }
        }
    } catch (cause: Throwable) {
        channel.cancel(cause)
        throw cause
    }

    if (size > maxBytes) {
        channel.cancel(null)
        return null
    }
    channel.closedCause?.let { throw it }
    return buffer.copyOf(size)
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
