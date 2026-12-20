package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeReadAheadMemoryBudgetTest {
    private val mb = 1024L * 1024L

    @Test
    fun healthySystemRetainsConfiguredCapacityExactly() {
        var samples = 0
        val budget = NativeReadAheadMemoryBudget(
            configuredCapacityBytes = 1_024L * mb,
            readLowMemory = { samples++; false },
            nowMs = { 0L },
        )

        val snapshot = budget.snapshot()

        assertEquals(1_024L * mb, snapshot.capacityBytes)
        assertFalse(snapshot.isLowMemory)
        assertEquals(1, samples)
    }

    @Test
    fun lowMemoryCapsLargeReadAheadAtExistingMinimumDefaultBudget() {
        val budget = NativeReadAheadMemoryBudget(
            configuredCapacityBytes = 2_048L * mb,
            readLowMemory = { true },
            nowMs = { 0L },
        )

        val snapshot = budget.snapshot()

        assertEquals(128L * mb, snapshot.capacityBytes)
        assertTrue(snapshot.isLowMemory)
    }

    @Test
    fun lowMemoryNeverRaisesAUserConfiguredBudgetBelowTheCap() {
        val budget = NativeReadAheadMemoryBudget(
            configuredCapacityBytes = 48L * mb,
            readLowMemory = { true },
            nowMs = { 0L },
        )

        assertEquals(48L * mb, budget.snapshot().capacityBytes)
    }

    @Test
    fun memoryPressureIsRefreshedAtMostOncePerSecond() {
        var now = 0L
        var lowMemory = false
        var samples = 0
        val budget = NativeReadAheadMemoryBudget(
            configuredCapacityBytes = 512L * mb,
            readLowMemory = { samples++; lowMemory },
            nowMs = { now },
        )

        assertEquals(512L * mb, budget.snapshot().capacityBytes)
        lowMemory = true
        now = 999L
        assertEquals(512L * mb, budget.snapshot().capacityBytes)
        assertEquals(1, samples)

        now = 1_000L
        assertEquals(128L * mb, budget.snapshot().capacityBytes)
        assertEquals(2, samples)
    }

    @Test
    fun lowMemoryRecoveryRestoresTheOriginalConfiguredCapacity() {
        var now = 0L
        var lowMemory = true
        val budget = NativeReadAheadMemoryBudget(
            configuredCapacityBytes = 768L * mb,
            readLowMemory = { lowMemory },
            nowMs = { now },
        )

        assertEquals(128L * mb, budget.snapshot().capacityBytes)

        lowMemory = false
        now = 1_000L
        val recovered = budget.snapshot()
        assertEquals(768L * mb, recovered.capacityBytes)
        assertFalse(recovered.isLowMemory)
    }

    @Test
    fun aFailedMemorySamplePreservesTheLastSuccessfulPressureDecision() {
        var now = 0L
        var fail = false
        val budget = NativeReadAheadMemoryBudget(
            configuredCapacityBytes = 1_024L * mb,
            readLowMemory = {
                if (fail) throw IllegalStateException("memory service unavailable")
                true
            },
            nowMs = { now },
        )

        assertEquals(128L * mb, budget.snapshot().capacityBytes)

        fail = true
        now = 1_000L
        assertEquals(128L * mb, budget.snapshot().capacityBytes)
        assertTrue(budget.snapshot().isLowMemory)
    }

    @Test
    fun anInitialMemoryQueryFailurePreservesTheExistingHealthyBudget() {
        val budget = NativeReadAheadMemoryBudget(
            configuredCapacityBytes = 512L * mb,
            readLowMemory = { throw IllegalStateException("memory service unavailable") },
            nowMs = { 0L },
        )

        val snapshot = budget.snapshot()

        assertEquals(512L * mb, snapshot.capacityBytes)
        assertFalse(snapshot.isLowMemory)
    }

    @Test
    fun clockRollbackAllowsThePressureStateToBeRefreshed() {
        var now = 5_000L
        var lowMemory = false
        var samples = 0
        val budget = NativeReadAheadMemoryBudget(
            configuredCapacityBytes = 512L * mb,
            readLowMemory = { samples++; lowMemory },
            nowMs = { now },
        )

        assertEquals(512L * mb, budget.snapshot().capacityBytes)
        lowMemory = true
        now = 1_000L

        assertEquals(128L * mb, budget.snapshot().capacityBytes)
        assertEquals(2, samples)
    }
}
