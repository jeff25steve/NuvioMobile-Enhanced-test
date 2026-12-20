import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.io.IOException
/**
 * Reads a streamed body through EOF while retaining at most [maxBytes] plus one
 * overflow sentinel byte. Null means the body exceeded the configured limit.
 *
 * Use ByteReadChannel.readAvailable(ByteArray, ...) rather than inspecting
 * availableForRead/readBuffer: the suspend overload waits for later chunks and
 * drains bytes already buffered when the writer closes.
 */
internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    maxBytes: Int,
): ByteArray? {
    require(maxBytes >= 0 && maxBytes < Int.MAX_VALUE) { "Invalid response size limit" }

    val response = ByteArray(maxBytes + 1)
    var size = 0
    try {
        while (size < response.size) {
            val count = channel.readAvailable(response, size, response.size - size)
            if (count == -1) break
            if (count == 0) continue
            size += count
        }

        channel.closedCause?.let { throw it }
        if (size > maxBytes) {
            channel.cancel(IOException("Response exceeds size limit"))
            return null
        }
        return response.copyOf(size)
    } catch (cause: Throwable) {
        channel.cancel(cause)
        throw cause
    }
}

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

    // Snapshot the currently readable byte count, then read exactly that many
    // bytes through Ktor's packet API. availableForRead obtains the channel's
    // read buffer (moving any flushed bytes into it), including after normal close.
    // This avoids readBuffer(max)/readAvailable()'s closed-state early exit while
    // keeping each read bounded and using only public ByteReadChannel operations.
    val response = Buffer()
    var remaining = maxBytes.toLong() + 1L
    var endOfInput = false
    try {
        while (remaining > 0L) {
            val available = channel.availableForRead
            if (available > 0) {
                val packetSize = minOf(available.toLong(), remaining).toInt()
                if (channel.isClosedForRead) {
                    // Ktor 3.6.2 readPacket checks isClosedForRead before
                    // consuming its read buffer. A normally closed channel can
                    // still hold the producer's final flushed bytes, so drain
                    // that bounded tail with readByte instead.
                    repeat(packetSize) {
                        response.writeByte(channel.readByte())
                    }
                    remaining -= packetSize.toLong()
                } else {
                    val packet = channel.readPacket(packetSize)
                    val count = try {
                        packet.readAtMostTo(response, packetSize.toLong())
                    } finally {
                        packet.close()
                    }
                    if (count != packetSize.toLong()) {
                        throw IOException("Incomplete read from buffered response")
                    }
                    remaining -= count
                }
                continue
            }

            if (endOfInput) break
            if (!channel.awaitContent()) endOfInput = true
        }

        channel.closedCause?.let { throw it }
        if (response.size > maxBytes.toLong()) {
            channel.cancel(IOException("Response exceeds size limit"))
            return null
        }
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
