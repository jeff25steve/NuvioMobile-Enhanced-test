package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LibraryCalendarCacheStateTest {
    @Test
    fun `release cache fingerprint is stable and changes with item or month content`() {
        val item = LibraryItem("tt1", "series", "Show", releaseInfo = "2026-12-03", savedAtEpochMs = 1L)

        val first = libraryReleaseCalendarCacheKey(7, listOf("2026-12", "2027-01"), listOf(item))
        val same = libraryReleaseCalendarCacheKey(7, listOf("2027-01", "2026-12"), listOf(item))
        val changedItem = libraryReleaseCalendarCacheKey(7, listOf("2026-12", "2027-01"), listOf(item.copy(releaseInfo = "2027-01-03")))
        val changedMonth = libraryReleaseCalendarCacheKey(7, listOf("2027-02"), listOf(item))

        assertTrue(first == same)
        assertFalse(first == changedItem)
        assertFalse(first == changedMonth)
    }

    @Test
    fun `month warm completion only clears its own cache loading state`() {
        assertTrue(
            shouldClearLibraryCalendarWarmingState(
                currentCacheKey = "profile-a:months:items",
                requestedCacheKey = "profile-a:months:items",
                isWarming = true,
                fullWarmInProgress = false,
            ),
        )
        assertFalse(
            shouldClearLibraryCalendarWarmingState(
                currentCacheKey = "profile-b:months:items",
                requestedCacheKey = "profile-a:months:items",
                isWarming = true,
                fullWarmInProgress = false,
            ),
        )
        assertFalse(
            shouldClearLibraryCalendarWarmingState(
                currentCacheKey = "profile-a:months:items",
                requestedCacheKey = "profile-a:months:items",
                isWarming = true,
                fullWarmInProgress = true,
            ),
        )
        assertFalse(
            shouldClearLibraryCalendarWarmingState(
                currentCacheKey = "profile-a:months:items",
                requestedCacheKey = "profile-a:months:items",
                isWarming = false,
                fullWarmInProgress = false,
            ),
        )
    }

    @Test
    fun `persisted calendar snapshots are only reused for the matching profile cache key`() {
        assertTrue(
            shouldUseLibraryReleaseCalendarSnapshot(
                requestedCacheKey = "profile-a:months:items",
                snapshotCacheKey = "profile-a:months:items",
            ),
        )
        assertFalse(
            shouldUseLibraryReleaseCalendarSnapshot(
                requestedCacheKey = "profile-b:months:items",
                snapshotCacheKey = "profile-a:months:items",
            ),
        )
        assertFalse(
            shouldUseLibraryReleaseCalendarSnapshot(
                requestedCacheKey = "profile-a:months:items",
                snapshotCacheKey = null,
            ),
        )
    }

    @Test
    fun `only the current warm generation and cache key may publish results`() {
        assertTrue(
            shouldApplyLibraryCalendarWarmResult(
                requestedCacheKey = "profile-a:months:items",
                currentCacheKey = "profile-a:months:items",
                requestedGeneration = 8L,
                currentGeneration = 8L,
            ),
        )
        assertFalse(
            shouldApplyLibraryCalendarWarmResult(
                requestedCacheKey = "profile-a:months:items",
                currentCacheKey = "profile-a:months:items",
                requestedGeneration = 7L,
                currentGeneration = 8L,
            ),
        )
        assertFalse(
            shouldApplyLibraryCalendarWarmResult(
                requestedCacheKey = "profile-a:months:items",
                currentCacheKey = "profile-b:months:items",
                requestedGeneration = 8L,
                currentGeneration = 8L,
            ),
        )
    }
}
