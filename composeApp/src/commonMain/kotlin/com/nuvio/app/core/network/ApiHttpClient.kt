package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import io.ktor.utils.io.core.remaining
import kotlinx.io.Buffer
import kotlinx.io.IOException
import kotlinx.io.readByteArray

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Read a streamed body through EOF while retaining at most [maxBytes] plus one
 * overflow sentinel byte. Await content explicitly before each read: an empty
 * channel buffer is not EOF while its producer is still active.
 *
 * Null means the body exceeded the configured limit.
 */
@OptIn(InternalAPI::class)
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }
    val result = Buffer()
    var remaining = maxBytes.toLong() + 1L

    // Mirror Ktor 3.6.2's own readTo loop. isClosedForRead remains false while
    // Ktor has bytes in its pending flush buffer; accessing readBuffer moves those
    // bytes into the readable buffer before we calculate and consume the next chunk.
    while (!channel.isClosedForRead && remaining > 0L) {
        if (channel.readBuffer.exhausted()) channel.awaitContent()
        val source = channel.readBuffer
        val count = minOf(remaining, source.remaining)
        if (count > 0L) {
            val read = source.readAtMostTo(result, count)
            if (read > 0L) remaining -= read
        }
    }

    channel.closedCause?.let { throw it }
    if (result.size > maxBytes.toLong()) return null
    return result.readByteArray()
}

internal suspend fun readBoundedResponseBody(
    channel: ByteReadChannel,
    contentLength: Long?,
    maxBytes: Int = API_RESPONSE_MAX_BYTES,
): String {
    if (maxBytes < 0 || maxBytes == Int.MAX_VALUE) throw IOException("Invalid response size limit")
    if (contentLength != null && contentLength > maxBytes.toLong()) throw IOException("Response exceeds size limit")
    val response = readBoundedResponseBytes(channel, maxBytes)
        ?: throw IOException("Response exceeds size limit")
    return response.decodeToString()
}
