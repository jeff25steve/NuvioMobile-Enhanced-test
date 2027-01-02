package com.nuvio.app.features.player.aiostreams

import java.nio.ByteBuffer
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import org.junit.Test

class FontNamesBoundsTest {
    private data class NameRecord(
        val platform: Int,
        val id: Int,
        val offset: Int,
        val length: Int,
        val language: Int = 0,
    )

    private fun nameTable(records: List<NameRecord>, strings: ByteArray): ByteArray {
        val storage = 6 + records.size * 12
        require(storage <= 0xffff)
        val buffer = ByteBuffer.allocate(storage + strings.size)
        buffer.putShort(0) // version 0
        buffer.putShort(records.size.toShort())
        buffer.putShort(storage.toShort())
        for (record in records) {
            buffer.putShort(record.platform.toShort())
            buffer.putShort(0) // encoding (unchanged parser derives charset from platform)
            buffer.putShort(record.language.toShort())
            buffer.putShort(record.id.toShort())
            buffer.putShort(record.length.toShort())
            buffer.putShort(record.offset.toShort())
        }
        buffer.put(strings)
        return buffer.array()
    }

    private fun directory(buffer: ByteBuffer, face: Int, table: Int, length: Int) {
        buffer.position(face)
        buffer.putInt(0x00010000).putShort(1).putShort(16).putShort(0).putShort(0)
        buffer.putInt(0x6E616D65).putInt(0).putInt(table).putInt(length)
    }

    private fun single(table: ByteArray, declaredLength: Int = table.size): ByteArray {
        val buffer = ByteBuffer.allocate(28 + table.size)
        directory(buffer, 0, 28, declaredLength)
        buffer.position(28)
        buffer.put(table)
        return buffer.array()
    }

    @Test(timeout = 15_000)
    fun repeatedLargeNameSpanDoesNotLoseExactIndexUnderSmallHeap() {
        // Structurally bounded table: 4,096 references to one 60,000-byte span.
        // Old eager decoding retains >234 MiB of normalized character content.
        // Language values vary to exercise distinct records sharing exactly the same bytes.
        val raw = ByteArray(60_000) { 'A'.code.toByte() }
        val table = nameTable(
            List(4096) { NameRecord(1, 1, 0, raw.size, language = it) },
            raw,
        )
        val indexed = assertNotNull(fontNames(single(table)), "Exact repeated span must remain indexed")
        assertEquals(1, indexed.size)
        assertEquals("a".repeat(raw.size), indexed.single())
    }

    @Test
    fun normalizationSupportedPlatformsIdsAndDuplicateNamesStayExact() {
        val first = " @Family ".toByteArray(Charsets.UTF_16BE)
        val second = "FAMILY".toByteArray(Charsets.ISO_8859_1)
        val third = "Full Name".toByteArray(Charsets.UTF_16BE)
        val fourth = "PostScript".toByteArray(Charsets.ISO_8859_1)
        val raw = first + second + third + fourth
        val records = listOf(
            NameRecord(0, 1, 0, first.size),
            NameRecord(3, 16, 0, first.size),
            NameRecord(1, 1, first.size, second.size),
            NameRecord(3, 4, first.size + second.size, third.size),
            NameRecord(1, 6, first.size + second.size + third.size, fourth.size),
            NameRecord(1, 2, 0, first.size), // unsupported name ID
            NameRecord(2, 1, first.size, second.size), // unsupported platform
        )
        assertEquals(setOf("family", "full name", "postscript"), fontNames(single(nameTable(records, raw))))
    }

    @Test
    fun ttcDistinctFaceDirectoriesUseAbsoluteTableOffsets() {
        val a = nameTable(listOf(NameRecord(1, 1, 0, 5)), "First".encodeToByteArray())
        val b = nameTable(listOf(NameRecord(1, 1, 0, 6)), "Second".encodeToByteArray())
        val faceA = 24
        val faceB = faceA + 28
        val tableA = faceB + 28
        val tableB = tableA + a.size
        val data = ByteBuffer.allocate(tableB + b.size)
        data.putInt(0x74746366).putInt(0x00010000).putInt(3)
            .putInt(faceA).putInt(faceB).putInt(faceA) // same face must not erase the other
        directory(data, faceA, tableA, a.size)
        directory(data, faceB, tableB, b.size)
        data.position(tableA)
        data.put(a).put(b)
        assertEquals(setOf("first", "second"), fontNames(data.array()))
    }

    @Test
    fun namesOutsideDeclaredNameTableCannotBecomeAuthoritativeFilter() {
        val table = nameTable(listOf(NameRecord(1, 1, 0, 5)), "Wrong".encodeToByteArray())
        assertNull(fontNames(single(table, declaredLength = table.size - 5)))
    }

    @Test
    fun truncatedDirectoryAndUnsignedOutOfRangeFaceOffsetRemainUnknown() {
        assertNull(fontNames(byteArrayOf(0, 0, 0, 0)))
        val ttc = ByteBuffer.allocate(16)
        ttc.putInt(0x74746366).putInt(0x00010000).putInt(1).putInt(-1)
        assertNull(fontNames(ttc.array()))
    }

    @Test
    fun noAdmittedNamesReturnsUnknownForLibassFallback() {
        val table = nameTable(listOf(NameRecord(1, 2, 0, 1)), byteArrayOf(65))
        assertNull(fontNames(single(table)))
    }
    @Test
    fun unicodeCjkAndSameSpanDifferentCharsetsRemainDistinct() {
        val raw = "漢字🎬".toByteArray(Charsets.UTF_16BE)
        val table = nameTable(
            listOf(
                NameRecord(3, 1, 0, raw.size),
                NameRecord(0, 4, 0, raw.size),
                NameRecord(1, 6, 0, raw.size),
            ),
            raw,
        )
        val expected = setOf("漢字🎬", fontKey(String(raw, Charsets.ISO_8859_1)))
        assertEquals(2, expected.size)
        assertEquals(expected, fontNames(single(table)))
    }

    @Test
    fun decodedByteBudgetCannotReturnPartialAuthoritativeNameSet() {
        val raw = ByteArray(60_200) { 'A'.code.toByte() }
        val table = nameTable(
            listOf(NameRecord(1, 1, 0, 1)) +
                List(200) { NameRecord(1, 1, it, 60_000, language = it + 1) },
            raw,
        )
        // Unique overlapping spans exceed 8 MiB of decoding work, but the
        // physical source is compact. A partial set could wrongly hide a font.
        assertNull(fontNames(single(table)))
    }

}
