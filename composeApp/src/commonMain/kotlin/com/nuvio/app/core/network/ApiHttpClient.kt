package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.availableForRead
import io.ktor.utils.io.readAvailable
import kotlinx.io.IOException
import kotlinx.io.readByteArray

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Reads a streamed body through EOF while retaining at most [maxBytes] plus one
 * overflow sentinel byte. Null means the body exceeded the configured limit.
 */
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }

    val output = ByteArray(maxBytes + 1)
    var totalBytesRead = 0

    try {
        while (totalBytesRead < output.size) {
            // The callback overload consumes the public read buffer even after
            // close; the byte-array overload returns -1 as soon as the channel
            // is marked closed, which can discard its final buffered bytes.
            val count = channel.readAvailable(min = 1) { buffer ->
                val byteCount = minOf(
                    buffer.size,
                    (output.size - totalBytesRead).toLong(),
                ).toInt()
                buffer.readByteArray(byteCount).copyInto(
                    output,
                    destinationOffset = totalBytesRead,
                )
                byteCount
            }

            if (count > 0) {
                totalBytesRead += count
                continue
            }

            // The callback overload is non-suspending. Wait for data or EOF,
            // then retry it so bytes flushed during close are still consumed.
            if (!channel.awaitContent() && channel.availableForRead == 0) break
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
