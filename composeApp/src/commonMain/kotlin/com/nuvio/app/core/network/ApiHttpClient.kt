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

    // readBuffer(max) and the byte-array readAvailable overload can stop at a
    // partial chunk or report EOF before draining bytes buffered at close.
    // The callback overload reads only currently buffered bytes; awaitContent
    // then suspends for the next chunk. Recheck availableForRead after close
    // so the producer's final buffered tail is consumed before declaring EOF.
    val output = ByteArray(maxBytes + 1)
    var totalBytesRead = 0

    try {
        while (totalBytesRead < output.size) {
            val count = channel.readAvailable(min = 1) { buffer ->
                val byteCount = minOf(
                    buffer.size,
                    (output.size - totalBytesRead).toLong(),
                ).toInt()
                buffer.readByteArray(byteCount).copyInto(output, totalBytesRead)
                byteCount
            }

            if (count < 0) {
                val hasMoreContent = channel.awaitContent()
                if (!hasMoreContent && channel.availableForRead == 0) break
                continue
            }
            if (count == 0) throw IOException("Readable channel made no progress")

            totalBytesRead += count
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
