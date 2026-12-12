package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.awaitContent
import io.ktor.utils.io.readAvailable
import kotlinx.io.IOException

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Read a streamed body through EOF while retaining at most [maxBytes] plus one
 * overflow sentinel byte. Await content explicitly before each read: an empty
 * channel buffer is not EOF while its producer is still active.
 *
 * Null means the body exceeded the configured limit.
 */
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }
    val bounded = ByteArray(maxBytes + 1)
    var offset = 0
    while (offset < bounded.size) {
        if (!channel.awaitContent(1)) break
        val count = channel.readAvailable(bounded, offset, bounded.size - offset)
        if (count < 0) break
        if (count == 0) continue
        offset += count
    }
    if (offset > maxBytes) return null
    return bounded.copyOf(offset)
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
