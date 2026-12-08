package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SubtitleZoomBoundsTest {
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
