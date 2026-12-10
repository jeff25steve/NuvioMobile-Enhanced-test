package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayerSourceRequestOwnershipTest {
    @Test
    fun staleFallbackCleanupCannotStopAReplacementSearch() {
        assertFalse(ownsSourceRequest(currentGeneration = 42L, expectedGeneration = 41L))
    }

    @Test
    fun fallbackCleanupCanStopTheSearchItStartedOrJoined() {
        assertTrue(ownsSourceRequest(currentGeneration = 42L, expectedGeneration = 42L))
    }
}