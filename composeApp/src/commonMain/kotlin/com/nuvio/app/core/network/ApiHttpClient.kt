package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import kotlinx.io.*

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Read a streamed body through EOF while retaining at most [maxBytes] plus one
 * overflow sentinel byte. Null means the body exceeded the configured limit.
 *
 * Ktor 3.6.2's public ByteReadChannel read helpers return early when the channel
 * is closed, even if its final flushed bytes remain buffered. The narrowly
 * scoped InternalAPI opt-in is required to drain that buffer before EOF.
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
        while (true) {
            // Re-read the channel property after every wait. Ktor's ByteChannel
            // getter moves pending flushed bytes into its read buffer when the
            // current buffer is exhausted; a cached Source can miss that tail.
            var source = channel.readBuffer
            if (source.exhausted()) {
                val hasMoreContent = channel.awaitContent()
                source = channel.readBuffer
                if (!hasMoreContent && source.exhausted()) break
            }

            val count = source.readAtMostTo(output, totalBytesRead, output.size)
            if (count <= 0) {
                throw IOException("Readable channel buffer made no progress")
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
