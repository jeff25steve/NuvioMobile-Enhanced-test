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

    // The byte-array readAvailable overload returns -1 as soon as the channel
    // is closed, even when its read buffer still contains the producer's final
    // flushed bytes. The buffer callback overload instead gates on available
    // bytes, so it can drain that tail after close. awaitContent is used only
    // when the callback reports an empty buffer.
    val output = ByteArray(maxBytes + 1)
    var totalBytesRead = 0

    try {
        while (totalBytesRead < output.size) {
            val count = channel.readAvailable(min = 1) { buffer ->
                buffer.readAtMostTo(
                    output,
                    startIndex = totalBytesRead,
                    endIndex = output.size,
                )
            }

            if (count < 0) {
                // A closed channel may still have readable bytes buffered.
                // Recheck the public availableForRead count before declaring
                // EOF; awaitContent suspends while an open channel is empty.
                if (!channel.awaitContent() && channel.availableForRead == 0) break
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
