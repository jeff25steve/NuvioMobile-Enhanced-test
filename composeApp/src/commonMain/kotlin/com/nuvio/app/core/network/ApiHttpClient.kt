package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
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

    // awaitContent explicitly waits for the next chunk (or EOF) before each
    // bounded read. This avoids treating an intermediate partial read as EOF
    // and ensures later chunks are included before UTF-8 decoding. The extra
    // byte is the overflow sentinel; no response-sized intermediate buffer is
    // created.
    val output = ByteArray(maxBytes + 1)
    var totalBytesRead = 0

    try {
        while (totalBytesRead < output.size) {
            // The ByteArray readAvailable overload can report EOF as soon as
            // the channel is closed, even when its final bytes are still
            // buffered. The callback overload consumes the channel's readable
            // buffer directly, so it drains those bytes before EOF is decided.
            val count = channel.readAvailable(min = 1) { buffer ->
                buffer.readAtMostTo(output, totalBytesRead, output.size)
            }
            if (count > 0) {
                totalBytesRead += count
                if (totalBytesRead > maxBytes) {
                    channel.cancel(IOException("Response exceeds size limit"))
                    return null
                }
                continue
            }

            // No bytes are currently readable. Suspend for more data; after
            // closure, make one final callback read to account for bytes that
            // may have arrived in the close/read race.
            if (channel.awaitContent()) continue

            val finalCount = channel.readAvailable(min = 1) { buffer ->
                buffer.readAtMostTo(output, totalBytesRead, output.size)
            }
            if (finalCount <= 0) break

            totalBytesRead += finalCount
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
