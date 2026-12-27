package com.nuvio.app.features.livetv

import java.io.EOFException
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

internal actual fun readLiveTvGzip(bytes: ByteArray, maxOutputBytes: Int, consume: (String) -> Unit) {
    GZIPInputStream(bytes.inputStream(), 64 * 1024).use { gzip ->
        // The cap is on inflated bytes, before UTF-8 decoding or reader lookahead.
        val reader = LimitedGuideStream(gzip, maxOutputBytes).reader(Charsets.UTF_8)
        val buffer = CharArray(32 * 1024)
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            consume(buffer.concatToString(0, count))
        }
    }
}

private class LimitedGuideStream(input: InputStream, private var remaining: Int) : FilterInputStream(input) {
    override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining <= 0) return -1
        val count = try {
            super.read(bytes, offset, minOf(length, remaining))
        } catch (_: EOFException) {
            // As before, keep complete listings from a truncated download.
            -1
        }
        if (count > 0) remaining -= count else remaining = 0
        return count
    }

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
    }
}
