package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import io.ktor.utils.io.exhausted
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

    // Ktor's exhausted() waits when the buffer is empty, then rechecks the
    // buffer after the wait. This is important when close races with the
    // final write: EOF is true only when no buffered bytes remain.
    val output = ByteArray(maxBytes + 1)
    var totalBytesRead = 0

    while (totalBytesRead < output.size && !channel.exhausted()) {
        val count = channel.readBuffer.readAtMostTo(
            output,
            totalBytesRead,
            output.size,
        )
        check(count > 0) {
            "Ktor reported readable content without bytes in the channel buffer"
        }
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
