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
        val pressure = NativeReadAheadMemoryPressureState()
        val budget = NativeReadAheadMemoryBudget(
            configuredCapacityBytes = 1_024L * mb,
            isMemoryConstrained = { pressure.isMemoryConstrained },
        )

        val snapshot = budget.snapshot()

        assertEquals(1_024L * mb, snapshot.capacityBytes)
        assertFalse(snapshot.isLowMemory)
    }

    @Test
    fun olderAndroidRunningLowTrimLevelsConstrainNativeReadAhead() {
        listOf(
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE,
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
        ).forEach { level ->
            val pressure = NativeReadAheadMemoryPressureState()
            pressure.onTrimMemory(level)

            val budget = NativeReadAheadMemoryBudget(
                configuredCapacityBytes = 1_024L * mb,
                isMemoryConstrained = { pressure.isMemoryConstrained },
            )

            assertEquals(128L * mb, budget.snapshot().capacityBytes)
            assertTrue(budget.snapshot().isLowMemory)
        }
    }

    @Test
    fun modernAndroidUiHiddenAndBackgroundTrimLevelsConstrainReadAhead() {
        listOf(
            ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN,
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,
            ComponentCallbacks2.TRIM_MEMORY_MODERATE,
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE,
        ).forEach { level ->
            val pressure = NativeReadAheadMemoryPressureState()
            pressure.onTrimMemory(level)

            assertTrue(pressure.isMemoryConstrained)
        }
    }

    @Test
    fun lowMemoryCallbackConstrainsNativeReadAhead() {
        val pressure = NativeReadAheadMemoryPressureState()

        pressure.onLowMemory()

        assertTrue(pressure.isMemoryConstrained)
    }

    @Test
    fun foregroundRecoveryRestoresTheOriginalConfiguredCapacity() {
        val pressure = NativeReadAheadMemoryPressureState()
        val budget = NativeReadAheadMemoryBudget(
            configuredCapacityBytes = 768L * mb,
            isMemoryConstrained = { pressure.isMemoryConstrained },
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
        val pressure = NativeReadAheadMemoryPressureState()
        pressure.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)

        val budget = NativeReadAheadMemoryBudget(
            configuredCapacityBytes = 48L * mb,
            isMemoryConstrained = { pressure.isMemoryConstrained },
        )

        assertEquals(48L * mb, budget.snapshot().capacityBytes)
    }

    @Test
    fun nonPressureTrimLevelsDoNotConstrainReadAhead() {
        val pressure = NativeReadAheadMemoryPressureState()

        pressure.onTrimMemory(0)
        pressure.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE - 1)

        assertFalse(pressure.isMemoryConstrained)
    }
}
