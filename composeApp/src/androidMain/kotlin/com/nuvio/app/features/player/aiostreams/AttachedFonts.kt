package com.nuvio.app.features.player.aiostreams

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException

/**
 * A Matroska file's attached fonts, read on a connection of their own, so the
 * picture doesn't wait behind them: the extractor skips them. They're kept in
 * [dir], for libass to take only those the shown subtitles use. Styled
 * subtitles use the fallback font until they're in.
 */
@OptIn(UnstableApi::class)
internal class AttachedFonts(
    private val source: DataSource.Factory,
    private val uri: Uri,
    /** The Attachments element, or its content when [length] is known. */
    private val position: Long,
    private val length: Long?,
    private val sink: AssSink,
    private val dir: File,
    /** Whether fonts this many bytes in all may be read now, rather than leave the link to playback. */
    private val mayLoad: (Long) -> Boolean,
) {
    @Volatile
    private var closed = false
    private val thread = Thread(::load, "attached-fonts").apply { isDaemon = true }

    fun start() = thread.start()

    fun close() {
        closed = true
        thread.interrupt()
    }

    private fun load() {
        try {
            val content = if (length != null) span(position, length) else content() ?: return
            if (content.length == 0L) return
            // No connection stays open meanwhile, which the server would fill.
            while (!mayLoad(content.length)) {
                if (closed) return
                Thread.sleep(WAIT_MS)
            }
            dir.mkdirs()
            val fonts = read(content) { input ->
                val fonts = mutableListOf<FontFile>()
                while (input.at < content.end) {
                    val id = input.id(content.end)
                    val size = input.size(content.end)
                    val end = input.payloadEnd(size, content.end)
                    if (id == ATTACHED_FILE) file(input, end, fonts.size)?.let(fonts::add) else input.skip(size, content.end)
                }
                fonts
            }
            if (fonts.isNotEmpty() && !closed) sink.fonts(fonts)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (e: Exception) {
            if (!closed) Log.w(TAG, "couldn't read the attached fonts", e)
        }
    }

    private data class Span(val start: Long, val end: Long) {
        val length: Long get() = end - start
    }

    private fun span(start: Long, size: Long): Span {
        if (start < 0L || size < 0L || size > Long.MAX_VALUE - start) {
            throw IOException("Invalid attachment range")
        }
        return Span(start, start + size)
    }

    /** The Attachments element's content, from its header. */
    private fun content(): Span? = read(span(position, HEADER_BYTES)) { input ->
        if (input.id(input.end) != ATTACHMENTS) return@read null
        val size = input.size(input.end)
        span(input.at, size)
    }

    private fun <T> read(range: Span, block: (Input) -> T): T {
        val data = source.createDataSource()
        try {
            data.open(DataSpec.Builder().setUri(uri).setPosition(range.start).setLength(range.length).build())
            return block(Input(data, range.start, range.end))
        } finally {
            runCatching { data.close() }
        }
    }

    /** Saves the attachment if it's a font. */
    private fun file(input: Input, end: Long, index: Int): FontFile? {
        var name: String? = null
        var mime: String? = null
        var bytes: ByteArray? = null
        while (input.at < end) {
            val id = input.id(end)
            val size = input.size(end)
            input.payloadEnd(size, end)
            when (id) {
                FILE_NAME -> name = input.text(size, end)
                FILE_MIME_TYPE -> mime = input.text(size, end)
                FILE_DATA -> {
                    val runtime = Runtime.getRuntime()
                    val limit = attachedFontAllocationLimit(runtime.maxMemory(), runtime.totalMemory(), runtime.freeMemory())
                    if (size > limit && name != null && mime != null && !isFont(name, mime)) {
                        // Only skip data the allocation policy already refuses, with both type hints known.
                        input.skip(size, end)
                        bytes = null
                    } else {
                        bytes = input.bytes(size, end, limit)
                    }
                }
                else -> input.skip(size, end)
            }
        }
        val font = bytes?.takeIf { name != null && isFont(name, mime) } ?: return null
        val file = File(dir, "$index-" + name!!.replace(UNSAFE, "_"))
        file.writeBytes(font)
        return FontFile(file, fontNames(font))
    }

    /** EBML read in order off the connection, until closed. */
    private inner class Input(private val data: DataSource, var at: Long, val end: Long) {
        private val buffer = ByteArray(64 * 1024)
        private var filled = 0
        private var next = 0

        fun id(limit: Long): Long = vint(keepMarker = true, limit = limit)

        fun size(limit: Long): Long = vint(keepMarker = false, limit = limit).also {
            if (it == UNKNOWN_SIZE) throw IOException("an attachment of unknown size")
        }

        fun payloadEnd(size: Long, limit: Long): Long {
            if (limit > end || at > limit || size < 0L || size > limit - at) {
                throw IOException("Attachment exceeds enclosing element")
            }
            return at + size
        }

        fun text(size: Long, limit: Long) = String(bytes(size, limit, MAX_ATTACHMENT_TEXT_BYTES), Charsets.UTF_8).trimEnd('\u0000')

        fun bytes(size: Long, limit: Long, allocationLimit: Long): ByteArray {
            payloadEnd(size, limit)
            if (size > allocationLimit || size > Int.MAX_VALUE) throw IOException("Attachment exceeds safe allocation budget")
            val out = try {
                ByteArray(size.toInt())
            } catch (_: OutOfMemoryError) {
                throw IOException("Unable to allocate attachment bytes")
            }
            var copied = 0
            while (copied < out.size) {
                if (next == filled) fill()
                val n = minOf(out.size - copied, filled - next)
                System.arraycopy(buffer, next, out, copied, n)
                copied += n
                next += n
                at += n
            }
            return out
        }

        fun skip(size: Long, limit: Long) {
            payloadEnd(size, limit)
            var left = size
            while (left > 0) {
                if (next == filled) fill()
                val n = minOf(left, (filled - next).toLong()).toInt()
                next += n
                at += n
                left -= n
            }
        }

        private fun byte(limit: Long): Int {
            if (limit > end || at >= limit) throw EOFException()
            if (next == filled) fill()
            at++
            return buffer[next++].toInt() and 0xFF
        }

        private fun vint(keepMarker: Boolean, limit: Long): Long {
            val first = byte(limit)
            val length = Integer.numberOfLeadingZeros(first) - 23
            if (length !in 1..8) throw IOException("not a Matroska number")
            var value = (if (keepMarker) first else first and (0xFF shr length)).toLong()
            repeat(length - 1) { value = (value shl 8) or byte(limit).toLong() }
            if (!keepMarker && value == (1L shl (7 * length)) - 1) return UNKNOWN_SIZE
            return value
        }

        private fun fill() {
            if (closed) throw InterruptedIOException()
            val request = minOf(buffer.size.toLong(), end - at).toInt()
            if (request <= 0) throw EOFException()
            val n = data.read(buffer, 0, request)
            if (n == C.RESULT_END_OF_INPUT) throw EOFException()
            if (n !in 1..request) throw IOException("Invalid attachment source byte count")
            filled = n
            next = 0
        }
    }

    companion object {
        private const val TAG = "attached-fonts"
        private const val WAIT_MS = 250L
        private const val MAX_ATTACHMENT_TEXT_BYTES = 64L * 1024
        private val UNSAFE = Regex("[^A-Za-z0-9._-]")

        /** An element's id and size. */
        private const val HEADER_BYTES = 12L
        private const val UNKNOWN_SIZE = -1L
        const val ATTACHMENTS = 0x1941A469L
        private const val ATTACHED_FILE = 0x61A7L
        private const val FILE_NAME = 0x466EL
        private const val FILE_MIME_TYPE = 0x4660L
        private const val FILE_DATA = 0x465CL

        fun isFont(name: String, mime: String?) =
            mime?.let { "font" in it || "truetype" in it || "opentype" in it } == true ||
                name.substringAfterLast('.').lowercase() in setOf("ttf", "otf", "ttc", "woff", "woff2")
    }
}

/** Conservative JVM allocation ceiling; actual available memory may still change concurrently. */
internal fun attachedFontAllocationLimit(maxHeapBytes: Long, totalHeapBytes: Long, freeHeapBytes: Long): Long {
    val usedBytes = (totalHeapBytes - freeHeapBytes).coerceAtLeast(0L)
    val reserveBytes = maxOf(16L * 1024 * 1024, maxHeapBytes / 8)
    return minOf(256L * 1024 * 1024, (maxHeapBytes - usedBytes - reserveBytes).coerceAtLeast(0L))
}
