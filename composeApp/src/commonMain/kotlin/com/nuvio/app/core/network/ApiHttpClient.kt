package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.availableForRead
import io.ktor.utils.io.exhausted
import io.ktor.utils.io.readPacket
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

    // exhausted() checks the channel's buffered source before awaiting more
    // content. This is important when a producer closes while bytes are still
    // buffered: readAvailable/read() can report EOF before draining that data.
    // readPacket consumes exactly the currently buffered byte count (capped by
    // the remaining allowance), and its implementation drains the buffer before
    // observing closure. One extra byte is the overflow sentinel.
    val output = ByteArray(maxBytes + 1)
    var totalBytesRead = 0

    while (totalBytesRead < output.size) {
        if (channel.exhausted()) break

        val count = minOf(channel.availableForRead, output.size - totalBytesRead)
        if (count <= 0) continue

        val chunk = channel.readPacket(count).readByteArray()
        if (chunk.isEmpty()) continue
        chunk.copyInto(output, destinationOffset = totalBytesRead)
        totalBytesRead += chunk.size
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
