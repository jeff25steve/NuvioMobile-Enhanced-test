package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SourceSearchOwnershipTest {
    @Test
    fun onlyTheLatestSearchOwnerCanStopTheSearch() {
        val ownership = SourceSearchOwnership()

        val firstSearch = ownership.begin()
        val secondSearch = ownership.begin()

        assertFalse(ownership.owns(firstSearch))
        assertTrue(ownership.owns(secondSearch))
    }

    @Test
    fun invalidatingSearchOwnershipPreventsStaleCleanup() {
        val ownership = SourceSearchOwnership()
        val search = ownership.begin()

        ownership.invalidate()

        assertFalse(ownership.owns(search))
    }
}
