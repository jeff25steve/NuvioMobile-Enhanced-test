package com.nuvio.app.features.home.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeHeroArtworkGeometryTest {
    @Test
    fun portraitHeroShowsMoreOfWideSceneWithoutStretching() {
        val frame = heroArtworkGeometry(400f, 600f, 1920f, 1080f, true)
        assertEquals(375f, frame.heightPx, 0.001f)
        assertEquals(0.60f, frame.visibleWidthFraction!!, 0.001f)
        assertTrue(frame.fadeStartPx!! < frame.heightPx)
        assertEquals(0.60f, 400f / (frame.heightPx * 1920f / 1080f), 0.001f)
        assertTrue(frame.visibleWidthFraction!! / frame.maxMotionScale >= 0.55f)
    }

    @Test
    fun panoramicSceneHasShorterBandAndSmoothTransition() {
        val frame = heroArtworkGeometry(400f, 600f, 2520f, 1080f, true)
        assertEquals(285.7143f, frame.heightPx, 0.001f)
        assertEquals(0.60f, frame.visibleWidthFraction!!, 0.001f)
        assertTrue(frame.fadeStartPx!! >= 0f && frame.fadeStartPx!! < frame.heightPx)
        assertTrue(frame.maxMotionScale in 1f..1.08f)
    }

    @Test
    fun compatibleLandscapePortraitAndCardKeepExistingFrame() {
        val landscape = heroArtworkGeometry(960f, 540f, 1920f, 1080f, true)
        val portrait = heroArtworkGeometry(400f, 600f, 1000f, 1500f, true)
        val card = heroArtworkGeometry(400f, 600f, 1920f, 1080f, false)
        for (frame in listOf(landscape, portrait, card)) {
            assertEquals(null, frame.fadeStartPx)
        }
        assertEquals(540f, landscape.heightPx)
        assertEquals(600f, portrait.heightPx)
        assertEquals(600f, card.heightPx)
        assertEquals(1f, portrait.maxMotionScale)
        assertEquals(1f, card.maxMotionScale)
    }

    @Test
    fun unknownOrInvalidInputsDoNotInventArtDimensions() {
        for (invalid in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            val unknown = heroArtworkGeometry(400f, 600f, invalid, 1080f, true)
            assertEquals(600f, unknown.heightPx)
            assertEquals(null, unknown.visibleWidthFraction)
            assertEquals(null, unknown.fadeStartPx)
            assertEquals(1f, unknown.maxMotionScale)
            assertEquals(0f, heroArtworkGeometry(invalid, 600f, 1920f, 1080f, true).heightPx)
        }
    }

    @Test
    fun logoReservesSameAreaAndCapsTallTitleMarkWithoutDistortion() {
        val wide = heroLogoGeometry(352f, 0.76f, 80f, 1200f, 300f, false)
        val square = heroLogoGeometry(352f, 0.76f, 80f, 400f, 400f, false)
        val tall = heroLogoGeometry(352f, 0.76f, 80f, 100f, 400f, false)
        val unknown = heroLogoGeometry(352f, 0.76f, 80f, 0f, 0f, false)
        for (frame in listOf(wide, square, tall, unknown)) {
            assertEquals(218.24f, frame.reservedWidthPx, 0.001f)
            assertEquals(80f, frame.reservedHeightPx)
        }
        assertEquals(218.24f, wide.imageWidthPx, 0.001f)
        assertEquals(54.56f, wide.imageHeightPx, 0.001f)
        assertEquals(80f, square.imageWidthPx)
        assertEquals(80f, square.imageHeightPx)
        assertEquals(20f, tall.imageWidthPx)
        assertEquals(80f, tall.imageHeightPx)
        assertEquals(0f, unknown.imageWidthPx)
        assertEquals(0f, unknown.imageHeightPx)
    }

    @Test
    fun logoDoesNotUpscaleSmallRasterOrExpandTabletWidthPreference() {
        val tiny = heroLogoGeometry(352f, 0.76f, 80f, 40f, 20f, false)
        assertEquals(40f, tiny.imageWidthPx)
        assertEquals(20f, tiny.imageHeightPx)
        val tablet = heroLogoGeometry(560f, 0.56f, 96f, 800f, 200f, true)
        assertEquals(313.6f, tablet.reservedWidthPx, 0.001f)
        assertEquals(313.6f, tablet.imageWidthPx, 0.001f)
        assertEquals(78.4f, tablet.imageHeightPx, 0.001f)
        assertEquals(0f, heroLogoGeometry(Float.NaN, 0.62f, 80f, 10f, 10f, false).reservedWidthPx)
    }
}
