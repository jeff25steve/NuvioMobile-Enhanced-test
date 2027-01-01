package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ManualSubtitleCueDelayTest {
    @Test
    fun clampsBeforeIntConversionInBothDirections() {
        val beyondInt = Int.MAX_VALUE.toLong() + 100_000L
        assertEquals(60_000, manualSubtitleCueDelayMs(beyondInt, 0L))
        assertEquals(-60_000, manualSubtitleCueDelayMs(0L, beyondInt))
    }

    @Test
    fun extremeRepresentableCueCannotUnderflowReactionCompensation() {
        assertEquals(-60_000, manualSubtitleCueDelayMs(0L, Long.MAX_VALUE))
        assertEquals(60_000, manualSubtitleCueDelayMs(Long.MAX_VALUE, 0L))
    }

    @Test
    fun ordinaryTimingAndExistingLimitsRemainExact() {
        assertEquals(700, manualSubtitleCueDelayMs(10_000L, 9_000L))
        assertEquals(-300, manualSubtitleCueDelayMs(1_000L, 1_000L))
        assertEquals(60_000, manualSubtitleCueDelayMs(60_300L, 0L))
        assertEquals(-60_000, manualSubtitleCueDelayMs(0L, 59_700L))
    }

    @Test
    fun invalidNegativePositionOrCueIsNotApplied() {
        assertNull(manualSubtitleCueDelayMs(-1L, 0L))
        assertNull(manualSubtitleCueDelayMs(0L, -1L))
    }
}
