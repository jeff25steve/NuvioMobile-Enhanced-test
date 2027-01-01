package com.nuvio.app.features.profiles

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProfileSelectionLayoutTest {
    @Test
    fun narrowPhoneKeepsEqualUncrampedAvatarCards() {
        val result = profileSelectionGrid(320f, 1f, tablet = false)
        assertEquals(2, result.columns)
        assertEquals(126f, result.cardWidthDp)
        assertTrue(result.cardWidthDp >= 110f + 16f)
        assertFits(320f, result)
    }

    @Test
    fun largeTextAndVeryNarrowPhoneUseOneWiderCardRatherThanClipSecond() {
        val large = profileSelectionGrid(320f, 2f, tablet = false)
        assertEquals(1, large.columns)
        assertEquals(220f, large.cardWidthDp)
        assertFits(320f, large)
        val narrow = profileSelectionGrid(280f, 1f, tablet = false)
        assertEquals(1, narrow.columns)
        assertEquals(150f, narrow.cardWidthDp)
        assertFits(280f, narrow)
    }

    @Test
    fun roomyStandardKeepsExistingCardSpacingAndWidth() {
        val phone = profileSelectionGrid(400f, 1f, tablet = false)
        assertEquals(2, phone.columns)
        assertEquals(150f, phone.cardWidthDp)
        assertEquals(20f, phone.gapDp)
        assertFits(400f, phone)
        val tablet = profileSelectionGrid(1024f, 1f, tablet = true)
        assertEquals(150f, tablet.cardWidthDp)
        assertEquals(20f, tablet.gapDp)
    }

    @Test
    fun invalidConstraintsDoNotCreateNegativeOrInfiniteCardWidths() {
        for (invalid in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            val result = profileSelectionGrid(invalid, Float.NaN, tablet = false)
            assertEquals(1, result.columns)
            assertEquals(0f, result.cardWidthDp)
        }
    }

    private fun assertFits(windowDp: Float, result: ProfileSelectionGrid) {
        assertTrue(result.columns * result.cardWidthDp + (result.columns - 1) * result.gapDp <= windowDp - 48f)
    }
}
