package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.availableForRead
import io.ktor.utils.io.readAvailable
import kotlinx.io.IOException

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

    // Keep only maxBytes plus one overflow sentinel. awaitContent suspends for
    // the next chunk and reports EOF only after buffered content is exhausted;
    // the Buffer callback then drains the currently available bytes in bulk.
    val output = ByteArray(maxBytes + 1)
    var totalBytesRead = 0

    try {
        while (totalBytesRead < output.size) {
            // awaitContent() may report EOF as soon as the producer closes,
            // even while its final bytes are still buffered. Always inspect the
            // public readable-byte count before treating that result as EOF.
            if (channel.availableForRead == 0) {
                val hasContent = channel.awaitContent()
                if (!hasContent && channel.availableForRead == 0) break
            }

            val count = channel.readAvailable(min = 1) { source ->
                source.readAtMostTo(output, totalBytesRead, output.size)
            }
            if (count < 0) {
                // No byte was available at this instant; retry through the
                // suspending await path instead of treating closure as EOF.
                continue
            }
            if (count == 0) {
                throw IOException("Readable channel made no progress")
            }

            totalBytesRead += count
            if (totalBytesRead > maxBytes) {
                channel.cancel(IOException("Response exceeds size limit"))
                return null
            }
        }

        channel.closedCause?.let { throw it }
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
