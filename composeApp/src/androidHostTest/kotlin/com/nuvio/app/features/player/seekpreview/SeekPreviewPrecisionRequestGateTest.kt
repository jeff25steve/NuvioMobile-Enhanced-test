package com.nuvio.app.features.player.seekpreview

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SeekPreviewPrecisionRequestGateTest {
    @Test
    fun newerTargetSupersedesAnOlderInFlightRequest() {
        val gate = SeekPreviewPrecisionRequestGate()

        val olderGeneration = gate.begin(10_000L)
        val newerGeneration = gate.begin(20_000L)

        assertFalse(gate.isCurrent(olderGeneration, 10_000L))
        assertTrue(gate.isCurrent(newerGeneration, 20_000L))
        assertEquals(20_000L, gate.currentTargetPositionMs)
    }

    @Test
    fun invalidationRejectsLateCompletionEvenWhenTheNextTargetIsIdentical() {
        val gate = SeekPreviewPrecisionRequestGate()

        val firstGeneration = gate.begin(15_000L)
        gate.invalidate()
        val secondGeneration = gate.begin(15_000L)

        assertFalse(gate.isCurrent(firstGeneration, 15_000L))
        assertTrue(gate.isCurrent(secondGeneration, 15_000L))
    }

    @Test
    fun invalidatedGateHasNoCurrentTarget() {
        val gate = SeekPreviewPrecisionRequestGate()

        val generation = gate.begin(5_000L)
        gate.invalidate()

        assertFalse(gate.isCurrent(generation, 5_000L))
        assertEquals(null, gate.currentTargetPositionMs)
    }

    @Test
    fun generationWrapsWithoutRevalidatingAnOlderRequest() {
        val gate = SeekPreviewPrecisionRequestGate(initialGeneration = Long.MAX_VALUE)

        val beforeWrap = gate.begin(1_000L)
        val afterWrap = gate.begin(2_000L)

        assertEquals(1L, beforeWrap)
        assertEquals(2L, afterWrap)
        assertFalse(gate.isCurrent(beforeWrap, 1_000L))
        assertTrue(gate.isCurrent(afterWrap, 2_000L))
    }

    @Test
    fun mismatchedTargetCannotPublishForCurrentGeneration() {
        val gate = SeekPreviewPrecisionRequestGate()

        val generation = gate.begin(12_000L)

        assertFalse(gate.isCurrent(generation, 12_001L))
    }
}
