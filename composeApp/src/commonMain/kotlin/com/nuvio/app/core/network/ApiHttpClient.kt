package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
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

    val output = ByteArray(maxBytes + 1)
    var totalBytesRead = 0

    try {
        while (totalBytesRead < output.size) {
            // Ktor 3.6.2's public readBuffer/readAvailable helpers stop when the
            // channel is marked closed, even if its final internal read buffer still
            // contains bytes. Drain that buffer directly, including after EOF.
            val source = channel.readBuffer
            if (source.remaining > 0L) {
                val count = minOf(
                    (output.size - totalBytesRead).toLong(),
                    source.remaining,
                ).toInt()
                source.readByteArray(count).copyInto(output, destinationOffset = totalBytesRead)
                totalBytesRead += count
                continue
            }

            // awaitContent suspends while open; after EOF, inspect the buffer once
            // more before deciding that the response is complete.
            if (!channel.awaitContent() && channel.readBuffer.remaining == 0L) break
        }

        channel.closedCause?.let { throw it }
        if (totalBytesRead > maxBytes) {
            channel.cancel(IOException("Response exceeds size limit"))
            return null
        }
        return output.copyOf(totalBytesRead)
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
