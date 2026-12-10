package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SourceSearchOwnershipTest {
    @Test
    fun aNewSearchInvalidatesOwnershipOfThePreviousSearch() {
        val ownership = SourceSearchOwnership()
        val first = ownership.begin()
        val second = ownership.begin()
        assertFalse(ownership.owns(first))
        assertTrue(ownership.owns(second))
    }

    @Test
    fun explicitInvalidationPreventsStaleCleanupFromOwningTheSearch() {
        val ownership = SourceSearchOwnership()
        val generation = ownership.begin()
        ownership.invalidate()
        assertFalse(ownership.owns(generation))
    }

    @Test
    fun cleanupCanRecognizeTheGenerationItStarted() {
        val ownership = SourceSearchOwnership()
        val generation = ownership.begin()
        assertTrue(ownership.owns(generation))
    }
    @Test
    fun stopIfOwnedRunsCleanupExactlyOnceAndInvalidatesTheGeneration() {
        val ownership = SourceSearchOwnership()
        val generation = ownership.begin()
        var cleanupCalls = 0

        assertTrue(ownership.stopIfOwned(generation) { cleanupCalls++ })

        assertEquals(1, cleanupCalls)
        assertFalse(ownership.owns(generation))
        assertFalse(ownership.stopIfOwned(generation) { cleanupCalls++ })
        assertEquals(1, cleanupCalls)
    }

    @Test
    fun stopIfOwnedDoesNotRunCleanupForAStaleGeneration() {
        val ownership = SourceSearchOwnership()
        val staleGeneration = ownership.begin()
        val activeGeneration = ownership.begin()
        var cleanupCalls = 0

        assertFalse(ownership.stopIfOwned(staleGeneration) { cleanupCalls++ })

        assertEquals(0, cleanupCalls)
        assertTrue(ownership.owns(activeGeneration))
    }

}
