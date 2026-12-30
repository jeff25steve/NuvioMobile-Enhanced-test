package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayerChapterPanelLayoutTest {
    @Test
    fun portraitLargeTextGetsReadableWidthWithoutOverflowingViewport() {
        val layout = playerChapterPanelLayout(320f, 640f, 2f)
        assertTrue(layout.widthDp >= 300f)
        assertTrue(layout.widthDp <= 320f)
        assertTrue(layout.heightDp <= 640f)
        assertTrue(layout.stackRows)
        assertFalse(layout.inlineReturnAction)
    }

    @Test
    fun compactLandscapeLargeTextUsesRoomForTitlesAndTouchControls() {
        val layout = playerChapterPanelLayout(640f, 320f, 2f)
        assertTrue(layout.widthDp >= 340f)
        assertTrue(layout.heightDp >= 290f)
        assertTrue(layout.widthDp <= 640f)
        assertTrue(layout.heightDp <= 320f)
        assertTrue(layout.stackRows)
    }

    @Test
    fun roomyRegularTextRetainsExistingPanelProportions() {
        val layout = playerChapterPanelLayout(1200f, 800f, 1f)
        assertEquals(456f, layout.widthDp, 0.01f)
        assertEquals(544f, layout.heightDp, 0.01f)
        assertFalse(layout.stackRows)
    }

    @Test
    fun veryShortViewportKeepsTheContextualActionInTheExistingHeaderRow() {
        val layout = playerChapterPanelLayout(640f, 240f, 2f)
        assertTrue(layout.heightDp <= 240f)
        assertTrue(layout.inlineReturnAction)
        assertTrue(layout.stackRows)
        assertFalse(playerChapterPanelLayout(640f, 320f, 2f).inlineReturnAction)
        assertTrue(playerChapterPanelLayout(640f, 320f, 3f).inlineReturnAction)
    }

    @Test
    fun tinyOrInvalidGeometryRemainsBounded() {
        val tiny = playerChapterPanelLayout(80f, 60f, Float.NaN)
        assertTrue(tiny.widthDp in 0f..80f)
        assertTrue(tiny.heightDp in 0f..60f)
        assertTrue(tiny.stackRows)
        val invalid = playerChapterPanelLayout(Float.POSITIVE_INFINITY, -1f, 1f)
        assertEquals(0f, invalid.widthDp)
        assertEquals(0f, invalid.heightDp)
    }

    @Test
    fun partiallyVisibleChapterIsNotOffscreenAndInvalidLayoutIsNotEvidence() {
        assertTrue(chapterRowIntersectsViewport(-10, 11, 0, 100))
        assertTrue(chapterRowIntersectsViewport(99, 20, 0, 100))
        assertFalse(chapterRowIntersectsViewport(-10, 10, 0, 100))
        assertFalse(chapterRowIntersectsViewport(100, 20, 0, 100))
        assertFalse(chapterRowIntersectsViewport(20, 0, 0, 100))
        assertFalse(chapterRowIntersectsViewport(20, 30, 50, 50))
        assertTrue(chapterRowIntersectsViewport(Int.MAX_VALUE - 10, 20, Int.MAX_VALUE - 20, Int.MAX_VALUE))
    }
}
