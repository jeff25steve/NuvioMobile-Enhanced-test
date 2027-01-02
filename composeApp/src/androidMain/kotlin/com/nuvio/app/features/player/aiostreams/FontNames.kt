package com.nuvio.app.features.player.aiostreams

import java.nio.ByteBuffer

/**
 * The names libass matches a script's font against: each face's family, full,
 * PostScript and typographic family names, lowercased. Null where the font
 * can't be read or its complete name index cannot be bounded safely.
 */
internal fun fontNames(data: ByteArray): Set<String>? = runCatching {
    FontNameIndex(ByteBuffer.wrap(data)).read()
}.getOrNull()

/** A name as libass compares it: a vertical font's `@` dropped, case ignored. */
internal fun fontKey(name: String) = name.trim().removePrefix("@").lowercase()

/** Index metadata only; unknown names retain libass's existing fallback admission. */
private class FontNameIndex(private val buffer: ByteBuffer) {
    private val end = buffer.limit()
    private val names = linkedSetOf<String>()
    private val faces = HashSet<Int>()
    private val spans = HashSet<Long>()
    private var remainingVisits = MAX_METADATA_VISITS
    private var remainingBytes = MAX_DECODE_BYTES

    fun read(): Set<String>? {
        if (buffer.getInt(0) == TTC) {
            val count = buffer.getInt(8)
            visit(count)
            spanEnd(12, count.toLong() * 4, end)
            repeat(count) { readFace(buffer.getInt(12 + it * 4)) }
        } else {
            readFace(0)
        }
        return names.takeIf { it.isNotEmpty() }
    }

    private fun readFace(face: Int) {
        if (face in faces) return
        require(faces.size < MAX_DISTINCT_FACES)
        faces.add(face)
        val directory = spanEnd(face, 12, end)
        val tables = unsignedShort(face + 4)
        visit(tables)
        spanEnd(directory, tables.toLong() * 16, end)
        for (i in 0 until tables) {
            val record = directory + i * 16
            if (buffer.getInt(record) == NAME) {
                val table = buffer.getInt(record + 8)
                val tableEnd = spanEnd(table, buffer.getInt(record + 12).toLong(), end)
                readNames(table, tableEnd)
                return
            }
        }
    }

    private fun readNames(table: Int, tableEnd: Int) {
        val records = spanEnd(table, 6, tableEnd)
        val count = unsignedShort(table + 2)
        visit(count)
        val recordsEnd = spanEnd(records, count.toLong() * 12, tableEnd)
        val storage = spanEnd(table, unsignedShort(table + 4).toLong(), tableEnd)
        require(storage >= recordsEnd)
        for (i in 0 until count) {
            val record = records + i * 12
            val id = buffer.getShort(record + 6).toInt()
            if (id !in NAME_IDS) continue
            val length = unsignedShort(record + 8)
            val start = spanEnd(storage, unsignedShort(record + 10).toLong(), tableEnd)
            spanEnd(start, length.toLong(), tableEnd)
            val charset = when (buffer.getShort(record).toInt()) {
                0, 3 -> Charsets.UTF_16BE
                1 -> Charsets.ISO_8859_1
                else -> continue
            }
            // Exact byte range and charset determine the normalized name, regardless of record ID.
            val key = (start.toLong() shl 17) or (length.toLong() shl 1) or
                (if (charset == Charsets.ISO_8859_1) 1L else 0L)
            if (key in spans) continue
            require(spans.size < MAX_DISTINCT_SPANS && length <= remainingBytes)
            spans.add(key)
            remainingBytes -= length
            val bytes = ByteArray(length).also { buffer.duplicate().apply { position(start) }.get(it) }
            fontKey(String(bytes, charset)).takeIf { it.isNotEmpty() }?.let(names::add)
        }
    }

    private fun visit(count: Int) {
        require(count in 0..remainingVisits)
        remainingVisits -= count
    }

    private fun unsignedShort(at: Int): Int = buffer.getShort(at).toInt() and 0xFFFF

    private fun spanEnd(start: Int, length: Long, limit: Int): Int {
        require(start in 0..limit && length >= 0 && length <= (limit - start).toLong())
        return start + length.toInt()
    }
}

private const val TTC = 0x74746366
private const val NAME = 0x6E616D65
private val NAME_IDS = setOf(1, 4, 6, 16)

// Per-index work bounds, independent of the font's glyph-data size. Exhaustion returns
// unknown rather than a partial set that could wrongly exclude a font from libass.
private const val MAX_METADATA_VISITS = 1_000_000
private const val MAX_DISTINCT_FACES = 16_384
private const val MAX_DISTINCT_SPANS = 65_536
private const val MAX_DECODE_BYTES = 8 * 1024 * 1024
