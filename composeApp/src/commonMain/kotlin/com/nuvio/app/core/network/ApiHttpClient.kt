package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import kotlinx.io.IOException

/**
 * Reads a streamed body through EOF while retaining at most [maxBytes] plus one
 * overflow sentinel byte. Null means the body exceeded the configured limit.
 *
 * The suspending read callback consumes bytes supplied by the channel rather
 * than using readAvailable(), whose closed-channel result can precede draining
 * the final buffered bytes.
 */
@OptIn(InternalAPI::class)
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }

    val response = ByteArray(maxBytes + 1)
    var size = 0
    try {
        while (size < response.size) {
            // ByteReadChannel.read/readAvailable can report EOF before the final
            // buffered bytes are consumed. Read the channel's buffer directly,
            // and only suspend when that buffer is empty.
            if (channel.readBuffer.exhausted() && !channel.awaitContent()) break

            val endIndex = size + minOf(channel.readBuffer.remaining.toInt(), response.size - size)
            val count = channel.readBuffer.readAtMostTo(response, size, endIndex)
            if (count < 0) break
            size += count
        }

        if (size > maxBytes) {
            channel.cancel(IOException("Response exceeds size limit"))
            return null
        }
        channel.closedCause?.let { throw it }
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
