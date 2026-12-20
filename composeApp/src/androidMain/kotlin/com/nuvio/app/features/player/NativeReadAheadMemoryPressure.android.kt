package com.nuvio.app.features.player

/**
 * Android trim callbacks are ordered so the old running-low levels are below UI-hidden/background
 * levels. API 34+ no longer sends the running levels, but continues to send UI-hidden/background
 * callbacks. Keep the lower bound numeric to avoid depending on constants deprecated in API 35.
 */
private const val NativeReadAheadPressureTrimThreshold = 5

internal fun shouldConstrainNativeReadAheadForTrimLevel(level: Int): Boolean =
    level >= NativeReadAheadPressureTrimThreshold

internal class NativeReadAheadMemoryPressureState {
    @Volatile
    private var constrained = false

    val isMemoryConstrained: Boolean
        get() = constrained

    fun onTrimMemory(level: Int) {
        if (shouldConstrainNativeReadAheadForTrimLevel(level)) {
            constrained = true
        }
    }

    fun onLowMemory() {
        constrained = true
    }

    fun onAppForegrounded() {
        constrained = false
    }
}

/** Process-wide state set by Android callbacks; it performs no polling or system service calls. */
internal object NativeReadAheadMemoryPressure {
    private val state = NativeReadAheadMemoryPressureState()

    val isMemoryConstrained: Boolean
        get() = state.isMemoryConstrained

    fun onTrimMemory(level: Int) = state.onTrimMemory(level)

    fun onLowMemory() = state.onLowMemory()

    fun onAppForegrounded() = state.onAppForegrounded()
}

internal data class NativeReadAheadMemorySnapshot(
    val capacityBytes: Long,
    val isLowMemory: Boolean,
)

internal class NativeReadAheadMemoryBudget(
    private val configuredCapacityBytes: Long,
    private val isConstrained: () -> Boolean = {
        NativeReadAheadMemoryPressure.isMemoryConstrained
    },
    private val lowMemoryCapacityBytes: Long = LOW_MEMORY_READ_AHEAD_CAPACITY_BYTES,
) {
    init {
        require(configuredCapacityBytes > 0L) { "Configured read-ahead capacity must be positive" }
        require(lowMemoryCapacityBytes > 0L) { "Low-memory read-ahead capacity must be positive" }
    }

    val isMemoryConstrained: Boolean
        get() = isConstrained()

    fun snapshot(): NativeReadAheadMemorySnapshot {
        val constrained = isConstrained()
        val capacity = if (constrained) {
            minOf(configuredCapacityBytes, lowMemoryCapacityBytes)
        } else {
            configuredCapacityBytes
        }
        return NativeReadAheadMemorySnapshot(capacityBytes = capacity, isLowMemory = constrained)
    }

    companion object {
        const val LOW_MEMORY_READ_AHEAD_CAPACITY_BYTES = 128L * 1024L * 1024L
    }
}
