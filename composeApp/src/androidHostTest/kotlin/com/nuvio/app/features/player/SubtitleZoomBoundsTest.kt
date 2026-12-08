package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SubtitleZoomBoundsTest {
    @Test
    fun exoAssMarginsAreClippedToTheVisibleOverlayViewport() {
        assertEquals(
            LibassOverlayMargins(top = 0, bottom = 0, left = 0, right = 0),
            libassOverlayMargins(100, 100, -30f, -20f, 130f, 120f),
        )
        assertEquals(
            LibassOverlayMargins(top = 20, bottom = 0, left = 10, right = 0),
            libassOverlayMargins(100, 100, 10f, 20f, 120f, 110f),
        )
        assertEquals(
            LibassOverlayMargins(top = 5, bottom = 5, left = 0, right = 20),
            libassOverlayMargins(100, 100, -25f, 5f, 80f, 95f),
        )
        assertNull(libassOverlayMargins(100, 100, -50f, 0f, -10f, 100f))
    }

    @Test
    fun exoAssOverlayGeometryRecoversAfterVideoLeavesViewport() {
        val initial = assertNotNull(libassOverlayMargins(100, 100, 10f, 10f, 90f, 90f))
        assertNull(libassOverlayMargins(100, 100, 120f, 0f, 200f, 100f))
        val restored = assertNotNull(libassOverlayMargins(100, 100, 10f, 10f, 90f, 90f))
        assertEquals(initial, restored)
    }

    @Test
    fun mpvAssForceMarginsTracksResizeModeAndContinuousPinchZoom() {
        assertFalse(resolveMpvAssForceMargins(PlayerResizeMode.Fit, 0.8f))
        assertFalse(resolveMpvAssForceMargins(PlayerResizeMode.Fit, 1f))
        assertFalse(resolveMpvAssForceMargins(PlayerResizeMode.Fit, 1.001f))
        assertTrue(resolveMpvAssForceMargins(PlayerResizeMode.Fit, 1.15f))
        assertTrue(resolveMpvAssForceMargins(PlayerResizeMode.Fit, 2f))

        assertFalse(resolveMpvAssForceMargins(PlayerResizeMode.Fill, 1f))
        assertTrue(resolveMpvAssForceMargins(PlayerResizeMode.Fill, 1.2f))

        assertTrue(resolveMpvAssForceMargins(PlayerResizeMode.Zoom, 0.85f))
        assertTrue(resolveMpvAssForceMargins(PlayerResizeMode.Zoom, 1f))
        assertTrue(resolveMpvAssForceMargins(PlayerResizeMode.Zoom, 1.5f))
    }
}
