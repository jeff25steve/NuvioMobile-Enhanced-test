package com.nuvio.app.features.player

import kotlin.test.Test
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
}
