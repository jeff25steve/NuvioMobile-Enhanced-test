package com.nuvio.app.features.player

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LatestArtworkWorkTest {
    @Test
    fun replacementCancelsActiveAndDiscardsQueuedWorkBeforeItStarts() {
        val work = LatestArtworkWork()
        val active = CountDownLatch(1)
        val unblock = CountDownLatch(1)
        val latestDone = CountDownLatch(1)
        val firstCancelled = AtomicInteger()
        val skippedCancelled = AtomicInteger()
        val staleStarts = AtomicInteger()
        try {
            work.replace(cancel = { firstCancelled.incrementAndGet() }, run = {
                active.countDown()
                unblock.await(5, TimeUnit.SECONDS)
            })
            assertTrue(active.await(5, TimeUnit.SECONDS))
            repeat(100) {
                work.replace(cancel = { skippedCancelled.incrementAndGet() }, run = { staleStarts.incrementAndGet() })
            }
            work.replace(cancel = {}, run = { latestDone.countDown() })
            assertEquals(1, firstCancelled.get())
            assertEquals(100, skippedCancelled.get())
            unblock.countDown()
            assertTrue(latestDone.await(5, TimeUnit.SECONDS))
            assertEquals(0, staleStarts.get())
        } finally {
            unblock.countDown()
            work.close()
        }
    }

    @Test
    fun clearCancelsActiveAndRemovesPendingWithoutPoisoningNextRequest() {
        val work = LatestArtworkWork()
        val active = CountDownLatch(1)
        val unblock = CountDownLatch(1)
        val latestDone = CountDownLatch(1)
        val cancelled = AtomicInteger()
        val staleStarts = AtomicInteger()
        try {
            work.replace(cancel = { cancelled.incrementAndGet() }, run = {
                active.countDown()
                unblock.await(5, TimeUnit.SECONDS)
            })
            assertTrue(active.await(5, TimeUnit.SECONDS))
            work.replace(cancel = { cancelled.incrementAndGet() }, run = { staleStarts.incrementAndGet() })
            work.clear()
            assertEquals(2, cancelled.get())
            work.replace(cancel = {}, run = { latestDone.countDown() })
            unblock.countDown()
            assertTrue(latestDone.await(5, TimeUnit.SECONDS))
            assertEquals(0, staleStarts.get())
        } finally {
            unblock.countDown()
            work.close()
        }
    }
}
