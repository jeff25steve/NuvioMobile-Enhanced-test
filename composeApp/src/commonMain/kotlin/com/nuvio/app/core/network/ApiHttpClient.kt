package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readBuffer
import kotlinx.io.IOException
import kotlinx.io.readByteArray

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Read a streamed body through EOF or [maxBytes] plus one overflow sentinel
 * byte. Ktor's bounded read waits for subsequent chunks and drains buffered data
 * when the producer closes.
 *
 * Null means the body exceeded the configured limit.
 */
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }
    val result = try {
        // Ktor's bounded read drains bytes already queued when the producer closes.
        // Do not break when awaitContent() returns false: EOF can coincide with
        // unread bytes that were flushed into the channel's buffer.
        channel.readBuffer(maxBytes.toLong() + 1L)
    } catch (cause: Throwable) {
        channel.cancel(cause)
        throw cause
    }

    if (result.size > maxBytes.toLong()) {
        channel.cancel(null)
        return null
    }
    channel.closedCause?.let { throw it }
    return result.readByteArray()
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
