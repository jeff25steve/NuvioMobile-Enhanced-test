package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.io.IOException

/**
 * Reads a streamed body through EOF while retaining at most [maxBytes] plus one
 * overflow sentinel byte. Null means the body exceeded the configured limit.
 *
 * The suspending readAvailable overload waits for later chunks and drains bytes
 * already buffered when the writer closes.
 */
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }

    val response = ByteArray(maxBytes + 1)
    var size = 0
    try {
        while (size < response.size) {
            val count = channel.readAvailable(response, size, response.size - size)
            if (count == -1) break
            if (count == 0) continue
            size += count
        }

        channel.closedCause?.let { throw it }
        if (size > maxBytes) {
            channel.cancel(IOException("Response exceeds size limit"))
            return null
        }
        return response.copyOf(size)
    } catch (cause: Throwable) {
        channel.cancel(cause)
        throw cause
    }
}

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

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
