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

    // Drain readable bytes before checking isClosedForRead: a producer can close
    // immediately after its final write while those bytes are still buffered.
    // Checking closure in the loop condition would silently drop that final chunk.
    while (remaining > 0L) {
        val source = channel.readBuffer
        if (!source.exhausted()) {
            val count = minOf(remaining, source.remaining)
            val read = source.readAtMostTo(result, count)
            if (read > 0L) {
                remaining -= read
                continue
            }
        }

        if (channel.isClosedForRead) break
        channel.awaitContent()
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
