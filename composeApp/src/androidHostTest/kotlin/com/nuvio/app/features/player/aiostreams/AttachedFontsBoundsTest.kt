@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player.aiostreams

import android.net.Uri
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AttachedFontsBoundsTest {
    private val uri = Uri.parse("https://fixture.invalid/malformed.mkv")
    private val dataId = byteArrayOf(0x46, 0x5c)
    private val nameId = byteArrayOf(0x46, 0x6e)
    private val mimeId = byteArrayOf(0x46, 0x60)
    private val attachedId = byteArrayOf(0x61, 0xa7.toByte())
    private val attachmentsId = byteArrayOf(0x19, 0x41, 0xa4.toByte(), 0x69)
    private val malformed = byteArrayOf(
        0x61, 0xa7.toByte(), 0x87.toByte(), // AttachedFile content has seven bytes.
        0x46, 0x5c, 0x18, 0x00, 0x00, 0x00, // FILE_DATA claims 128 MiB.
        0x00, // Only one actual content byte remains.
    )

    private data class Outcome(
        val opens: Int,
        val reads: Int,
        val published: List<ByteArray>,
        val stored: List<ByteArray>,
        val uncaught: Throwable?,
    )

    private fun element(id: ByteArray, payload: ByteArray): ByteArray {
        require(payload.size in 0..126)
        return id + byteArrayOf((0x80 or payload.size).toByte()) + payload
    }

    private fun validAttachment(
        bytes: ByteArray,
        dataFirst: Boolean = false,
        name: String = "fixture.ttf",
        mime: String = "application/x-truetype-font",
    ): ByteArray {
        val metadata = element(nameId, name.encodeToByteArray()) +
            element(mimeId, mime.encodeToByteArray()) +
            element(byteArrayOf(0xec.toByte()), byteArrayOf()) // valid zero-length ignorable Void
        val data = element(dataId, bytes)
        return element(attachedId, if (dataFirst) data + metadata else metadata + data)
    }

    private fun runFonts(
        payload: ByteArray,
        position: Long = 0L,
        length: Long? = payload.size.toLong(),
        maxReads: Int = 32,
        readOverride: ((DataSource, ByteArray, Int, Int, Int) -> Int)? = null,
    ): Outcome {
        val directory = Files.createTempDirectory("attached-font-bounds").toFile()
        val opens = AtomicInteger()
        val reads = AtomicInteger()
        val uncaught = AtomicReference<Throwable?>()
        val published = mutableListOf<ByteArray>()
        val source = DataSource.Factory {
            opens.incrementAndGet()
            val upstream = ByteArrayDataSource(payload)
            object : DataSource by upstream {
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    val call = reads.incrementAndGet()
                    // No malformed legacy producer can spin indefinitely in the RED fixture.
                    if (call > maxReads) throw IOException("fixture read guard")
                    return readOverride?.invoke(upstream, buffer, offset, length, call)
                        ?: upstream.read(buffer, offset, length)
                }
            }
        }
        val sink = object : AssSink {
            override fun fonts(fonts: List<FontFile>) {
                fonts.forEach { published += it.file.readBytes() }
            }
            override fun header(track: String, header: ByteArray) = Unit
            override fun line(track: String, startMs: Long, durationMs: Long, line: ByteArray) = Unit
        }
        val fonts = AttachedFonts(source, uri, position, length, sink, directory) { true }
        // Test-only thread join and per-reader uncaught observation; no global handler or production hook.
        val reader = AttachedFonts::class.java.getDeclaredField("thread")
            .apply { isAccessible = true }.get(fonts) as Thread
        reader.uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, error -> uncaught.set(error) }
        try {
            fonts.start()
            reader.join(5_000)
            assertFalse(reader.isAlive, "Attachment reader did not terminate")
            val stored = directory.listFiles().orEmpty().filter(File::isFile).map(File::readBytes)
            return Outcome(opens.get(), reads.get(), published.toList(), stored, uncaught.get())
        } finally {
            fonts.close()
            if (reader.isAlive) reader.join(1_000)
            directory.deleteRecursively()
        }
    }

    private fun elementHeader(id: ByteArray, size: Long): ByteArray {
        val width = (1..8).first { size < (1L shl (7 * it)) - 1 }
        val value = ByteArray(width) { i -> (size ushr (8 * (width - 1 - i))).toByte() }
        value[0] = (value[0].toInt() or (0x80 ushr (width - 1))).toByte()
        return id + value
    }

    private fun virtualOversizedCover(dataFirst: Boolean, duplicateData: Boolean = false): Outcome {
        val gap = 257L * 1024 * 1024 // Above the hard cap on every heap.
        val metadata = element(nameId, "cover.jpg".encodeToByteArray()) +
            element(mimeId, "image/jpeg".encodeToByteArray())
        val priorData = if (duplicateData) element(dataId, byteArrayOf(99)) else byteArrayOf()
        val dataHeader = elementHeader(dataId, gap)
        val uid = element(byteArrayOf(0x46, 0xae.toByte()), byteArrayOf(1))
        val lateMetadata = if (duplicateData) element(nameId, "later.ttf".encodeToByteArray()) else byteArrayOf()
        val attachmentHeader = elementHeader(
            attachedId,
            metadata.size + priorData.size + dataHeader.size + gap + uid.size + lateMetadata.size,
        )
        val prefix = attachmentHeader + (if (dataFirst) byteArrayOf() else metadata) + priorData + dataHeader
        val suffix = (if (dataFirst) metadata else byteArrayOf()) + uid + lateMetadata +
            validAttachment(byteArrayOf(7, 8, 9))
        val gapEnd = prefix.size + gap
        val total = gapEnd + suffix.size
        var position = 0L
        return runFonts(byteArrayOf(0), length = total, maxReads = 5000) { _, buffer, offset, length, _ ->
            if (position == total) {
                -1 // RESULT_END_OF_INPUT
            } else {
                val count = minOf(length.toLong(), total - position).toInt()
                var written = 0
                while (written < count) {
                    val n = when {
                        position < prefix.size -> {
                            val size = minOf(count - written, prefix.size - position.toInt())
                            prefix.copyInto(buffer, offset + written, position.toInt(), position.toInt() + size)
                            size
                        }
                        position < gapEnd -> {
                            val size = minOf((count - written).toLong(), gapEnd - position).toInt()
                            buffer.fill(0, offset + written, offset + written + size)
                            size
                        }
                        else -> {
                            val start = (position - gapEnd).toInt()
                            val size = minOf(count - written, suffix.size - start)
                            suffix.copyInto(buffer, offset + written, start, start + size)
                            size
                        }
                    }
                    position += n
                    written += n
                }
                count
            }
        }
    }

    @Test(timeout = 15_000)
    fun oversizedKnownCoverDoesNotSuppressLaterValidFont() {
        val result = virtualOversizedCover(dataFirst = false)
        assertNull(result.uncaught)
        assertEquals(1, result.opens)
        assertContentEquals(byteArrayOf(7, 8, 9), result.published.single())
        assertContentEquals(byteArrayOf(7, 8, 9), result.stored.single())
    }

    @Test(timeout = 15_000)
    fun oversizedDataBeforeMetadataRemainsFailClosedWhenOverBudget() {
        val result = virtualOversizedCover(dataFirst = true)
        assertNull(result.uncaught)
        assertEquals(1, result.opens)
        assertEquals(1, result.reads)
        assertTrue(result.published.isEmpty())
        assertTrue(result.stored.isEmpty())
    }

    @Test(timeout = 15_000)
    fun skippedDuplicateDataCannotPublishEarlierBytesAsLaterNamedFont() {
        val result = virtualOversizedCover(dataFirst = false, duplicateData = true)
        assertNull(result.uncaught)
        assertEquals(1, result.opens)
        assertContentEquals(byteArrayOf(7, 8, 9), result.published.single())
        assertContentEquals(byteArrayOf(7, 8, 9), result.stored.single())
    }

    @Test(timeout = 15_000)
    fun extensionOrMimeAloneStillIdentifiesFont() {
        val bytes = byteArrayOf(1, 2, 3)
        val result = runFonts(
            validAttachment(bytes, name = "opaque.bin", mime = "application/x-truetype-font") +
                validAttachment(bytes, name = "fixture.ttc", mime = "image/jpeg"),
        )
        assertNull(result.uncaught)
        assertEquals(2, result.published.size)
        assertTrue(result.published.all { it.contentEquals(bytes) })
    }

    @Test(timeout = 15_000)
    fun claimedHugeDataOutsideItsParentCannotAllocateOrReadPastRange() {
        val result = runFonts(malformed)
        // Old exact source on the isolated 64 MiB JVM raises uncaught OutOfMemoryError.
        // On a larger heap, its attempt to consume data beyond the parent still makes a second read.
        assertNull(result.uncaught)
        assertEquals(1, result.opens)
        assertEquals(1, result.reads)
        assertTrue(result.published.isEmpty())
        assertTrue(result.stored.isEmpty())
    }

    @Test(timeout = 15_000)
    fun validAttachmentBeforeMalformedSiblingDoesNotPublishInvalidData() {
        val valid = byteArrayOf(1, 2, 3, 4)
        val result = runFonts(validAttachment(valid) + malformed)
        assertNull(result.uncaught)
        assertEquals(1, result.reads)
        // Preserve the existing all-at-once sink behavior: a failed complete scan does not publish.
        assertTrue(result.published.isEmpty())
        assertEquals(1, result.stored.size)
        assertContentEquals(valid, result.stored.single())
    }

    @Test(timeout = 15_000)
    fun invalidZeroProgressReadCannotSpin() {
        val valid = validAttachment(byteArrayOf(7))
        val result = runFonts(valid, readOverride = { source, buffer, offset, length, call ->
            if (call == 1) source.read(buffer, offset, minOf(length, valid.size - 1)) else 0
        })
        assertNull(result.uncaught)
        assertEquals(2, result.reads)
        assertTrue(result.published.isEmpty())
        assertTrue(result.stored.isEmpty())
    }

    @Test(timeout = 15_000)
    fun oversizedReadCountCannotPublishStaleScratchByte() {
        val valid = validAttachment(byteArrayOf(7))
        val result = runFonts(valid, readOverride = { source, buffer, offset, length, call ->
            if (call == 1) source.read(buffer, offset, minOf(length, valid.size - 1))
            else length + 1
        })
        assertNull(result.uncaught)
        assertEquals(2, result.reads)
        assertTrue(result.published.isEmpty())
        assertTrue(result.stored.isEmpty())
    }

    @Test(timeout = 15_000)
    fun validDataBeforeMetadataAndZeroLengthIgnorableChildRemainSupported() {
        val bytes = byteArrayOf(8, 9, 10, 11)
        val result = runFonts(validAttachment(bytes, dataFirst = true))
        assertNull(result.uncaught)
        assertEquals(1, result.opens)
        assertEquals(1, result.published.size)
        assertContentEquals(bytes, result.published.single())
        assertContentEquals(bytes, result.stored.single())
    }

    @Test(timeout = 15_000)
    fun attachmentHeaderCanResolveItsOwnBoundedContent() {
        val bytes = byteArrayOf(8, 9, 10, 11)
        val result = runFonts(element(attachmentsId, validAttachment(bytes)), length = null)
        assertNull(result.uncaught)
        assertEquals(2, result.opens)
        assertEquals(1, result.published.size)
        assertContentEquals(bytes, result.published.single())
    }

    @Test(timeout = 15_000)
    fun overflowingAttachmentRangeNeverOpensDataSource() {
        val result = runFonts(byteArrayOf(1), position = Long.MAX_VALUE - 4, length = 10)
        assertNull(result.uncaught)
        assertEquals(0, result.opens)
        assertEquals(0, result.reads)
        assertTrue(result.published.isEmpty())
    }
}
