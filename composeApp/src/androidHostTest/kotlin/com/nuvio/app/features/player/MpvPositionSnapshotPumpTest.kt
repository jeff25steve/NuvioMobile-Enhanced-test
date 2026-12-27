package com.nuvio.app.features.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class MpvPositionSnapshotPumpTest {
    @Test
    fun blockedNativeReadConflatesTenThousandEventsIntoOneTrailingRead() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val release = CompletableDeferred<Unit>()
        var current = 0
        var reads = 0
        val published = mutableListOf<Int>()
        val pump = MpvPositionSnapshotPump(this, dispatcher) {
            val sampled = current
            if (reads++ == 0) release.await()
            published += sampled
        }
        try {
            pump.request()
            runCurrent()
            assertEquals(1, reads)
            repeat(10_000) {
                current++
                pump.request()
            }
            runCurrent()
            assertEquals(1, reads)
            release.complete(Unit)
            runCurrent()
            assertEquals(2, reads)
            assertEquals(listOf(0, 10_000), published)
        } finally {
            pump.close()
        }
    }

    @Test
    fun uncontendedPositionEventsEachReadAndPublishImmediately() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var current = 0
        val published = mutableListOf<Int>()
        val pump = MpvPositionSnapshotPump(this, dispatcher) { published += current }
        try {
            repeat(4) {
                current++
                pump.request()
                runCurrent()
            }
            assertEquals(listOf(1, 2, 3, 4), published)
        } finally {
            pump.close()
        }
    }

    @Test
    fun closingCancelsTheBlockedReadAndDiscardsPendingAndLateSignals() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val release = CompletableDeferred<Unit>()
        var reads = 0
        var published = 0
        val pump = MpvPositionSnapshotPump(this, dispatcher) {
            reads++
            release.await()
            published++
        }
        pump.request()
        runCurrent()
        pump.request()
        pump.close()
        release.complete(Unit)
        pump.request()
        runCurrent()
        assertEquals(1, reads)
        assertEquals(0, published)
    }
}
