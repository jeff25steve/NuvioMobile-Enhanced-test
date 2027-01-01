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

    @Test(timeout = 15_000)
    fun mp4ChapterChildCannotReadBeyondDeclaredMoov() = runBlocking {
        val udta = box("udta", box("chpl",
            byteArrayOf(0, 0, 0, 0, 2) + chapter(0, "Intro") + chapter(60_000, "Main"),
        ))
        val ftyp = box("ftyp", ByteArray(8))
        val legitimate = ftyp + box("moov", udta)
        assertEquals(expectedChapters(), readBytes(legitimate))
        // The entire udta header fits in moov, but its chapter body belongs outside it.
        val malformed = ftyp + ByteBuffer.allocate(8).putInt(16).put("moov".encodeToByteArray()).array() + udta
        assertEquals(emptyList(), readBytes(malformed))
    }

    @Test(timeout = 15_000)
    fun matroskaChapterChildCannotReadBeyondDeclaredSegment() = runBlocking {
        val header = ebml(0x1A45DFA3, ByteArray(0))
        val chapters = matroskaChapters()
        assertEquals(expectedChapters(), readBytes(header + ebml(0x18538067, chapters)))
        assertEquals(expectedChapters(), readBytes(header + ebmlId(0x18538067) + byteArrayOf(0xff.toByte()) + chapters))
        val childHeaderSize = chapters.size - matroskaChapterBody().size
        // The chapter header is inside the Segment; the declared body extends out of it.
        val malformed = header + ebmlId(0x18538067) + ebmlSize(childHeaderSize) + chapters
        assertEquals(emptyList(), readBytes(malformed))
    }

    @Test(timeout = 15_000)
    fun seekHeadCannotFetchChapterTargetOutsideSegmentButValidTargetWorks() = runBlocking {
        val header = ebml(0x1A45DFA3, ByteArray(0))
        val chapters = matroskaChapters()
        val cluster = ebml(0x1F43B675, ByteArray(0))
        val relative = seekHead(0L).size + cluster.size
        val inSegment = seekHead(relative.toLong()) + cluster + chapters
        assertEquals(expectedChapters(), readBytes(header + ebml(0x18538067, inSegment)))

        // An apparent Chapters element lies in a physically present later range,
        // beyond the declared Segment. Its SeekPosition must not authorize a new fetch.
        val farTarget = 256 * 1024
        val declared = seekHead(farTarget.toLong()) + cluster
        val malformed = header + ebmlId(0x18538067) + ebmlSize(declared.size) +
            declared + ByteArray(farTarget - declared.size) + chapters
        val opens = AtomicInteger()
        assertEquals(emptyList(), readBytes(malformed, opens))
        assertEquals(1, opens.get())
    }

    @Test(timeout = 15_000)
    fun seekPositionMustBeAnUnsignedIntegerWithoutTruncation() = runBlocking {
        val farTarget = 256 * 1024
        val position = ByteBuffer.allocate(8).putLong(farTarget.toLong()).array()
        val seekId = ebml(0x53AB, ebmlId(0x1043A770))
        val legitimate = ebml(0x114D9B74, ebml(0x4DBB, seekId + ebml(0x53AC, position)))
        val validOpens = AtomicInteger()
        assertEquals(expectedChapters(), readBytes(inSegmentFarSeek(legitimate, farTarget), validOpens))
        assertEquals(2, validOpens.get())

        val malformed = ebml(0x114D9B74, ebml(0x4DBB, seekId + ebml(0x53AC, position + byteArrayOf(1))))
        val invalidOpens = AtomicInteger()
        assertEquals(emptyList(), readBytes(inSegmentFarSeek(malformed, farTarget), invalidOpens))
        assertEquals(1, invalidOpens.get())
    }

    @Test(timeout = 15_000)
    fun seekIdHasExactWidthAndNeitherRequiredFieldMayBeRepeated() = runBlocking {
        val farTarget = 256 * 1024
        val id = ebmlId(0x1043A770)
        val position = ByteBuffer.allocate(8).putLong(farTarget.toLong()).array()
        val validId = ebml(0x53AB, id)
        val validPosition = ebml(0x53AC, position)
        val validEntry = ebml(0x4DBB, validId + validPosition)
        // EBML permits a zero-width unsigned integer to represent zero. An unrelated
        // valid Seek entry must not prevent a subsequent Chapters entry from working.
        val zeroPositionEntry = ebml(0x4DBB, ebml(0x53AB, ebmlId(0x114D9B74)) + ebml(0x53AC, ByteArray(0)))
        val validOpens = AtomicInteger()
        assertEquals(
            expectedChapters(),
            readBytes(inSegmentFarSeek(ebml(0x114D9B74, zeroPositionEntry + validEntry), farTarget), validOpens),
        )
        assertEquals(2, validOpens.get())

        val invalidFields = listOf(
            ebml(0x53AB, byteArrayOf(0) + id) + validPosition,
            validId + validId + validPosition,
            validId + validPosition + validPosition,
            validId + ebml(0x53AC, position + byteArrayOf(1)) + validPosition,
            ebml(0x53AB, byteArrayOf(0) + id) + validId + validPosition,
            // A truncated duplicate field must not leave the earlier valid pair authoritative.
            validId + validPosition + ebmlId(0x53AC) + ebmlSize(9) + byteArrayOf(1),
        )
        invalidFields.forEachIndexed { index, fields ->
            val opens = AtomicInteger()
            val seekHead = ebml(0x114D9B74, ebml(0x4DBB, fields))
            assertEquals(emptyList(), readBytes(inSegmentFarSeek(seekHead, farTarget), opens), "variant=$index")
            assertEquals(1, opens.get(), "variant=$index")
        }

        // A separate well-formed entry still provides authority after an invalid one.
        val validAfterInvalid = ebml(0x114D9B74, ebml(0x4DBB, invalidFields.first()) + validEntry)
        val recoveredOpens = AtomicInteger()
        assertEquals(expectedChapters(), readBytes(inSegmentFarSeek(validAfterInvalid, farTarget), recoveredOpens))
        assertEquals(2, recoveredOpens.get())
    }

    private fun inSegmentFarSeek(seekHead: ByteArray, target: Int): ByteArray {
        val prefix = seekHead + ebml(0x1F43B675, ByteArray(0))
        // At this controlled target, a Void element uses a 1-byte ID and 3-byte size.
        val padding = ebml(0xEC, ByteArray(target - prefix.size - 4))
        check(prefix.size + padding.size == target)
        return ebml(0x1A45DFA3, ByteArray(0)) + ebml(0x18538067, prefix + padding + matroskaChapters())
    }

    private fun expectedChapters() = listOf(
        PlayerChapter(startMs = 0, title = "Intro"),
        PlayerChapter(startMs = 60_000, title = "Main"),
    )

    private suspend fun readBytes(bytes: ByteArray, opens: AtomicInteger = AtomicInteger()) =
        PlayerChapterReader.read(sourceUrl, DataSource.Factory {
            opens.incrementAndGet()
            ByteArrayDataSource(bytes)
        })

    private fun matroskaChapterBody(): ByteArray =
        ebml(0x45B9, matroskaAtom(0, "Intro") + matroskaAtom(60_000, "Main"))

    private fun matroskaChapters(): ByteArray = ebml(0x1043A770, matroskaChapterBody())

    private fun matroskaAtom(startMs: Long, name: String): ByteArray =
        ebml(
            0xB6,
            ebml(0x91, ByteBuffer.allocate(8).putLong(startMs * 1_000_000L).array()) +
                ebml(0x80, ebml(0x85, name.encodeToByteArray())),
        )

    private fun seekHead(relativePosition: Long): ByteArray =
        ebml(
            0x114D9B74,
            ebml(
                0x4DBB,
                ebml(0x53AB, ebmlId(0x1043A770)) +
                    ebml(0x53AC, ByteBuffer.allocate(8).putLong(relativePosition).array()),
            ),
        )

    private fun ebml(id: Long, body: ByteArray): ByteArray = ebmlId(id) + ebmlSize(body.size) + body

    private fun ebmlId(id: Long): ByteArray {
        val bytes = ByteBuffer.allocate(8).putLong(id).array()
        return bytes.dropWhile { it == 0.toByte() }.toByteArray()
    }

    private fun ebmlSize(size: Int): ByteArray {
        val length = (1..4).first { size.toLong() < (1L shl (7 * it)) - 1L }
        val value = size.toLong() or (1L shl (7 * length))
        return ByteBuffer.allocate(8).putLong(value).array().takeLast(length).toByteArray()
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
