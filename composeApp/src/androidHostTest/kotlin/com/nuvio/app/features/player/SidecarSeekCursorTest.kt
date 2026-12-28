package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.extractor.text.CuesWithTiming
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SidecarSeekCursorTest {
    @Test
    fun largeForwardSeekNeverAppendsExpiredHistoricalCues() {
        val list = List(100_000) { index -> CuesWithTiming(emptyList(), index * 1_000L, 500L) }
        val active = CountingCueList()
        val target = 99_999_100L

        val next = advanceSortedSidecarEntries(list, active, 0, target)

        assertEquals(listOf(list.last()), active)
        assertEquals(list.size, next)
        assertEquals(1, active.additions)
        assertEquals(1, active.peakSize)
    }

    @Test
    fun exactEndIsExcludedButUnknownEndRemainsActive() {
        val ended = CuesWithTiming(emptyList(), 0, 10)
        val unknownEnd = CuesWithTiming(emptyList(), 5, C.TIME_UNSET)
        val starting = CuesWithTiming(emptyList(), 10, 5)
        val zeroDuration = CuesWithTiming(emptyList(), 10, 0)
        val entries = listOf(ended, unknownEnd, starting, zeroDuration)
        val active = ArrayList<CuesWithTiming>()

        val next = advanceSortedSidecarEntries(entries, active, 0, 10)

        assertEquals(4, next)
        assertEquals(listOf(unknownEnd, starting), active)
        assertEquals(4, advanceSortedSidecarEntries(entries, active, next, 15))
        assertEquals(listOf(unknownEnd), active)
    }

    @Test
    fun forwardAndBackwardSeeksPreserveOverlapsAndOpenEndedCues() {
        val random = Random(865)
        repeat(300) {
            var nextStart = 0L
            val entries = List(200) { index ->
                nextStart += random.nextLong(0, 5_000)
                val duration = if (index % 73 == 0) C.TIME_UNSET else random.nextLong(0, 30_000)
                CuesWithTiming(emptyList(), nextStart, duration)
            }
            val active = ArrayList<CuesWithTiming>()
            var nextIndex = 0
            var previousPosition = -1L
            repeat(80) {
                val position = random.nextLong(0, nextStart + 10_000)
                if (position < previousPosition) {
                    active.clear()
                    nextIndex = 0
                }
                nextIndex = advanceSortedSidecarEntries(entries, active, nextIndex, position)
                previousPosition = position
                val oracle = legacyActiveSidecarEntries(entries, position)
                assertEquals(oracle, active)
                assertEquals(entries.count { it.startTimeUs <= position }, nextIndex)
            }
        }
    }

    private class CountingCueList : ArrayList<CuesWithTiming>() {
        var additions = 0
            private set
        var peakSize = 0
            private set

        override fun add(element: CuesWithTiming): Boolean {
            additions++
            val result = super.add(element)
            peakSize = maxOf(peakSize, size)
            return result
        }
    }
}
