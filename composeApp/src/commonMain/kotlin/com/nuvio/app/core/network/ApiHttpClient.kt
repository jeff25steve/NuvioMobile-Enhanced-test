package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import kotlinx.io.IOException
import io.ktor.utils.io.readBuffer
import kotlinx.io.readByteArray

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Read a streamed body through EOF, retaining at most [maxBytes] plus one sentinel byte.
 * A single readBuffer(max) may return as soon as the first chunk arrives, not when the
 * producer closes the channel, so bounded response readers must keep consuming chunks.
 * Null means the body exceeded the configured limit.
 */
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }
    // Ktor's readBuffer(max) waits for the requested byte count or channel EOF. This
    // preserves chunked bodies without polling readAvailable while the producer is idle.
    val response = channel.readBuffer(maxBytes.toLong() + 1L)
    try {
        if (response.size > maxBytes.toLong()) return null
        return response.readByteArray()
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
    if (contentLength != null && contentLength > maxBytes.toLong()) throw IOException("Response exceeds size limit")
    val response = readBoundedResponseBytes(channel, maxBytes)
        ?: throw IOException("Response exceeds size limit")
    return response.decodeToString()
}
