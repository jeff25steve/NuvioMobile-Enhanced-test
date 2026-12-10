package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals

class DeviceStorageBarFractionsTest {
    @Test
    fun fullStorageReportsNoFreeSpaceSegment() {
        val fractions = calculateStorageBarFractions(
            totalBytes = 1_000L,
            appDownloadsBytes = 200L,
            usedBytes = 1_000L,
        )

        assertEquals(0.2f, fractions.downloads, 0.0001f)
        assertEquals(0.8f, fractions.other, 0.0001f)
        assertEquals(0f, fractions.free, 0.0001f)
    }

    @Test
    fun partiallyUsedStorageAllocatesOnlyTheActualFreeFraction() {
        val fractions = calculateStorageBarFractions(
            totalBytes = 1_000L,
            appDownloadsBytes = 200L,
            usedBytes = 600L,
        )

        assertEquals(0.2f, fractions.downloads, 0.0001f)
        assertEquals(0.4f, fractions.other, 0.0001f)
        assertEquals(0.4f, fractions.free, 0.0001f)
    }

    @Test
    fun downloadUsageIsClampedWhenItExceedsTotalCapacity() {
        val fractions = calculateStorageBarFractions(
            totalBytes = 1_000L,
            appDownloadsBytes = 1_500L,
            usedBytes = 1_500L,
        )

        assertEquals(1f, fractions.downloads, 0.0001f)
        assertEquals(0f, fractions.other, 0.0001f)
        assertEquals(0f, fractions.free, 0.0001f)
    }

    @Test
    fun nonPositiveCapacityProducesNoSegments() {
        val fractions = calculateStorageBarFractions(
            totalBytes = 0L,
            appDownloadsBytes = 0L,
            usedBytes = 0L,
        )

        assertEquals(0f, fractions.downloads)
        assertEquals(0f, fractions.other)
        assertEquals(0f, fractions.free)
    }
}
