package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.io.*

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Read through EOF or until the single overflow sentinel byte is available.
 * Null means the body exceeded the configured limit.
 */
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }

    val output = ByteArray(maxBytes + 1)
    var totalBytesRead = 0

    // Use Ktor's buffer-aware readAvailable(min, block), not the raw
    // readBuffer Source. The channel API checks availableForRead rather
    // than isClosedForRead, so buffered bytes remain readable after close.
    // Recheck once after awaitContent() reports EOF: Ktor may have moved
    // the producer's final flush buffer into the readable buffer as it
    // completes the close transition.
    while (totalBytesRead < output.size) {
        val count = channel.readAvailable(1) { buffer ->
            buffer.readAtMostTo(output, totalBytesRead, output.size)
        }

        if (count > 0) {
            totalBytesRead += count
            continue
        }

        val contentAvailable = channel.awaitContent()
        if (!contentAvailable) {
            val finalCount = channel.readAvailable(1) { buffer ->
                buffer.readAtMostTo(output, totalBytesRead, output.size)
            }
            if (finalCount <= 0) break
            totalBytesRead += finalCount
        }
    }

    if (totalBytesRead > maxBytes) {
        channel.cancel(IOException("Response exceeds size limit"))
        return null
    }

    channel.closedCause?.let { throw it }
    return output.copyOf(totalBytesRead)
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
