
package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull

class AbruptPlaybackEndTest {
    @Test fun preservesPositionOnPrematureEnd() {
        assertEquals(1_250_000L, preservedPositionAfterAbruptEnd(true, false, 1_250_000L, null, 2_400_000L))
    }
    @Test fun prefersActiveScrubPosition() {
        assertEquals(1_500_000L, preservedPositionAfterAbruptEnd(true, false, 1_250_000L, 1_500_000L, 2_400_000L))
    }
    @Test fun leavesNormalAndRepeatedCompletionAlone() {
        assertNull(preservedPositionAfterAbruptEnd(true, false, 2_350_000L, null, 2_400_000L))
        assertNull(preservedPositionAfterAbruptEnd(true, true, 1_000_000L, null, 2_400_000L))
    }
    @Test fun rejectsPlaceholderAndOverflowPronePosition() {
        assertNull(preservedPositionAfterAbruptEnd(true, false, 0L, null, 30_000L))
        assertNull(preservedPositionAfterAbruptEnd(true, false, Long.MAX_VALUE, null, Long.MAX_VALUE))
    }

    @Test
    fun staleEarlyEndMessagesAreIgnoredAfterPlaybackChanges() {
        assertTrue(shouldApplyAbruptEndMessage(true, 12_000L, 12_000L))
        assertFalse(shouldApplyAbruptEndMessage(false, 12_000L, 12_000L))
        assertFalse(shouldApplyAbruptEndMessage(true, null, 12_000L))
        assertFalse(shouldApplyAbruptEndMessage(true, 18_000L, 12_000L))
    }
}