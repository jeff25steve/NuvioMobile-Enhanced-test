package com.nuvio.build

import org.junit.Assert.assertEquals
import org.junit.Test

class KotlinStringLiteralTest {
    @Test
    fun escapesKotlinStringDelimitersAndInterpolation() {
        assertEquals("\"quote: \\\" and dollar: \\\$5\"", "quote: \" and dollar: $5".toKotlinStringLiteral())
    }

    @Test
    fun escapesBackslashesAndLineSeparators() {
        assertEquals("\"C:\\\\Media\\nNext line\\r\\tEnd\"", "C:\\Media\nNext line\r\tEnd".toKotlinStringLiteral())
    }

    @Test
    fun escapesOtherControlCharactersWithoutEmbeddingThemInSource() {
        assertEquals("\"before\\u0000\\u001F\\u007Fafter\"", "before\u0000\u001F\u007Fafter".toKotlinStringLiteral())
    }

    @Test
    fun preservesUnicodeAndEmptyValues() {
        assertEquals("\"映画 🎬 café\"", "映画 🎬 café".toKotlinStringLiteral())
        assertEquals("\"\"", "".toKotlinStringLiteral())
    }
}
