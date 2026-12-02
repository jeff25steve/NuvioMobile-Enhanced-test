package com.nuvio.app.features.home.components

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

class PosterGridColumnCountTest {
    @Test
    fun posterColumnsFollowAvailableContentWidthAcrossWindowSizes() {
        assertEquals(3, posterGridColumnCountForWidth(360.dp))
        assertEquals(3, posterGridColumnCountForWidth(600.dp))
        assertEquals(3, posterGridColumnCountForWidth(839.dp))
        assertEquals(4, posterGridColumnCountForWidth(840.dp))
        assertEquals(5, posterGridColumnCountForWidth(1000.dp))
        assertEquals(6, posterGridColumnCountForWidth(1200.dp))
        assertEquals(7, posterGridColumnCountForWidth(1400.dp))
    }
}
