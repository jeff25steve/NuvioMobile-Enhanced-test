package com.nuvio.app.features.player

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class NativeReadAheadReservationsTest {
    @Test
    fun lateAudioReaderGetsSpaceAsVideoDrains() {
        val budget = NativeReadAheadMemoryBudget(32, { false })
        val video = budget.openWindow()
        val first = assertNotNull(video.reserve(16))
        val second = assertNotNull(video.reserve(16))
        val audio = budget.openWindow()
        assertNull(audio.reserve(1))
        first.close()
        first.close()
        assertNull(video.reserve(1))
        val sound = assertNotNull(audio.reserve(16))
        assertEquals(32L, budget.reservedBytes)
        audio.close()
        assertNull(audio.reserve(1))
        assertNull(video.reserve(1))
        sound.close()
        val replacement = assertNotNull(video.reserve(16))
        second.close()
        replacement.close()
        video.close()
        assertEquals(0L, budget.reservedBytes)
    }

    @Test
    fun trimBlocksNewMappingsUntilExistingLeasesDrain() {
        var pressure = false
        val budget = NativeReadAheadMemoryBudget(32, { pressure }, 8)
        val window = budget.openWindow()
        val block = assertNotNull(window.reserve(16))
        pressure = true
        assertNull(window.reserve(1))
        assertEquals(16L, budget.reservedBytes)
        block.close()
        assertNull(window.reserve(9))
        val small = assertNotNull(window.reserve(8))
        pressure = false
        val recovered = assertNotNull(window.reserve(24))
        small.close()
        recovered.close()
        window.close()
        assertEquals(0L, budget.reservedBytes)
    }

    @Test
    fun racingReservationsCannotOversubscribeOrDoubleRelease() {
        val budget = NativeReadAheadMemoryBudget(32, { false })
        val window = budget.openWindow()
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        try {
            repeat(50) {
                val attempts = List(8) {
                    pool.submit<AutoCloseable?> {
                        start.await()
                        window.reserve(8)
                    }
                }
                start.countDown()
                val leases = attempts.mapNotNull { it.get(5, TimeUnit.SECONDS) }
                assertEquals(4, leases.size)
                assertEquals(32L, budget.reservedBytes)
                (leases + leases).map { pool.submit { it.close() } }
                    .forEach { it.get(5, TimeUnit.SECONDS) }
                assertEquals(0L, budget.reservedBytes)
            }
        } finally {
            pool.shutdownNow()
            window.close()
        }
    }
}
