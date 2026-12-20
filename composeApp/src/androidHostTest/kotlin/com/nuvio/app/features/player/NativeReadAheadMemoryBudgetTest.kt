package com.nuvio.app.features.player

import android.content.ComponentCallbacks2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeReadAheadMemoryBudgetTest {
    private val mb = 1024L * 1024L

    @Test
    fun healthyForegroundPreservesTheExistingConfiguredCapacity() {
        val pressure = NativeReadAheadMemoryPressureState(nowMs = { 0L })
        val budget = NativeReadAheadMemoryBudget(
            configuredCapacityBytes = 1_024L * mb,
            isConstrained = { pressure.isMemoryConstrained },
        )

        val snapshot = budget.snapshot()

        assertEquals(1_024L * mb, snapshot.capacityBytes)
        assertFalse(snapshot.isLowMemory)
    }

    @Test
    fun olderAndroidRunningLowTrimLevelsApplyABoundedPressureCooldown() {
        listOf(5, 10, 15).forEach { level ->
            var now = 1_000L
            val pressure = NativeReadAheadMemoryPressureState(nowMs = { now })
            pressure.onTrimMemory(level)

            val budget = NativeReadAheadMemoryBudget(
                configuredCapacityBytes = 1_024L * mb,
                isConstrained = { pressure.isMemoryConstrained },
            )

            assertEquals(128L * mb, budget.snapshot().capacityBytes)
            now += NativeReadAheadMemoryPressureState.RUNNING_PRESSURE_GRACE_MS
            assertEquals(1_024L * mb, budget.snapshot().capacityBytes)
            assertFalse(pressure.isMemoryConstrained)
        }
    }

    @Test
    fun modernAndroidUiHiddenAndBackgroundTrimLevelsPersistUntilForeground() {
        listOf(
            ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN,
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,
            ComponentCallbacks2.TRIM_MEMORY_MODERATE,
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE,
        ).forEach { level ->
            var now = 1_000L
            val pressure = NativeReadAheadMemoryPressureState(nowMs = { now })
            pressure.onTrimMemory(level)
            now += 10L * NativeReadAheadMemoryPressureState.RUNNING_PRESSURE_GRACE_MS

            assertTrue(pressure.isMemoryConstrained)
            pressure.onAppForegrounded()
            assertFalse(pressure.isMemoryConstrained)
        }
    }

    @Test
    fun lowMemoryCallbackAppliesTheBoundedPressureCooldown() {
        var now = 1_000L
        val pressure = NativeReadAheadMemoryPressureState(nowMs = { now })

        pressure.onLowMemory()

        assertTrue(pressure.isMemoryConstrained)
        now += NativeReadAheadMemoryPressureState.RUNNING_PRESSURE_GRACE_MS
        assertFalse(pressure.isMemoryConstrained)
    }

    @Test
    fun foregroundRecoveryRestoresTheOriginalConfiguredCapacity() {
        val pressure = NativeReadAheadMemoryPressureState(nowMs = { 1_000L })
        val budget = NativeReadAheadMemoryBudget(
            configuredCapacityBytes = 768L * mb,
            isConstrained = { pressure.isMemoryConstrained },
        )
        pressure.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertEquals(128L * mb, budget.snapshot().capacityBytes)

        pressure.onAppForegrounded()

        val recovered = budget.snapshot()
        assertEquals(768L * mb, recovered.capacityBytes)
        assertFalse(recovered.isLowMemory)
    }

    @Test
    fun pressureNeverRaisesAUserConfiguredBudgetBelowTheCap() {
        val pressure = NativeReadAheadMemoryPressureState(nowMs = { 0L })
        pressure.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)

        val budget = NativeReadAheadMemoryBudget(
            configuredCapacityBytes = 48L * mb,
            isConstrained = { pressure.isMemoryConstrained },
        )

        assertEquals(48L * mb, budget.snapshot().capacityBytes)
    }

    @Test
    fun nonPressureTrimLevelsDoNotConstrainReadAhead() {
        val pressure = NativeReadAheadMemoryPressureState(nowMs = { 0L })

        pressure.onTrimMemory(0)
        pressure.onTrimMemory(4)

        assertFalse(pressure.isMemoryConstrained)
    }
}
