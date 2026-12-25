package com.nuvio.app.features.player

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerScrubSeeksTest {
    @Test
    fun onlyNewestTargetPerFrameIncludingReversals() = runTest {
        val sent = mutableListOf<Long>()
        val seeks = PlayerScrubSeeks(this, { delay(16) }) { sent += it }
        repeat(100) { seeks.offer(it.toLong()) }
        delay(17)
        seeks.offer(200)
        seeks.offer(25)
        delay(17)
        assertEquals(listOf(99L, 25L), sent)
    }

    @Test
    fun finalSeekCannotBeOverwrittenByAnEarlierDrag() = runTest {
        val sent = mutableListOf<Long>()
        val seeks = PlayerScrubSeeks(this, { delay(16) }) { sent += it }
        seeks.offer(500)
        delay(8)
        seeks.cancel()
        sent += 510L
        delay(20)
        assertEquals(listOf(510L), sent)
    }

    @Test
    fun newGestureAfterCancellationStartsClean() = runTest {
        val sent = mutableListOf<Long>()
        val seeks = PlayerScrubSeeks(this, { delay(16) }) { sent += it }
        seeks.offer(100)
        seeks.cancel()
        seeks.offer(0)
        delay(17)
        assertEquals(listOf(0L), sent)
    }
}
