package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.awaitContent
import io.ktor.utils.io.readAvailable
import kotlinx.io.IOException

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

    // readAvailable may return a partial chunk immediately. Await content on
    // every iteration so a producer pause is not mistaken for end-of-response.
    val buffer = ByteArray(maxBytes + 1)
    var totalBytesRead = 0
    while (totalBytesRead < buffer.size && channel.awaitContent()) {
        val bytesRead = channel.readAvailable(
            buffer,
            totalBytesRead,
            buffer.size - totalBytesRead,
        )
        if (bytesRead == -1) break
        if (bytesRead == 0) continue
        totalBytesRead += bytesRead
    }

    if (totalBytesRead > maxBytes) {
        channel.cancel(IOException("Response exceeds size limit"))
        return null
    }

    channel.closedCause?.let { throw it }
    return buffer.copyOf(totalBytesRead)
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
