package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.read
import io.ktor.utils.io.readByte
import kotlinx.io.EOFException
import kotlinx.io.IOException

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

/**
 * Read a streamed body through EOF while retaining at most [maxBytes] plus one
 * overflow sentinel byte. Null means the body exceeded the configured limit.
 */
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }

    // Keep only maxBytes plus one sentinel byte. ByteReadChannel.read is the
    // public suspending reader: unlike readAvailable(min, block), it waits for
    // the next chunk before returning, so a temporarily empty stream is not
    // mistaken for EOF. The callback copies bytes before the channel advances.
    val output = ByteArray(maxBytes + 1)
    var totalBytesRead = 0

    try {
        while (totalBytesRead < output.size) {
            val count = channel.read { source, startIndex, endIndex ->
                val bytesToCopy = (endIndex - startIndex)
                    .coerceAtMost(output.size - totalBytesRead)
                source.copyInto(
                    destination = output,
                    destinationOffset = totalBytesRead,
                    startIndex = startIndex,
                    endIndex = startIndex + bytesToCopy,
                )
                bytesToCopy
            }

            if (count < 0) {
                // Ktor 3.6.2's public bulk read checks isClosedForRead before
                // inspecting its buffer. A producer can close with final bytes
                // still buffered, so drain that tail with readByte(), whose
                // implementation checks the buffer before waiting for EOF.
                while (totalBytesRead < output.size) {
                    val next = try {
                        channel.readByte()
                    } catch (_: EOFException) {
                        break
                    }
                    output[totalBytesRead++] = next
                    if (totalBytesRead > maxBytes) {
                        channel.cancel(IOException("Response exceeds size limit"))
                        return null
                    }
                }
                break
            }
            if (count == 0) {
                throw IOException("Readable channel made no progress")
            }

            totalBytesRead += count
            if (totalBytesRead > maxBytes) {
                channel.cancel(IOException("Response exceeds size limit"))
                return null
            }
        }

        channel.closedCause?.let { throw it }
        return output.copyOf(totalBytesRead)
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
