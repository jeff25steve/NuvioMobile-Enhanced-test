package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryCloudFormattingTest {
    @Test
    fun formatsFractionalGigabytesWithoutChangingExistingUnits() {
        assertEquals("1.5 GB", formatCloudBytes(1_610_612_736L))
    }

    @Test
    fun formatsGigabyteValuesLargerThanIntWithoutOverflow() {
        val bytes = 300_000_000L * 1024L * 1024L * 1024L
        assertEquals("300000000.0 GB", formatCloudBytes(bytes))
    }

    @Test
    fun nonPositiveCloudSizesRemainZero() {
        assertEquals("0 B", formatCloudBytes(0L))
        assertEquals("0 B", formatCloudBytes(-1L))
    }
}
