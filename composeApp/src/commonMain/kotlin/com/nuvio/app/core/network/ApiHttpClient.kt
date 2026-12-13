package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.yield
import kotlinx.io.IOException

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Read a streamed body through EOF while retaining at most [maxBytes] plus one
 * overflow sentinel byte. readAvailable() is non-blocking when no bytes are
 * currently buffered, so yield in that case to let the channel producer run.
 *
 * Null means the body exceeded the configured limit.
 */
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }
    val bytes = ByteArray(maxBytes + 1)
    var total = 0
    try {
        while (true) {
            val count = channel.readAvailable(bytes, total, bytes.size - total)
            when {
                count == -1 -> break
                count == 0 -> yield()
                else -> {
                    total += count
                    if (total > maxBytes) {
                        channel.cancel(IOException("Response exceeds size limit"))
                        return null
                    }
                }
            }
        }
        channel.closedCause?.let { throw it }
        return bytes.copyOf(total)
    } catch (cause: Throwable) {
        channel.cancel(cause)
        throw cause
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
