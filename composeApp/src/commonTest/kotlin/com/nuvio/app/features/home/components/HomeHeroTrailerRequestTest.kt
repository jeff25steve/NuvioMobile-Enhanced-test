package com.nuvio.app.features.home.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeHeroTrailerRequestTest {
    @Test
    fun forceStopBeforeEffectStartsCannotRestartResolution() {
        val request = HomeHeroTrailerRequest()
        request.retire()
        var cancelled = 0
        assertFalse(request.begin { cancelled++ })
        assertFalse(request.canPublish(request))
        assertEquals(0, cancelled)
    }

    @Test
    fun retireCancelsCurrentPendingResolutionExactlyOnceAndRejectsLateResult() {
        val request = HomeHeroTrailerRequest()
        var cancelled = 0
        assertTrue(request.begin { cancelled++ })
        assertFalse(request.begin { cancelled++ })
        assertTrue(request.canPublish(request))
        request.retire()
        request.retire()
        assertEquals(1, cancelled)
        assertFalse(request.canPublish(request))
        assertFalse(request.begin { cancelled++ })
        request.complete()
    }

    @Test
    fun replacementAndCompletedResolutionDoNotRetireTheNewRequest() {
        val old = HomeHeroTrailerRequest()
        val replacement = HomeHeroTrailerRequest()
        var cancelled = 0
        assertTrue(old.begin { cancelled++ })
        old.complete()
        assertFalse(old.begin { cancelled++ })
        assertFalse(old.canPublish(replacement))
        assertTrue(replacement.canPublish(replacement))
        old.retire()
        assertEquals(0, cancelled)
        assertTrue(replacement.canPublish(replacement))
    }
    @Test
    fun sameMediaOwnerReplacementFencesLateResultEvenBeforeRecomposition() {
        var currentEpoch: Long? = 10L
        val current: (Long?) -> Boolean = { it != null && it == currentEpoch }
        val old = HomeHeroTrailerRequest(10L, current)
        var cancelled = 0
        assertTrue(old.begin { cancelled++ })
        assertTrue(old.canPublish(old))
        currentEpoch = null
        assertFalse(old.canPublish(old))
        val unknown = HomeHeroTrailerRequest(null, current)
        assertFalse(unknown.begin { error("Unavailable owner must not resolve") })
        currentEpoch = 11L
        val replacement = HomeHeroTrailerRequest(11L, current)
        assertFalse(old.canPublish(old))
        assertTrue(replacement.begin {})
        assertTrue(replacement.canPublish(replacement))
        old.retire()
        assertEquals(1, cancelled)
        assertFalse(old.canPublish(replacement))
        assertTrue(replacement.canPublish(replacement))
    }

    @Test
    fun sameMediaPositionSurvivesOnlyWithinExactOwnerSession() {
        var currentEpoch: Long? = 10L
        val current: (Long?) -> Boolean = { it != null && it == currentEpoch }
        val store = HomeHeroTrailerPositionStore()
        val key = "movie:tt1"
        store.activate(10L, current)
        store.set(10L, key, 45_000L, current)
        store.activate(10L, current)
        assertEquals(45_000L, store.get(10L, key, current))

        currentEpoch = null
        store.activate(null, current)
        assertEquals(0L, store.get(10L, key, current))
        store.set(10L, key, 90_000L, current)
        currentEpoch = 11L
        store.activate(11L, current)
        assertEquals(0L, store.get(11L, key, current))
        store.set(11L, key, 12_000L, current)
        store.set(10L, key, 99_000L, current)
        store.clear(10L, key, current)
        store.activate(10L, current)
        assertEquals(12_000L, store.get(11L, key, current))

        // Returning to the same numeric profile is another observed session.
        currentEpoch = 12L
        store.activate(12L, current)
        assertEquals(0L, store.get(12L, key, current))
        store.set(10L, key, 99_000L, current)
        assertEquals(0L, store.get(12L, key, current))
    }

    @Test
    fun legacyStandaloneNullSessionKeepsExistingPositionBehavior() {
        val legacy = HomeHeroTrailerRequest()
        assertTrue(legacy.begin {})
        assertTrue(legacy.canPublish(legacy))
        val store = HomeHeroTrailerPositionStore()
        val key = "movie:tt1"
        val alwaysCurrent: (Long?) -> Boolean = { true }
        store.activate(null, alwaysCurrent)
        store.set(null, key, 24_000L, alwaysCurrent)
        store.activate(null, alwaysCurrent)
        assertEquals(24_000L, store.get(null, key, alwaysCurrent))
        store.clear(null, key, alwaysCurrent)
        assertEquals(0L, store.get(null, key, alwaysCurrent))
    }

    @Test
    fun staleRetirementClearsOnlyItsOwnUnavailablePositionSession() {
        var currentEpoch: Long? = 10L
        val current: (Long?) -> Boolean = { it != null && it == currentEpoch }
        val store = HomeHeroTrailerPositionStore()
        val key = "movie:tt1"
        store.activate(10L, current)
        store.set(10L, key, 45_000L, current)
        store.retireIfStale(10L, current)
        assertEquals(45_000L, store.get(10L, key, current))

        currentEpoch = null
        store.retireIfStale(10L, current)
        store.activate(null, current)
        assertEquals(0L, store.get(10L, key, current))
        currentEpoch = 11L
        store.activate(11L, current)
        store.set(11L, key, 12_000L, current)
        store.retireIfStale(10L, current)
        store.activate(null, current)
        assertEquals(12_000L, store.get(11L, key, current))
    }

}
