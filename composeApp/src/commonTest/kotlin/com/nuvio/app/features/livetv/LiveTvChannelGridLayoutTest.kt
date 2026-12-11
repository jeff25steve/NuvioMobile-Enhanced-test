package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LiveTvChannelGridLayoutTest {

    @Test
    fun `row count uses ceiling division without materializing chunks`() {
        assertEquals(0, liveTvChannelGridRowCount(channelCount = 0, columns = 4))
        assertEquals(1, liveTvChannelGridRowCount(channelCount = 1, columns = 4))
        assertEquals(2, liveTvChannelGridRowCount(channelCount = 5, columns = 4))
        assertEquals(3, liveTvChannelGridRowCount(channelCount = 9, columns = 4))
        assertEquals(6, liveTvChannelGridRowCount(channelCount = 6, columns = 1))
        assertEquals(1, liveTvChannelGridRowCount(channelCount = 3, columns = 8))
    }

    @Test
    fun `row start indexes preserve channel order and final partial row`() {
        assertEquals(0, liveTvChannelGridRowStartIndex(rowIndex = 0, channelCount = 7, columns = 3))
        assertEquals(3, liveTvChannelGridRowStartIndex(rowIndex = 1, channelCount = 7, columns = 3))
        assertEquals(6, liveTvChannelGridRowStartIndex(rowIndex = 2, channelCount = 7, columns = 3))
    }

    @Test
    fun `row start rejects invalid columns and out of range rows`() {
        assertFailsWith<IllegalArgumentException> {
            liveTvChannelGridRowStartIndex(rowIndex = 0, channelCount = 5, columns = 0)
        }
        assertFailsWith<IllegalArgumentException> {
            liveTvChannelGridRowStartIndex(rowIndex = 2, channelCount = 5, columns = 3)
        }
    }
}
