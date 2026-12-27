package com.nuvio.app.core.network

import io.ktor.utils.io.ByteReadChannel

internal sealed interface BoundedImageSourceRead {
    data class Bytes(val value: ByteArray) : BoundedImageSourceRead
    data object Empty : BoundedImageSourceRead
    data object TooLarge : BoundedImageSourceRead
}

internal suspend fun readBoundedImageSource(
    channel: ByteReadChannel,
    maxBytes: Int,
): BoundedImageSourceRead {
    require(maxBytes > 0 && maxBytes < Int.MAX_VALUE) {
        "maxBytes must be between 1 and Int.MAX_VALUE - 1"
    }
    val bytes = readBoundedResponseBytes(channel, maxBytes)
        ?: return BoundedImageSourceRead.TooLarge
    return if (bytes.isEmpty()) BoundedImageSourceRead.Empty else BoundedImageSourceRead.Bytes(bytes)
}
