package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.awaitContent
import io.ktor.utils.io.availableForRead
import io.ktor.utils.io.readAvailable
import kotlinx.io.IOException
import kotlinx.io.readByteArray

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Read a streamed body through EOF while retaining at most [maxBytes] plus one
 * overflow sentinel byte. Null means the body exceeded the configured limit.
 */
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }

    val result = ByteArray(maxBytes + 1)
    var totalBytesRead = 0

    try {
        while (true) {
            // Ktor's readTo/readBuffer helpers stop when isClosedForRead becomes
            // true, even when the channel still has buffered tail bytes. Drain
            // availableForRead first: the callback overload reads that buffer
            // without treating a closed channel as an empty one.
            val remaining = result.size - totalBytesRead
            if (remaining == 0) {
                channel.cancel(IOException("Response exceeds size limit"))
                return null
            }

            val bytesRead = channel.readAvailable(min = 1) { source ->
                val count = minOf(source.size, remaining.toLong()).toInt()
                source.readByteArray(count).copyInto(result, destinationOffset = totalBytesRead)
                totalBytesRead += count
                count
            }

            if (bytesRead > 0) continue
            if (!channel.awaitContent()) break
        }

        channel.closedCause?.let { throw it }
        return result.copyOf(totalBytesRead)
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
