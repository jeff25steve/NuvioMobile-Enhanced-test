package com.nuvio.app.core.network

import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ApiHttpClientTest {
    @Test
    fun `reads an empty response`() = runTest {
        assertEquals("", readBoundedResponseBody(ByteReadChannel(ByteArray(0)), 0L, 0))
    }

    @Test
    fun `accepts a response exactly at the configured byte limit`() = runTest {
        val body = "Nuvio"
        val bytes = body.encodeToByteArray()
        assertEquals(body, readBoundedResponseBody(ByteReadChannel(bytes), bytes.size.toLong(), bytes.size))
    }

    @Test
    fun `decodes UTF-8 content spanning multiple read segments`() = runTest {
        val body = "a".repeat(8_191) + "é🙂" + "b".repeat(12_000)
        val bytes = body.encodeToByteArray()
        assertEquals(body, readBoundedResponseBody(ByteReadChannel(bytes), bytes.size.toLong(), bytes.size))
    }

    @Test
    fun `waits for all chunks of a streaming response before decoding`() = runTest {
        val channel = ByteChannel(autoFlush = true)
        val body = "first-" + "é🙂" + "-last"
        val bytes = body.encodeToByteArray()
        val writer = launch {
            channel.writeFully(bytes, 0, 7)
            kotlinx.coroutines.yield()
            channel.writeFully(bytes, 7, bytes.size)
            channel.close()
        }

        assertEquals(body, readBoundedResponseBody(channel, null, bytes.size))
        writer.join()
    }

    @Test
    fun `reads all buffered chunks when the producer closes before the consumer starts`() = runTest {
        val channel = ByteChannel(autoFlush = true)
        channel.writeFully("first-".encodeToByteArray())
        channel.writeFully("second".encodeToByteArray())
        channel.close()

        assertEquals("first-second", readBoundedResponseBody(channel, null, 64))
    }

    @Test
    fun `rejects a declared response length over the limit`() = runTest {
        assertFailsWith<IOException> { readBoundedResponseBody(ByteReadChannel("x".encodeToByteArray()), 6L, 5) }
    }

    @Test
    fun `rejects an unknown-length response one byte over the limit`() = runTest {
        assertFailsWith<IOException> { readBoundedResponseBody(ByteReadChannel("123456".encodeToByteArray()), null, 5) }
    }

    @Test
    fun `rejects chunked unknown-length response when later chunks exceed the limit`() = runTest {
        val channel = ByteChannel(autoFlush = true)
        val bytes = "123456".encodeToByteArray()
        val writer = launch {
            channel.writeFully(bytes, 0, 3)
            kotlinx.coroutines.yield()
            channel.writeFully(bytes, 3, bytes.size)
            channel.close()
        }

        assertFailsWith<IOException> { readBoundedResponseBody(channel, null, 5) }
        writer.join()
    }

    @Test
    fun `rejects a chunked body larger than the limit despite a smaller declared length`() = runTest {
        val channel = ByteChannel(autoFlush = true)
        val bytes = "123456".encodeToByteArray()
        val writer = launch {
            channel.writeFully(bytes, 0, 2)
            kotlinx.coroutines.yield()
            channel.writeFully(bytes, 2, bytes.size)
            channel.close()
        }

        assertFailsWith<IOException> { readBoundedResponseBody(channel, 2L, 5) }
        writer.join()
    }

    @Test
    fun `zero byte limit still rejects a non-empty unknown-length response`() = runTest {
        assertFailsWith<IOException> { readBoundedResponseBody(ByteReadChannel(byteArrayOf(1)), null, 0) }
    }

    @Test
    fun `propagates upstream failure after draining buffered response bytes`() = runTest {
        val channel = ByteChannel(autoFlush = true)
        val cause = IOException("upstream failed")
        channel.writeFully("partial".encodeToByteArray())
        channel.cancel(cause)

        val failure = assertFailsWith<IOException> {
            readBoundedResponseBody(channel, null, 64)
        }
        assertEquals("upstream failed", failure.message)
    }

    @Test
    fun `cancellation while waiting for the next chunk is propagated`() = runTest {
        val channel = ByteChannel(autoFlush = true)
        channel.writeFully(byteArrayOf(1, 2, 3))
        assertFailsWith<kotlinx.coroutines.TimeoutCancellationException> {
            withTimeout(25) { readBoundedResponseBody(channel, null, 8) }
        }
    }

    @Test
    fun `overflow sentinel rejects a live stream without waiting for EOF`() = runTest {
        val channel = ByteChannel(autoFlush = true)
        channel.writeFully("123456".encodeToByteArray())
        try {
            withTimeout(25) {
                assertFailsWith<IOException> { readBoundedResponseBody(channel, null, 5) }
            }
        } finally {
            channel.close()
        }
    }
}
