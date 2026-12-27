@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerChapterReaderTest {
    private val sourceUrl = "https://example.test/fixture.mp4"

    @Test(timeout = 15_000)
    fun shortReadsStillDeliverAllChaptersAndCloseTheSource() = runBlocking {
        val closes = AtomicInteger()
        val opens = AtomicInteger()
        val bytes = box("ftyp", ByteArray(8)) +
            box("moov", box("udta", box("chpl",
                byteArrayOf(0, 0, 0, 0, 2) + chapter(0, "Intro") + chapter(60_000, "Main"),
            )))
        val factory = DataSource.Factory {
            opens.incrementAndGet()
            val delegate = ByteArrayDataSource(bytes)
            object : DataSource by delegate {
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    delegate.read(buffer, offset, minOf(length, 7))

                override fun close() {
                    closes.incrementAndGet()
                    delegate.close()
                }
            }
        }
        assertEquals(
            listOf(PlayerChapter(startMs = 0, title = "Intro"), PlayerChapter(startMs = 60_000, title = "Main")),
            PlayerChapterReader.read(sourceUrl, factory),
        )
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
    }

    @Test(timeout = 15_000)
    fun zeroProgressStopsTheRangeInsteadOfRepeatedlyReading() = runBlocking {
        val reads = AtomicInteger()
        val closes = AtomicInteger()
        val factory = DataSource.Factory {
            val delegate = ByteArrayDataSource(byteArrayOf(0))
            object : DataSource by delegate {
                // Finite legacy control: without the guard there are 129 reads instead of one.
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    if (reads.incrementAndGet() <= 128) 0 else C.RESULT_END_OF_INPUT

                override fun close() {
                    closes.incrementAndGet()
                    delegate.close()
                }
            }
        }
        assertEquals(emptyList(), PlayerChapterReader.read(sourceUrl, factory))
        assertEquals(1, reads.get())
        assertEquals(1, closes.get())
    }

    @Test(timeout = 15_000)
    fun cancellationAfterAnInFlightReadStopsMoreReadsAndClosesTheSource() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val reads = AtomicInteger()
        val closes = AtomicInteger()
        val factory = DataSource.Factory {
            val delegate = ByteArrayDataSource(byteArrayOf(0))
            object : DataSource by delegate {
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (reads.incrementAndGet() != 1) return C.RESULT_END_OF_INPUT
                    started.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                    buffer[offset] = 0
                    return 1
                }

                override fun close() {
                    closes.incrementAndGet()
                    delegate.close()
                }
            }
        }
        val task = async(Dispatchers.Default) { PlayerChapterReader.read(sourceUrl, factory) }
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            task.cancel()
        } finally {
            release.countDown()
        }
        assertFailsWith<CancellationException> { task.await() }
        assertEquals(1, reads.get())
        assertEquals(1, closes.get())
    }

    @Test(timeout = 15_000)
    fun explicitCancellationFromTheSourceIsNotConvertedToMissingChapters() = runBlocking {
        val closes = AtomicInteger()
        val factory = DataSource.Factory {
            val delegate = ByteArrayDataSource(byteArrayOf(0))
            object : DataSource by delegate {
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    throw CancellationException("fixture cancelled")

                override fun close() {
                    closes.incrementAndGet()
                    delegate.close()
                }
            }
        }
        assertFailsWith<CancellationException> { PlayerChapterReader.read(sourceUrl, factory) }
        assertEquals(1, closes.get())
    }

    private fun box(type: String, data: ByteArray): ByteArray =
        ByteBuffer.allocate(8 + data.size).putInt(8 + data.size)
            .put(type.encodeToByteArray()).put(data).array()

    private fun chapter(startMs: Long, title: String): ByteArray {
        val bytes = title.encodeToByteArray()
        return ByteBuffer.allocate(9 + bytes.size).putLong(startMs * 10_000L)
            .put(bytes.size.toByte()).put(bytes).array()
    }
}
