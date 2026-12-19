package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.availableForRead
import io.ktor.utils.io.readPacket
import kotlinx.io.Buffer
import kotlinx.io.IOException
import kotlinx.io.readByteArray

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Reads a streamed body through EOF while retaining at most [maxBytes] plus one
 * overflow sentinel byte. Null means the body exceeded the configured limit.
 */
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }

    // Use Ktor's suspending readAvailable loop rather than inspecting its
    // internal read buffer. Each call consumes the next available chunk and
    // returns -1 only after the channel reaches EOF, including when the
    // producer has already closed the channel with buffered chunks remaining.
    // The destination is capped at maxBytes + 1 so the extra byte is an
    // overflow sentinel and the response is never buffered beyond that bound.
    val response = Buffer()
    val buffer = ByteArray(minOf(8 * 1024, maxBytes + 1))
    try {
        while (true) {
            val count = channel.readAvailable(buffer)
            if (count == -1) break
            if (count == 0) continue

            response.write(buffer, 0, count)
            if (response.size > maxBytes.toLong()) {
                channel.cancel(IOException("Response exceeds size limit"))
                return null
            }
        }

        channel.closedCause?.let { throw it }
        return response.readByteArray()
    } catch (cause: Throwable) {
        channel.cancel(cause)
        throw cause
    } finally {
        response.close()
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
