package com.nuvio.app.features.player

import android.os.SystemClock
import java.util.concurrent.atomic.AtomicLong

/**
 * Android trim callbacks are ordered so the old running-low levels are below UI-hidden/background
 * levels. API 34+ no longer sends the running levels, but continues to send UI-hidden/background
 * callbacks. Keep the lower bound numeric to avoid depending on constants deprecated in API 35.
 */
private const val NativeReadAheadPressureTrimThreshold = 5
private const val NativeReadAheadBackgroundTrimThreshold = 20

internal fun shouldConstrainNativeReadAheadForTrimLevel(level: Int): Boolean =
    level >= NativeReadAheadPressureTrimThreshold

internal class NativeReadAheadMemoryPressureState(
    private val nowMs: () -> Long = SystemClock::elapsedRealtime,
    private val runningPressureGraceMs: Long = RUNNING_PRESSURE_GRACE_MS,
) {
    // One atomic value prevents an expiring reader from clearing a newer trim.
    private val pressureUntilMs = AtomicLong(0L)

    init {
        require(runningPressureGraceMs > 0L)
    }

    val isMemoryConstrained: Boolean
        get() {
            while (true) {
                val deadline = pressureUntilMs.get()
                if (deadline == 0L) return false
                if (deadline == BACKGROUND || nowMs() < deadline) return true
                if (pressureUntilMs.compareAndSet(deadline, 0L)) return false
                // A concurrent callback replaced the expired deadline. Honor its state.
            }
        }

    fun onTrimMemory(level: Int) {
        when {
            level >= NativeReadAheadBackgroundTrimThreshold -> pressureUntilMs.set(BACKGROUND)
            shouldConstrainNativeReadAheadForTrimLevel(level) -> applyTemporaryPressure()
        }
    }

    fun onLowMemory() {
        applyTemporaryPressure()
    }

    fun onAppForegrounded() {
        pressureUntilMs.set(0L)
    }

    private fun applyTemporaryPressure() {
        val deadline = nowMs() + runningPressureGraceMs
        while (true) {
            val previous = pressureUntilMs.get()
            if (previous >= deadline || pressureUntilMs.compareAndSet(previous, deadline)) return
        }
    }

    companion object {
        private const val BACKGROUND = Long.MAX_VALUE
        const val RUNNING_PRESSURE_GRACE_MS = 30_000L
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

    // A window participates in sharing while its producer runs. Leases outlive their
    // producer when a reader reaches EOF with data still in the queue.
    private val lock = Any()
    private var producers = 0
    private var reserved = 0L
    val reservedBytes: Long get() = synchronized(lock) { reserved }

    fun openWindow(): Window = synchronized(lock) {
        val window = Window()
        producers++
        window
    }

    inner class Window internal constructor() : AutoCloseable {
        private var closed = false
        private var owned = 0L

        private fun share(): Long = snapshot().capacityBytes / producers.coerceAtLeast(1)

        fun canRecycle(): Boolean = synchronized(lock) {
            !closed && !isMemoryConstrained && owned <= share() && reserved <= configuredCapacityBytes
        }

        fun availableBytes(): Long = synchronized(lock) {
            if (closed) 0L else (share() - owned).coerceAtLeast(0L)
        }

        fun reserve(bytes: Int): AutoCloseable? = synchronized(lock) {
            val capacity = snapshot().capacityBytes
            if (closed || bytes <= 0 || bytes > capacity - reserved ||
                bytes > capacity / producers - owned
            ) return null
            var returned = false
            val lease = AutoCloseable {
                synchronized(lock) {
                    if (!returned) {
                        returned = true
                        owned -= bytes
                        reserved -= bytes
                    }
                }
            }
            owned += bytes
            reserved += bytes
            lease
        }

        override fun close() {
            synchronized(lock) {
                if (!closed) {
                    closed = true
                    producers--
                }
            }
        }
    }

    companion object {
        const val LOW_MEMORY_READ_AHEAD_CAPACITY_BYTES = 128L * 1024L * 1024L
    }
}
