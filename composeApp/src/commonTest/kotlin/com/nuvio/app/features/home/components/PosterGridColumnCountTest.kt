package com.nuvio.app.features.home.components

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

class PosterGridColumnCountTest {
    @Test
    fun posterColumnsFollowAvailableContentWidthAcrossWindowSizes() {
        assertEquals(3, posterGridColumnCountForWidth(360.dp))
        assertEquals(4, posterGridColumnCountForWidth(600.dp))
        assertEquals(4, posterGridColumnCountForWidth(839.dp))
        assertEquals(5, posterGridColumnCountForWidth(840.dp))
        assertEquals(6, posterGridColumnCountForWidth(1000.dp))
        assertEquals(7, posterGridColumnCountForWidth(1200.dp))
        assertEquals(7, posterGridColumnCountForWidth(1400.dp))
    }

    @Test
    fun narrowPhoneWidthsUseTwoColumnsBeforePosterCellsBecomeTooNarrow() {
        assertEquals(2, posterGridColumnCountForWidth(320.dp))
        assertEquals(2, posterGridColumnCountForWidth(331.dp))
        assertEquals(3, posterGridColumnCountForWidth(332.dp))
        assertEquals(3, posterGridColumnCountForWidth(360.dp))
    }

    @Test
    fun densePosterGridAddsOnlyAReadableExtraColumn() {
        assertEquals(3, posterGridColumnCountForWidth(360.dp, dense = true))
        assertEquals(4, posterGridColumnCountForWidth(600.dp, dense = true))
        assertEquals(4, posterGridColumnCountForWidth(639.dp, dense = true))
        assertEquals(5, posterGridColumnCountForWidth(640.dp, dense = true))
        assertEquals(5, posterGridColumnCountForWidth(700.dp, dense = true))
        assertEquals(6, posterGridColumnCountForWidth(840.dp, dense = true))
        assertEquals(7, posterGridColumnCountForWidth(1000.dp, dense = true))
        assertEquals(7, posterGridColumnCountForWidth(1200.dp, dense = true))
        assertEquals(5, posterGridColumnCountForWidth(1000.dp, fontScale = 1.3f, dense = true))
        assertEquals(5, posterGridColumnCountForWidth(1400.dp, fontScale = 1.6f, dense = true))
    }

    @Test
    fun posterColumnsRespectLargerSystemTextWithoutShrinkingThePosters() {
        assertEquals(4, posterGridColumnCountForWidth(600.dp, fontScale = 1f))
        assertEquals(3, posterGridColumnCountForWidth(600.dp, fontScale = 1.3f))
        assertEquals(2, posterGridColumnCountForWidth(600.dp, fontScale = 1.6f))
        assertEquals(5, posterGridColumnCountForWidth(1000.dp, fontScale = 1.3f))
        assertEquals(5, posterGridColumnCountForWidth(1400.dp, fontScale = 1.6f))
    }

    @Test
    fun posterRatingBadgeOnlyAcceptsValidImdbScores() {
        assertEquals("8.4", posterGridRatingLabel(" 8.4 "))
        assertEquals("10", posterGridRatingLabel("10"))
        assertEquals("0", posterGridRatingLabel("0"))
        assertEquals(null, posterGridRatingLabel(null))
        assertEquals(null, posterGridRatingLabel(""))
        assertEquals(null, posterGridRatingLabel("N/A"))
        assertEquals(null, posterGridRatingLabel("8.4/10"))
        assertEquals(null, posterGridRatingLabel("-1"))
        assertEquals(null, posterGridRatingLabel("10.1"))
    }
}
