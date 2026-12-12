package com.nuvio.app.core.network

import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertIs
import kotlin.test.assertSame

class BoundedImageSourceTest {
    @Test
    fun `accepts exactly the configured byte limit`() = runTest {
        val bytes = ByteArray(8) { it.toByte() }
        val result = readBoundedImageSource(ByteReadChannel(bytes), bytes.size)
        assertContentEquals(bytes, assertIs<BoundedImageSourceRead.Bytes>(result).value)
    }

    @Test
    fun `waits for a chunked image response to reach EOF within the byte limit`() = runTest {
        val channel = ByteChannel(autoFlush = true)
        val bytes = ByteArray(8) { (it + 1).toByte() }
        val writer = launch {
            channel.writeFully(bytes, 0, 3)
            yield()
            channel.writeFully(bytes, 3, bytes.size - 3)
            channel.close()
        }

        val result = readBoundedImageSource(channel, bytes.size)
        assertContentEquals(bytes, assertIs<BoundedImageSourceRead.Bytes>(result).value)
        writer.join()
    }

    @Test
    fun `rejects a response one byte over the limit`() = runTest {
        val result = readBoundedImageSource(ByteReadChannel(ByteArray(9)), 8)
        assertSame(BoundedImageSourceRead.TooLarge, result)
    }

    @Test
    fun `rejects chunked image response when later chunks exceed the byte limit`() = runTest {
        val channel = ByteChannel(autoFlush = true)
        val bytes = ByteArray(9) { (it + 1).toByte() }
        val writer = launch {
            channel.writeFully(bytes, 0, 4)
            yield()
            channel.writeFully(bytes, 4, bytes.size - 4)
            channel.close()
        }

        val result = readBoundedImageSource(channel, 8)
        assertSame(BoundedImageSourceRead.TooLarge, result)
        writer.join()
    }

    @Test
    fun `handles empty responses`() = runTest {
        val result = readBoundedImageSource(ByteReadChannel(ByteArray(0)), 8)
        assertSame(BoundedImageSourceRead.Empty, result)
    }
}
