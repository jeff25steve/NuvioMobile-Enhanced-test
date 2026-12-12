package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import kotlinx.io.IOException
import io.ktor.utils.io.readAvailable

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
    val bytes = ByteArray(maxBytes + 1)
    var total = 0
    while (true) {
        val read = channel.readAvailable(bytes, total, bytes.size - total)
        if (read == -1) break
        if (read == 0) continue
        total += read
        if (total > maxBytes) return null
    }
    return bytes.copyOf(total)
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
