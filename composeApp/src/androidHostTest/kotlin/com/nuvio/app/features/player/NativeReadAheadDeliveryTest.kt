@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NativeReadAheadDeliveryTest {
    private val data = ByteArray(100_003) { (it * 31).toByte() }
    private val spec = DataSpec.Builder().setUri("https://example.com/video.mp4").build()

    private fun drain(source: DataSource) {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(787)
        while (true) {
            val count = source.read(buffer, 3, 781)
            if (count == C.RESULT_END_OF_INPUT) break
            assertTrue(count in 1..781)
            output.write(buffer, 3, count)
        }
        assertContentEquals(data, output.toByteArray())
    }

    @Test(timeout = 15000)
    fun closeReleasesQueuedMappingsWhileUpstreamReadIsStillBlocked() {
        val input = ByteArrayDataSource(data)
        val blocked = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val returned = CountDownLatch(1)
        val releases = AtomicInteger()
        val upstream = object : DataSource by input {
            var first = true

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (first) {
                    first = false
                    return input.read(buffer, offset, minOf(length, 1024))
                }
                blocked.countDown()
                try {
                    check(resume.await(10, TimeUnit.SECONDS))
                    buffer[offset] = 7
                    return 1
                } finally {
                    returned.countDown()
                }
            }
        }
        val budget = NativeReadAheadMemoryBudget(65536, { false })
        var mapped: ByteBuffer? = null
        val source = NativeReadAheadDataSource(upstream, budget, File(".")) { _, size ->
            NativeBlock(ByteBuffer.allocate(size).also { mapped = it }) { releases.incrementAndGet() }
        }
        try {
            source.open(spec)
            assertTrue(blocked.await(5, TimeUnit.SECONDS))
            assertEquals(65536L, budget.reservedBytes)
            source.close()
            assertEquals(0L, budget.reservedBytes)
            assertEquals(1, releases.get())
            // With the old producer still blocked, a sibling must have the entire budget.
            budget.openWindow().use { sibling ->
                assertNotNull(sibling.reserve(65536)).close()
            }
        } finally {
            resume.countDown()
            source.close()
        }
        assertTrue(returned.await(5, TimeUnit.SECONDS))
        assertEquals(1, releases.get())
        // Heap-backed test mapping lets us verify the late scratch byte never reaches its old tail.
        assertEquals(0.toByte(), assertNotNull(mapped).get(1024))
    }


    @Test(timeout = 15000)
    fun lateReaderDrainsWhileFirstReaderIsPausedWithAllCapacity() {
        val budget = NativeReadAheadMemoryBudget(32768, { false })
        val allocated = CountDownLatch(1)
        val paused = NativeReadAheadDataSource(ByteArrayDataSource(data), budget, File(".")) { _, size ->
            allocated.countDown()
            NativeBlock(ByteBuffer.allocate(size)) {}
        }
        val active = NativeReadAheadDataSource(ByteArrayDataSource(data), budget, File(".")) { _, _ ->
            throw AssertionError("reserved memory was already in use")
        }
        try {
            paused.open(spec)
            assertTrue(allocated.await(5, TimeUnit.SECONDS))
            active.open(spec)
            drain(active)
            assertEquals(32768L, budget.reservedBytes)
            drain(paused)
        } finally {
            active.close()
            paused.close()
        }
        assertEquals(0L, budget.reservedBytes)
    }

    @Test(timeout = 15000)
    fun exhaustedSiblingCannotBlockDeliveryOrCorruptShortReads() {
        val budget = NativeReadAheadMemoryBudget(65536, { false })
        val sibling = budget.openWindow()
        val occupied = assertNotNull(sibling.reserve(65536))
        val allocations = AtomicInteger()
        val releases = AtomicInteger()
        val source = NativeReadAheadDataSource(ByteArrayDataSource(data), budget, File(".")) { _, size ->
            allocations.incrementAndGet()
            NativeBlock(ByteBuffer.allocate(size)) { releases.incrementAndGet() }
        }
        try {
            source.open(spec)
            drain(source)
        } finally {
            source.close()
            occupied.close()
            sibling.close()
        }
        assertEquals(0, allocations.get())
        repeat(5) {
            try {
                source.open(spec)
                drain(source)
            } finally {
                source.close()
            }
            assertEquals(0L, budget.reservedBytes)
            assertEquals(allocations.get(), releases.get())
        }
        assertTrue(allocations.get() > 0)
    }

    @Test(timeout = 15000)
    fun failedMappingPreservesBytesAlreadyReadAndStopsRetrying() {
        val budget = NativeReadAheadMemoryBudget(65536, { false })
        val attempts = AtomicInteger()
        val source = NativeReadAheadDataSource(ByteArrayDataSource(data), budget, File(".")) { _, _ ->
            attempts.incrementAndGet()
            throw IOException("mapping unavailable")
        }
        try {
            source.open(spec)
            drain(source)
            assertEquals(1, attempts.get())
            assertEquals(0L, budget.reservedBytes)
        } finally {
            source.close()
        }
    }

    @Test(timeout = 15000)
    fun closeWakesProducerWithFullQueueAndReturnsLease() {
        val budget = NativeReadAheadMemoryBudget(4096, { false })
        val allocated = CountDownLatch(1)
        val released = CountDownLatch(1)
        val source = NativeReadAheadDataSource(ByteArrayDataSource(data), budget, File(".")) { _, size ->
            allocated.countDown()
            NativeBlock(ByteBuffer.allocate(size)) { released.countDown() }
        }
        try {
            source.open(spec)
            assertTrue(allocated.await(5, TimeUnit.SECONDS))
        } finally {
            source.close()
        }
        assertTrue(released.await(5, TimeUnit.SECONDS))
        assertEquals(0L, budget.reservedBytes)
    }

    @Test(timeout = 15000)
    fun upstreamFailureFollowsQueuedBytes() {
        val input = ByteArrayDataSource(data)
        val upstream = object : DataSource by input {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val count = input.read(buffer, offset, length)
                if (count == C.RESULT_END_OF_INPUT) throw IOException("upstream")
                return count
            }
        }
        val budget = NativeReadAheadMemoryBudget(65536, { false })
        val source = NativeReadAheadDataSource(upstream, budget, File(".")) { _, size ->
            NativeBlock(ByteBuffer.allocate(size)) {}
        }
        try {
            source.open(spec)
            val actual = ByteArray(data.size)
            var cursor = 0
            while (cursor < actual.size) {
                val count = source.read(actual, cursor, actual.size - cursor)
                assertTrue(count > 0)
                cursor += count
            }
            assertContentEquals(data, actual)
            assertEquals("upstream", assertFailsWith<IOException> { source.read(actual, 0, 1) }.message)
        } finally {
            source.close()
        }
        assertEquals(0L, budget.reservedBytes)
    }

    @Test(timeout = 15000)
    fun invalidNonProgressReadEndsProducerWithoutSpinningOrReturningEof() {
        for (invalid in listOf(0, -2)) {
            val input = ByteArrayDataSource(data)
            val calls = AtomicInteger()
            val upstream = object : DataSource by input {
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    // Finite guard keeps the old hot-loop RED deterministic.
                    if (calls.incrementAndGet() > 128) throw IOException("fixture read guard")
                    return invalid
                }
            }
            val budget = NativeReadAheadMemoryBudget(4096, { false })
            val allocations = AtomicInteger()
            val source = NativeReadAheadDataSource(upstream, budget, File(".")) { _, _ ->
                allocations.incrementAndGet()
                throw AssertionError("an invalid read must not allocate a native block")
            }
            try {
                source.open(spec)
                val output = ByteArray(17) { 0x55 }
                val failure = assertFailsWith<IOException> { source.read(output, 0, output.size) }
                assertEquals("Invalid read-ahead upstream byte count", failure.message)
                assertEquals(1, calls.get(), "invalid read must not be repeated")
                assertEquals(0, allocations.get())
                assertContentEquals(ByteArray(17) { 0x55 }, output)
            } finally {
                source.close()
            }
            assertEquals(0L, budget.reservedBytes)
        }
    }

    @Test(timeout = 15000)
    fun oversizedUpstreamCountDrainsOnlyValidPrefixThenFailsWithoutPublishingScratchTail() {
        val input = ByteArrayDataSource(data)
        val calls = AtomicInteger()
        val upstream = object : DataSource by input {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                when (calls.incrementAndGet()) {
                    1 -> input.read(buffer, offset, minOf(length, 13))
                    2 -> {
                        buffer[offset] = 0x7f
                        // Deliberately write only one byte while claiming more than
                        // the requested length. Nothing from this read is admissible.
                        length + 1
                    }
                    else -> throw IOException("fixture read guard")
                }
        }
        val budget = NativeReadAheadMemoryBudget(4096, { false })
        val allocated = AtomicInteger()
        val released = AtomicInteger()
        val source = NativeReadAheadDataSource(upstream, budget, File(".")) { _, size ->
            allocated.incrementAndGet()
            NativeBlock(ByteBuffer.allocate(size)) { released.incrementAndGet() }
        }
        try {
            source.open(spec)
            val valid = ByteArray(13)
            var cursor = 0
            while (cursor < valid.size) {
                val count = source.read(valid, cursor, valid.size - cursor)
                assertTrue(count > 0)
                cursor += count
            }
            assertContentEquals(data.copyOf(13), valid)
            val unchanged = ByteArray(17) { 0x55 }
            val failure = assertFailsWith<IOException> { source.read(unchanged, 0, unchanged.size) }
            assertEquals("Invalid read-ahead upstream byte count", failure.message)
            assertContentEquals(ByteArray(17) { 0x55 }, unchanged)
            assertEquals(2, calls.get())
        } finally {
            source.close()
        }
        assertEquals(0L, budget.reservedBytes)
        assertEquals(allocated.get(), released.get())
    }
}
