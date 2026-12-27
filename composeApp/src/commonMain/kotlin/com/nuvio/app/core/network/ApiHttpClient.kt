package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import kotlinx.io.Buffer
import kotlinx.io.IOException
import kotlinx.io.readByteArray

/**
 * Reads a streamed body through EOF, retaining at most [maxBytes] plus one
 * overflow sentinel byte. Null means the body exceeded the configured limit.
 *
 * Ktor's public bounded helpers stop when the channel reports closed, before
 * consuming bytes that may still be buffered. Access the channel's source only
 * in this narrowly scoped helper so buffered bytes are drained before EOF is
 * accepted; never retain more than the configured limit plus the sentinel.
 */
@OptIn(InternalAPI::class)
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }

    val buffered = Buffer()
    var remaining = maxBytes.toLong() + 1L
    try {
        while (remaining > 0L) {
            val source = channel.readBuffer
            if (source.exhausted()) {
                if (channel.isClosedForRead) break
                channel.awaitContent()
                continue
            }

            val count = source.readAtMostTo(buffered, remaining)
            if (count > 0L) {
                remaining -= count
            } else if (channel.isClosedForRead) {
                break
            } else {
                channel.awaitContent()
            }
        }

        channel.closedCause?.let { throw it }
        if (buffered.size > maxBytes.toLong()) {
            channel.cancel(IOException("Response exceeds size limit"))
            return null
        }
        return buffered.readByteArray()
    } catch (cause: Throwable) {
        channel.cancel(cause)
        throw cause
    }
}

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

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
