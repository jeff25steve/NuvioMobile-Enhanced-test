package com.nuvio.app.features.home.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HeroIndicatorGeometryTest {
    private data class Dot(val index: Int, val left: Float, val right: Float, val visibility: Float)

    private fun dots(page: Int = 0, offset: Float = 0f, width: Float = 144f, rtl: Boolean = false): List<Dot> =
        buildList { forEachHeroIndicatorDot(8, page, offset, width, 1f, rtl) { i, l, r, v -> add(Dot(i, l, r, v)) } }

    @Test
    fun keepsExactExistingEightDotSpanAndPill() {
        assertEquals(144f, heroIndicatorSpan(8))
        val d = dots()
        assertEquals(Dot(0, 0f, 32f, 1f), d.first())
        assertEquals(Dot(1, 40f, 48f, 0f), d[1])
        assertEquals(144f, d.last().right)
        for (i in 0..7) {
            val width = d[i].right - d[i].left
            assertEquals(if (i == 0) 32f else 8f, width)
        }
    }

    @Test
    fun entirePillAndHalfGapMapToCorrectNonOverlappingLogicalPage() {
        fun hit(x: Float) = heroIndicatorDotAt(x, 8, 0, 0f, 144f, 1f, false)
        assertEquals(0, hit(31.99f))
        assertEquals(0, hit(35.99f))
        assertEquals(1, hit(36.01f))
        assertEquals(1, hit(40.01f))
        assertEquals(7, hit(143.99f))
        assertNull(hit(-1f))
        assertNull(hit(145f))
        assertNull(hit(Float.NaN))
    }

    @Test
    fun movementAndWrapPreserveSpanAndEveryPaintedInterval() {
        for (page in listOf(0, 7, Int.MAX_VALUE - 1)) {
            for (offset in listOf(-0.49f, 0f, 0.49f)) {
                val d = dots(page = page, offset = offset)
                assertEquals(1f, d.sumOf { it.visibility.toDouble() }.toFloat(), 0.001f)
                assertEquals(144f, d.last().right, 0.001f)
                for (dot in d) {
                    for (x in listOf(dot.left + 0.1f, (dot.left + dot.right) / 2f, dot.right - 0.1f)) {
                        assertEquals(dot.index, heroIndicatorDotAt(x, 8, page, offset, 144f, 1f, false))
                    }
                }
            }
        }
    }

    @Test
    fun rtlMirrorsAndNarrowConstraintsRemainWithinActualWidth() {
        val ltr = dots(page = 7, offset = 0.37f, width = 70f)
        val rtl = dots(page = 7, offset = 0.37f, width = 70f, rtl = true)
        for ((a, b) in ltr.zip(rtl)) {
            assertEquals(a.index, b.index)
            assertEquals(70f - a.right, b.left, 0.001f)
            assertEquals(70f - a.left, b.right, 0.001f)
            assertTrue(b.left >= -0.001f && b.right <= 70.001f)
            assertEquals(b.index, heroIndicatorDotAt((b.left + b.right) / 2f, 8, 7, 0.37f, 70f, 1f, true))
        }
    }

    @Test
    fun invalidDimensionsProduceNoSelectionAndBadOffsetSettlesSafely() {
        assertNull(heroIndicatorDotAt(0f, 1, 0, 0f, 48f, 1f, false))
        assertNull(heroIndicatorDotAt(0f, 8, 0, 0f, 0f, 1f, false))
        assertNull(heroIndicatorDotAt(0f, 8, 0, 0f, 48f, Float.NaN, false))
        assertEquals(dots(), dots(offset = Float.NaN))
    }

    @Test
    fun singleLensHasExactSettledPillAndFollowsAdjacentPagerContinuously() {
        fun lens(page: Int, offset: Float) = heroIndicatorLensGeometry(8, page, offset, 144f, 1f, false)!!
        assertEquals(HeroIndicatorLens(0f, 32f, 1f), lens(0, 0f))
        val next = lens(1, 0f)
        assertEquals(HeroIndicatorLens(16f, 48f, 1f), next)
        val midpointBefore = lens(0, 0.5f)
        val midpointAfter = lens(1, -0.5f)
        assertEquals(midpointBefore.left, midpointAfter.left, 0.001f)
        assertEquals(midpointBefore.right, midpointAfter.right, 0.001f)
        assertEquals(1f, midpointBefore.alpha)
        assertTrue(midpointBefore.right - midpointBefore.left > 32f)
        for (i in 0..100) {
            val p = i / 100f
            val l = lens(0, p)
            assertTrue(l.left >= 0f && l.right <= 144f && l.right > l.left)
        }
    }

    @Test
    fun wrapSeamNeverSweepsTheIntermediateDotsAndRtlMirrorsExactly() {
        fun lens(page: Int, offset: Float, rtl: Boolean = false) =
            heroIndicatorLensGeometry(8, page, offset, 144f, 1f, rtl)!!
        for (p in listOf(0.1f, 0.25f, 0.49f)) {
            val leaving = lens(7, p)
            val entering = lens(0, -(1f - p))
            assertTrue(leaving.left > 100f)
            assertEquals(leaving.left, entering.left, 0.001f)
            assertEquals(leaving.alpha, entering.alpha, 0.001f)
        }
        assertEquals(0f, lens(7, 0.5f).alpha)
        assertTrue(lens(0, -0.49f).right < 40f)
        for (p in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            val a = lens(3, p)
            val b = lens(3, p, rtl = true)
            assertEquals(144f - a.right, b.left, 0.001f)
            assertEquals(144f - a.left, b.right, 0.001f)
            assertEquals(a.alpha, b.alpha)
        }
    }

    @Test
    fun neutralDotsRemainLegibleExceptWhereTheSingleLensCoversThem() {
        val lens = HeroIndicatorLens(10f, 30f, 1f)
        assertEquals(1f, heroIndicatorNeutralDotAlpha(0f, 8f, lens))
        assertEquals(0f, heroIndicatorNeutralDotAlpha(14f, 22f, lens))
        assertEquals(0.5f, heroIndicatorNeutralDotAlpha(6f, 14f, lens))
        assertEquals(1f, heroIndicatorNeutralDotAlpha(14f, 22f, lens.copy(alpha = 0f)))
        assertNull(heroIndicatorLensGeometry(8, 0, 0f, 0f, 1f, false))
    }

}
