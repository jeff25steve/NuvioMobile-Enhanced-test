package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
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
    while (remaining > 0L) {
        // ByteChannel can flush its final bytes into the pending flush buffer just before
        // close. awaitContent() may return false before those bytes are moved to readBuffer,
        // so always reacquire readBuffer after awaiting and check it before declaring EOF.
        var source = channel.readBuffer
        if (!source.request(1L)) {
            channel.awaitContent(1)
            source = channel.readBuffer
            if (!source.request(1L)) {
                if (channel.isClosedForRead) break
                continue
            }
        }

        val count = source.readAtMostTo(result, remaining)
        if (count < 0L) {
            if (channel.isClosedForRead) break
            continue
        }
        if (count == 0L) continue
        remaining -= count
    }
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
