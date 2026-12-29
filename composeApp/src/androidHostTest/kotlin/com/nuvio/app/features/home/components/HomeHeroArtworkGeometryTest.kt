package com.nuvio.app.features.home.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeHeroArtworkGeometryTest {
    @Test
    fun portraitHeroShowsMoreOfWideSceneWithoutStretching() {
        val frame = heroArtworkGeometry(400f, 600f, 1920f, 1080f, true)
        assertEquals(420f, frame.heightPx, 0.001f)
        assertEquals(0.5357143f, frame.visibleWidthFraction!!, 0.001f)
        assertTrue(frame.fadeStartPx!! < frame.heightPx)
        assertEquals(frame.visibleWidthFraction!!, 400f / (frame.heightPx * 1920f / 1080f), 0.001f)
        assertTrue(frame.visibleWidthFraction!! / frame.maxMotionScale >= 0.48f)
    }

    @Test
    fun panoramicSceneHasShorterBandAndSmoothTransition() {
        val frame = heroArtworkGeometry(400f, 600f, 2520f, 1080f, true)
        assertEquals(293.33334f, frame.heightPx, 0.001f)
        // The soft panoramic height floor enters continuously here.
        assertEquals(0.58441556f, frame.visibleWidthFraction!!, 0.001f)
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

    @Test
    fun normalPhoneRetainsDistinctWideAndTallBrandProportionsWithoutUpsampling() {
        val presentation = heroLogoPresentation(342f, 0.76f, 1f, 1f, 585f, false, false)
        assertTrue(presentation.originalPhoneLogo)
        assertEquals(90f, presentation.heightDp)
        assertEquals(0.76f, presentation.widthFraction)

        // Proportional examples from the two visual references, not the
        // real image assets: one height-limited, the other width-limited.
        val eclipseLike = heroLogoGeometry(342f, presentation.widthFraction, presentation.heightDp,
            410f, 220f, false, presentation.originalPhoneLogo)
        val condensedLike = heroLogoGeometry(342f, presentation.widthFraction, presentation.heightDp,
            630f, 188f, false, presentation.originalPhoneLogo)
        assertEquals(259.92f, eclipseLike.reservedWidthPx, 0.001f)
        assertEquals(eclipseLike.reservedWidthPx, condensedLike.reservedWidthPx)
        assertEquals(90f, eclipseLike.imageHeightPx, 0.001f)
        assertEquals(90f * 410f / 220f, eclipseLike.imageWidthPx, 0.001f)
        assertEquals(259.92f, condensedLike.imageWidthPx, 0.001f)
        assertEquals(259.92f * 188f / 630f, condensedLike.imageHeightPx, 0.001f)
        val tiny = heroLogoGeometry(342f, presentation.widthFraction, presentation.heightDp,
            40f, 20f, false, presentation.originalPhoneLogo)
        assertEquals(40f, tiny.imageWidthPx)
        assertEquals(20f, tiny.imageHeightPx)
    }

    @Test
    fun shortAccessibleAndTabletLogoSlotsKeepTheirExistingBounds() {
        for ((height, scale) in listOf(459f to 1f, 585f to 1.3f, 585f to 2f, 585f to Float.NaN)) {
            val p = heroLogoPresentation(342f, 0.76f, 1f, scale, height, false, false)
            assertFalse(p.originalPhoneLogo)
            assertEquals(0.62f, p.widthFraction)
            assertEquals(if (height < 460f) 70f else 80f, p.heightDp)
        }
        // Normal text in 320dp / 360dp phone widths still uses compact metadata.
        for ((contentWidth, heroHeight) in listOf(272f to 480f, 312f to 540f)) {
            val p = heroLogoPresentation(contentWidth, 0.76f, 1f, 1f, heroHeight, false, true)
            assertFalse(p.originalPhoneLogo)
            assertEquals(0.62f, p.widthFraction)
            assertEquals(80f, p.heightDp)
        }
        assertTrue(heroLogoPresentation(342f, 0.76f, 1f, 1f, 460f, false, false).originalPhoneLogo)
        val tablet = heroLogoPresentation(560f, 0.62f, 1f, 1f, 585f, true, false)
        assertFalse(tablet.originalPhoneLogo)
        assertEquals(0.58f, tablet.widthFraction)
        assertEquals(96f, tablet.heightDp)
    }

    @Test
    fun normalPhoneKeepsPriorSlotWhenWiderDecodeExceedsExistingOpticalReadBudget() {
        val qhd = heroLogoPresentation(1272f, 0.76f, 3.5f, 1f, 585f, false, false)
        assertTrue(qhd.originalPhoneLogo)
        val boundary = heroLogoPresentation(1347f, 0.76f, 3.5f, 1f, 585f, false, false)
        assertTrue(boundary.originalPhoneLogo)
        val beyond = heroLogoPresentation(1349f, 0.76f, 3.5f, 1f, 585f, false, false)
        assertFalse(beyond.originalPhoneLogo)
        assertEquals(0.62f, beyond.widthFraction)
        assertEquals(80f, beyond.heightDp)
        assertTrue(heroLogoRasterWithinReadBudget(1024, 512))
        assertFalse(heroLogoRasterWithinReadBudget(1024, 513))
        assertFalse(heroLogoRasterWithinReadBudget(1025, 1))
        val area = heroLogoPresentation(1300f, 0.76f, 6f, 1f, 585f, false, false)
        assertFalse(area.originalPhoneLogo)
        assertEquals(0.62f, area.widthFraction)
    }

    @Test
    fun softContinuationKeepsOriginalAspectAndBoundsTheIntermediateLayer() {
        val continuation = requireNotNull(heroArtworkContinuationSize(400f, 600f, 96f, 160f))
        assertEquals(96f, continuation.widthPx, 0.001f)
        assertEquals(144f, continuation.heightPx, 0.001f)
        assertEquals(400f, continuation.widthPx * continuation.scale, 0.001f)
        assertEquals(600f, continuation.heightPx * continuation.scale, 0.001f)
        assertTrue(continuation.widthPx * continuation.heightPx < (400f * 600f) / 16f)

        val tall = requireNotNull(heroArtworkContinuationSize(320f, 760f, 96f, 160f))
        assertTrue(tall.widthPx <= 96f && tall.heightPx <= 160f)
        assertEquals(320f, tall.widthPx * tall.scale, 0.001f)
        assertEquals(760f, tall.heightPx * tall.scale, 0.001f)
        val small = requireNotNull(heroArtworkContinuationSize(80f, 120f, 96f, 160f))
        assertEquals(1f, small.scale)
        assertEquals(80f, small.widthPx)
        assertEquals(120f, small.heightPx)
        assertEquals(null, heroArtworkContinuationSize(400f, 600f, 0f, 160f))
    }

    @Test
    fun extremePanoramaKeepsMeaningfulSharpBandWithoutFurtherMotionCrop() {
        val frame = heroArtworkGeometry(430f, 645f, 1200f, 360f, true)
        assertEquals(354.75f, frame.heightPx, 0.001f)
        assertEquals(0.36363637f, frame.visibleWidthFraction!!, 0.001f)
        assertEquals(1f, frame.maxMotionScale)
        assertTrue(frame.fadeStartPx!! < frame.heightPx)
    }

    @Test
    fun continuationMirrorsOnlyBelowTheSharpSeamAndDoesNotNeedAFullHeroLayer() {
        val frame = heroArtworkGeometry(400f, 600f, 1920f, 1080f, true)
        val continuation = requireNotNull(heroArtworkContinuationLayout(frame, 400f, 600f, 96f, 160f))
        assertEquals(frame.fadeStartPx!!, continuation.startPx, 0.001f)
        assertEquals(frame.heightPx - continuation.startPx, continuation.overlapHeightPx, 0.001f)
        assertEquals(600f - frame.heightPx, continuation.mirroredHeightPx + continuation.tailHeightPx, 0.001f)
        assertTrue(continuation.mirroredHeightPx <= continuation.overlapHeightPx * 1.5f + 0.001f)
        assertEquals(600f, continuation.startPx + continuation.heightPx, 0.001f)
        assertEquals(0.64f, continuation.sourceStartFraction, 0.001f)
        assertTrue(continuation.drawSize.widthPx <= 96f && continuation.drawSize.heightPx <= 160f)
        assertEquals(continuation.heightPx, continuation.drawSize.heightPx * continuation.drawSize.scale, 0.001f)
        val full = heroArtworkGeometry(960f, 540f, 1920f, 1080f, true)
        assertEquals(null, heroArtworkContinuationLayout(full, 960f, 540f, 96f, 160f))
    }
    @Test
    fun widePanoramaDoesNotStretchItsDarkBottomEdgeAcrossTheEntireHero() {
        val frame = heroArtworkGeometry(430f, 645f, 1200f, 360f, true)
        val continuation = requireNotNull(heroArtworkContinuationLayout(frame, 430f, 645f, 96f, 160f))
        assertEquals(127.71f, continuation.overlapHeightPx, 0.001f)
        assertEquals(191.565f, continuation.mirroredHeightPx, 0.001f)
        assertEquals(98.685f, continuation.tailHeightPx, 0.001f)
        assertEquals(645f, continuation.startPx + continuation.heightPx, 0.001f)
        assertTrue(continuation.drawSize.widthPx <= 96f && continuation.drawSize.heightPx <= 160f)
        val sharpEdge = continuation.overlapHeightPx
        val reflectedEdge = sharpEdge + continuation.mirroredHeightPx
        assertEquals(continuation.sourceStartFraction, continuation.sourceFractionAt(0f), 0.0001f)
        assertEquals(0.76f, continuation.sourceFractionAt(sharpEdge), 0.0001f)
        // Never repeat the potentially black lower edge of a wide image.
        for (i in 0..100) {
            assertTrue(continuation.sourceFractionAt(continuation.heightPx * i / 100f) in 0.6399f..0.7601f)
        }
        assertEquals(continuation.sourceStartFraction, continuation.sourceFractionAt(reflectedEdge), 0.0001f)
        assertEquals(continuation.sourceStartFraction + continuation.tailSourceFraction,
            continuation.sourceFractionAt(continuation.heightPx), 0.0001f)
        // Adjacent samples meet at both turning rows instead of jumping to
        // a different part of the image at either seam.
        for (edge in listOf(sharpEdge, reflectedEdge)) {
            assertEquals(continuation.sourceFractionAt(edge - 0.01f),
                continuation.sourceFractionAt(edge + 0.01f), 0.001f)
        }
    }

    @Test
    fun panoramicHeightFloorTransitionsWithoutGeometryJumps() {
        for (boundary in listOf(1.8f, 2.4f)) {
            val left = heroArtworkGeometry(400f, 600f, (boundary - 0.0001f) * 1000f, 1000f, true)
            val right = heroArtworkGeometry(400f, 600f, (boundary + 0.0001f) * 1000f, 1000f, true)
            assertTrue(kotlin.math.abs(left.heightPx - right.heightPx) < 0.2f)
        }
        val floor = heroArtworkGeometry(430f, 645f, 4000f, 1000f, true)
        assertEquals(354.75f, floor.heightPx, 0.001f)
        assertEquals(1f, floor.maxMotionScale)
    }

    @Test
    fun sharpMaskUsesSmoothstepAndFinishesBeforeTheOriginalBottomEdge() {
        val frame = heroArtworkGeometry(430f, 645f, 1200f, 360f, true)
        val start = frame.fadeStartPx!! / frame.heightPx
        assertEquals(0.64f, start, 0.0001f)
        assertEquals(0.86f, frame.fadeEndPx!! / frame.heightPx, 0.0001f)
        assertEquals(1f, heroArtworkSharpAlpha(0f))
        assertEquals(0.84375f, heroArtworkSharpAlpha(0.25f))
        assertEquals(0.5f, heroArtworkSharpAlpha(0.5f))
        assertEquals(0.15625f, heroArtworkSharpAlpha(0.75f))
        assertEquals(0f, heroArtworkSharpAlpha(1f))
    }
}
