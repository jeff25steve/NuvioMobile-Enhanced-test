package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackdropFocusTest {

    private fun flatImageWithSubjectAt(subjectStartX: Int, subjectWidth: Int): SampledPixels {
        val w = 96
        val h = 54
        val pixels = IntArray(w * h) { 0xFF202830.toInt() }
        for (y in 10 until 40) {
            for (x in subjectStartX until subjectStartX + subjectWidth) {
                // Checkered, saturated block = lots of edges and colour.
                val on = (x + y) % 2 == 0
                pixels[y * w + x] = if (on) 0xFFE0A080.toInt() else 0xFF802010.toInt()
            }
        }
        return SampledPixels(pixels, w, h)
    }

    @Test
    fun subjectOnRightPullsFramingRight() {
        val profile = analyzeBackdropFocus(flatImageWithSubjectAt(subjectStartX = 70, subjectWidth = 20))
        assertTrue(profile.horizontalBias(visibleFraction = 0.5f) > 0.82f)
    }

    @Test
    fun subjectOnLeftPullsFramingLeft() {
        val profile = analyzeBackdropFocus(flatImageWithSubjectAt(subjectStartX = 4, subjectWidth = 20))
        assertTrue(profile.horizontalBias(visibleFraction = 0.5f) < -0.98f)
    }

    @Test
    fun centeredSubjectKeepsCenter() {
        val profile = analyzeBackdropFocus(flatImageWithSubjectAt(subjectStartX = 38, subjectWidth = 20))
        assertEquals(0f, profile.horizontalBias(visibleFraction = 0.5f))
    }

    @Test
    fun noCropMeansNoShift() {
        val profile = analyzeBackdropFocus(flatImageWithSubjectAt(subjectStartX = 70, subjectWidth = 20))
        assertEquals(0f, profile.horizontalBias(visibleFraction = 1f))
    }
}

class BackdropFocusDownsampleTest {
    @Test
    fun downsamplePreservesAspectRatioAndSamplesPixelCenters() {
        val pixels = IntArray(16) { it + 1 }

        val sampled = requireNotNull(downsampleArgb(pixels, width = 4, height = 4, targetWidth = 2))

        assertEquals(2, sampled.width)
        assertEquals(2, sampled.height)
        assertEquals(listOf(6, 8, 14, 16), sampled.pixels.toList())
    }

    @Test
    fun samplesOnlyTheRequiredScanlinesOfLargeBackdrops() {
        var reads = 0
        val sample = requireNotNull(sampleArgbRows(3840, 2160, 96) { y, row ->
            assertEquals(3840, row.size)
            reads++
            for (x in row.indices) row[x] = y * row.size + x
        })
        assertEquals(54, reads)
        assertEquals(96 * 54, sample.pixels.size)
        assertEquals(20 * 3840 + 20, sample.pixels.first())
        assertEquals(2140 * 3840 + 3820, sample.pixels.last())
    }

    @Test
    fun downsampleRejectsInvalidDimensionsAndInsufficientPixels() {
        val pixels = IntArray(3)

        assertNull(downsampleArgb(pixels, width = 0, height = 2, targetWidth = 1))
        assertNull(downsampleArgb(pixels, width = 2, height = 2, targetWidth = 1))
        assertNull(downsampleArgb(pixels, width = 2, height = 2, targetWidth = 0))
    }
}
