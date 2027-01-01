@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player.aiostreams

import androidx.media3.common.ParserException
import java.io.ByteArrayOutputStream
import java.lang.reflect.InvocationTargetException
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MatroskaInflationBoundsTest {
    private val header = byteArrayOf(0x81.toByte(), 0, 0, 0)
    private val clazz = Class.forName("com.nuvio.app.features.player.aiostreams.Matroska")
    private val target = clazz.getDeclaredConstructor(Function2::class.java)
        .apply { isAccessible = true }
        .newInstance({ _: Long, _: Long? -> Unit })
    private val bounded = clazz.getDeclaredMethod("inflated", ByteArray::class.java, Long::class.javaPrimitiveType)
        .apply { isAccessible = true }
    private val begin = clazz.getDeclaredMethod("startTaking", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
        .apply { isAccessible = true }
    private val sizeField = clazz.getDeclaredField("takeSize").apply { isAccessible = true }
    private val dataField = clazz.getDeclaredField("takeData").apply { isAccessible = true }

    private fun inflate(block: ByteArray, limit: Long): ByteArray = try {
        bounded.invoke(target, block, limit) as ByteArray
    } catch (error: InvocationTargetException) {
        throw error.cause ?: error
    }

    private fun block(payload: ByteArray, dictionary: ByteArray? = null): ByteArray {
        val output = ByteArrayOutputStream()
        output.write(header)
        val deflater = Deflater()
        try {
            dictionary?.let(deflater::setDictionary)
            DeflaterOutputStream(output, deflater).use { it.write(payload) }
        } finally {
            deflater.end()
        }
        return output.toByteArray()
    }

    private fun rejection(block: ByteArray, limit: Long): ParserException =
        assertIs<ParserException>(runCatching { inflate(block, limit) }.exceptionOrNull())

    @Test
    fun exactOutputBudgetIncludesHeaderAndAcceptsFullChunksAndTrailer() {
        for (size in listOf(0, 1, 8191, 8192, 8193, 16_384, 25_003)) {
            val payload = ByteArray(size) { (it * 31).toByte() }
            val compressed = block(payload)
            val limit = (header.size + size).toLong()
            assertContentEquals(header + payload, inflate(compressed, limit))
            assertFalse(rejection(compressed, limit - 1).contentIsMalformed, "Memory policy is not malformed content")
        }
    }

    @Test
    fun compactExpansionAboveExplicitBudgetDoesNotReturnPartialFrame() {
        val payload = ByteArray(32_768)
        val compressed = block(payload)
        assertTrue(compressed.size < 256)
        assertFalse(rejection(compressed, 4096).contentIsMalformed)
        assertContentEquals(header + payload, inflate(compressed, 32_772))
    }

    @Test
    fun genuinelyMalformedAndLacedBlocksKeepTheirErrorClass() {
        val compressed = block(ByteArray(100) { 3 })
        assertTrue(rejection(byteArrayOf(), 4096).contentIsMalformed)
        assertTrue(rejection(compressed.copyOf().apply { this[3] = 2 }, 4096).contentIsMalformed)
        assertTrue(rejection(compressed.copyOf(compressed.size - 2), 4096).contentIsMalformed)
        val dictionary = "test-dictionary".encodeToByteArray()
        assertTrue(rejection(block(dictionary, dictionary), 4096).contentIsMalformed)
    }

    private fun startTaking(size: Int, keep: Boolean) {
        try {
            begin.invoke(target, size, keep)
        } catch (error: InvocationTargetException) {
            throw error.cause ?: error
        }
    }

    @Test
    fun malformedNegativeSizeCannotChangeReadState() {
        assertTrue(assertIs<ParserException>(runCatching { startTaking(-1, true) }.exceptionOrNull()).contentIsMalformed)
        assertEquals(-1, sizeField.getInt(target))
        assertNull(dataField.get(target))
    }

    @Test
    fun skippedBlockNeverAllocatesAndSmallCompressedBlockStillDoes() {
        startTaking(Int.MAX_VALUE, false)
        assertEquals(Int.MAX_VALUE, sizeField.getInt(target))
        assertNull(dataField.get(target))
        startTaking(32, true)
        assertEquals(32, sizeField.getInt(target))
        assertEquals(32, (dataField.get(target) as ByteArray).size)
    }
}
