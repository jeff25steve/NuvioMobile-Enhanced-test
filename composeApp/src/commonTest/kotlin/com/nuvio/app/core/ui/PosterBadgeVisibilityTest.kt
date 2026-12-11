package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PosterBadgeVisibilityTest {
    @Test
    fun libraryBadgeShowsOnlyForUnwatchedItemsInTheLibraryWhenEnabled() {
        assertTrue(shouldShowLibraryMembershipBadge(isWatched = false, isInLibrary = true, showLibraryBadge = true))
        assertFalse(shouldShowLibraryMembershipBadge(isWatched = true, isInLibrary = true, showLibraryBadge = true))
        assertFalse(shouldShowLibraryMembershipBadge(isWatched = false, isInLibrary = false, showLibraryBadge = true))
        assertFalse(shouldShowLibraryMembershipBadge(isWatched = false, isInLibrary = true, showLibraryBadge = false))
    }
}