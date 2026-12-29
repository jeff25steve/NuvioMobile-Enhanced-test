package com.nuvio.app.features.home.components

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeHeroArtworkTransformTest {
    @Test
    fun staticArtworkAtRestHasNoOverscanOrTranslation() {
        val frame = heroArtworkGeometry(400f, 600f, 1920f, 1080f, true)
        val transform = homeHeroArtworkTransform(
            frame, 400f, 600f, HomeHeroMotionProfile.FULL, 0f, 0f,
        )
        assertEquals(HomeHeroArtworkTransform(1f, 0f, 0f), transform)
    }

    @Test
    fun combinedPageAndScrollMotionNeverExposesAnEdgeOrOverCrops() {
        val frame = heroArtworkGeometry(400f, 600f, 1920f, 1080f, true)
        for (pageOffset in listOf(-1f, -0.5f, 0f, 0.5f, 1f)) {
            for (scrollOffset in listOf(0f, 120f, 600f, 1200f)) {
                val transform = homeHeroArtworkTransform(
                    frame, 400f, 600f, HomeHeroMotionProfile.FULL, pageOffset, scrollOffset,
                )
                assertTrue(transform.scale in 1f..frame.maxMotionScale)
                assertTrue(abs(transform.translationX) <= 400f * (transform.scale - 1f) / 2f)
                assertTrue(abs(transform.translationY) <= frame.heightPx * (transform.scale - 1f) / 2f)
                assertTrue(frame.visibleWidthFraction!! / transform.scale >= 0.48f - 0.00001f)
            }
        }
    }

    @Test
    fun portraitCardAndReducedMotionKeepStaticFramingEvenDuringGesture() {
        val portrait = heroArtworkGeometry(400f, 600f, 1000f, 1500f, true)
        val card = heroArtworkGeometry(400f, 600f, 1920f, 1080f, false)
        val landscape = heroArtworkGeometry(400f, 600f, 1920f, 1080f, true)
        assertEquals(HomeHeroArtworkTransform(1f, 0f, 0f), homeHeroArtworkTransform(
            portrait, 400f, 600f, HomeHeroMotionProfile.FULL, 1f, 600f,
        ))
        assertEquals(HomeHeroArtworkTransform(1f, 0f, 0f), homeHeroArtworkTransform(
            card, 400f, 600f, HomeHeroMotionProfile.CARD, -1f, 600f,
        ))
        assertEquals(HomeHeroArtworkTransform(1f, 0f, 0f), homeHeroArtworkTransform(
            landscape, 400f, 600f, HomeHeroMotionProfile.REDUCED, 1f, 600f,
        ))
    }

    @Test
    fun invalidOffsetsAreContained() {
        val frame = heroArtworkGeometry(400f, 600f, 1920f, 1080f, true)
        assertEquals(HomeHeroArtworkTransform(1f, 0f, 0f), homeHeroArtworkTransform(
            frame, 400f, 600f, HomeHeroMotionProfile.FULL, Float.NaN, Float.POSITIVE_INFINITY,
        ))
        assertEquals(HomeHeroArtworkTransform(1f, 0f, 0f), homeHeroArtworkTransform(
            frame, 0f, 600f, HomeHeroMotionProfile.FULL, 1f, 600f,
        ))
    }
}
