package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import kotlinx.io.*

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

    val output = ByteArray(maxBytes + 1)
    var totalBytesRead = 0

    try {
        while (true) {
            // Drain already-buffered bytes before consulting channel closure.
            // Ktor can report a closed channel while its read buffer still
            // contains the producer's final flushed bytes.
            if (channel.readBuffer.exhausted()) {
                val hasMoreContent = channel.awaitContent()
                if (!hasMoreContent && channel.readBuffer.exhausted()) break
            }

            val count = channel.readBuffer.readAtMostTo(
                output,
                totalBytesRead,
                output.size,
            )
            if (count <= 0) {
                // A non-empty buffer must make forward progress. If it did
                // not, fail rather than silently returning a truncated body.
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
