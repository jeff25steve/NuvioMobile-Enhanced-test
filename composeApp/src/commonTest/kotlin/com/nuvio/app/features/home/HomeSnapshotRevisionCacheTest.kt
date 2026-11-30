package com.nuvio.app.features.home

import kotlin.test.Test
import kotlin.test.assertEquals

class HomeSnapshotRevisionCacheTest {
    @Test
    fun unchangedProfileRevisionIsReadOnlyOnce() {
        val cache = HomeSnapshotRevisionCache()
        var reads = 0

        assertEquals(42L, cache.getOrRead("profile-a") { reads++; 42L })
        assertEquals(42L, cache.getOrRead("profile-a") { reads++; 43L })
        assertEquals(1, reads)
    }

    @Test
    fun missingRevisionIsRetriedInsteadOfPermanentlyCached() {
        val cache = HomeSnapshotRevisionCache()
        var reads = 0

        assertEquals(null, cache.getOrRead("profile-a") { reads++; null })
        assertEquals(7L, cache.getOrRead("profile-a") { reads++; 7L })
        assertEquals(2, reads)
    }

    @Test
    fun revisionsAreIsolatedByProfileAndUpdatedAfterSnapshotSave() {
        val cache = HomeSnapshotRevisionCache()
        cache.update("profile-a", 10L)
        cache.update("profile-b", 20L)

        assertEquals(10L, cache.getOrRead("profile-a") { error("must use cached revision") })
        assertEquals(20L, cache.getOrRead("profile-b") { error("must use cached revision") })

        cache.update("profile-a", 11L)
        assertEquals(11L, cache.getOrRead("profile-a") { error("must use updated revision") })
    }
}
