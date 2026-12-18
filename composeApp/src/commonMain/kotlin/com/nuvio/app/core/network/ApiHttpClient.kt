package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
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
    var reachedEof = false

    try {
        while (totalBytesRead < output.size) {
            // The callback overload is non-suspending and can consume buffered
            // bytes even after close. A negative result only means that fewer
            // than min bytes are available; it is not itself proof of EOF.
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

            // awaitContent(false) signals EOF, but the callback must be tried
            // once more: Ktor may report closure before its final buffered
            // bytes have been consumed.
            if (reachedEof) break
            reachedEof = !channel.awaitContent()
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
