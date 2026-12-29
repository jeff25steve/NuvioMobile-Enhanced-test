package com.nuvio.app.features.home.components

import com.nuvio.app.core.ui.SampledPixels
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HeroLogoOpticsTest {
    @Test
    fun rejectsTransparentAndMalformedSamplesWithoutGuessingInk() {
        assertNull(heroLogoInkProfile(SampledPixels(IntArray(32 * 16), 32, 16)))
        assertNull(heroLogoInkProfile(SampledPixels(IntArray(8), 32, 16)))
    }

    @Test
    fun nearlyInvisibleRasterDoesNotQualifyFromItsRectangleAlone() {
        val faint = IntArray(32 * 16) { 0x30FFFFFF }
        assertNull(heroLogoInkProfile(SampledPixels(faint, 32, 16)))
        faint[0] = -1
        assertNull(heroLogoInkProfile(SampledPixels(faint, 32, 16)))
    }

    @Test
    fun opaqueRasterKeepsItsEntireExistingBrandBounds() {
        val ink = heroLogoInkProfile(SampledPixels(IntArray(32 * 16) { -1 }, 32, 16))
        assertEquals(HeroLogoInkProfile(1f, 1f), ink)
    }

    @Test
    fun transparentPaddingAndAnIsolatedPixelDoNotInflateTheVisibleMark() {
        val pixels = IntArray(96 * 48)
        for (y in 14 until 34) for (x in 24 until 72) pixels[y * 96 + x] = -1
        pixels[0] = -1
        val ink = assertNotNull(heroLogoInkProfile(SampledPixels(pixels, 96, 48)))
        assertTrue(ink.widthFraction in 0.48f..0.56f)
        assertTrue(ink.heightFraction in 0.40f..0.48f)
    }

    @Test
    fun actualTinyRenderedMarksUseTheReadableTitleFallback() {
        // Observed first visual qualification: 82x27dp wide mark and 38x13dp tall mark.
        val opaque = HeroLogoInkProfile(1f, 1f)
        assertFalse(isReadableHeroLogo(opaque, 82f, 27f, 220f, 80f, 1f, 1f))
        assertFalse(isReadableHeroLogo(opaque, 38f, 13f, 220f, 80f, 1f, 1.3f))
        assertFalse(isReadableHeroLogo(null, 220f, 80f, 220f, 80f, 1f, 1f))
    }

    @Test
    fun preservesWideAndTallMeaningfulBrandMarksWithoutUpscalingThem() {
        assertTrue(isReadableHeroLogo(HeroLogoInkProfile(0.8f, 0.8f), 220f, 60f, 220f, 80f, 1f, 1f))
        assertTrue(isReadableHeroLogo(HeroLogoInkProfile(0.96f, 0.9f), 64f, 80f, 220f, 80f, 1f, 1.3f))
        assertFalse(isReadableHeroLogo(HeroLogoInkProfile(0.2f, 0.2f), 220f, 80f, 220f, 80f, 1f, 1f))
        assertFalse(isReadableHeroLogo(HeroLogoInkProfile(1f, 1f), Float.NaN, 80f, 220f, 80f, 1f, 1f))
    }
}
