package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import io.ktor.utils.io.readAvailable
import kotlinx.io.*

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Read through EOF or until the single overflow sentinel byte is available.
 * Null means the body exceeded the configured limit.
 */
@OptIn(InternalAPI::class)
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }

    // Drain the channel's buffer before observing closure. Ktor's
    // ByteReadChannel.readAvailable() checks isClosedForRead before consuming
    // buffered bytes, so it can report EOF while the final producer chunk is
    // still waiting in the buffer. awaitContent() is used only after the
    // buffer is empty; then readAtMostTo() consumes the bytes already buffered.
    val output = ByteArray(maxBytes + 1)
    var totalBytesRead = 0

    while (totalBytesRead < output.size) {
        if (channel.readBuffer.exhausted() && !channel.awaitContent()) break

        val count = channel.readBuffer.readAtMostTo(
            output,
            totalBytesRead,
            output.size - totalBytesRead,
        )
        if (count == -1L) break
        if (count == 0L) continue
        totalBytesRead += count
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
