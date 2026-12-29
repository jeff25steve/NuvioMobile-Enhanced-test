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
}
