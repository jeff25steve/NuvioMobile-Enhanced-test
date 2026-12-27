package com.nuvio.app.features.profiles

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileSettingsOwnershipConcurrencyTest {
    @Test
    fun profileTransitionCannotInterleaveWithOwnedSynchronousWrites() {
        val gate = ProfileSettingsOwnership(1)
        val owner = gate.beginSelection(1) {}
        assertTrue(gate.finishSelection(owner))
        val profile = AtomicInteger(1)
        val entered = CountDownLatch(1)
        val switchAttempted = CountDownLatch(1)
        val switchFinished = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val commit = pool.submit<List<Int>> {
                gate.runIfCurrent(owner) {
                    val firstWriteProfile = profile.get()
                    entered.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                    listOf(firstWriteProfile, profile.get())
                } ?: emptyList()
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val switching = pool.submit {
                switchAttempted.countDown()
                gate.publishProfileIndex(2) { profile.set(2) }
                switchFinished.countDown()
            }
            assertTrue(switchAttempted.await(5, TimeUnit.SECONDS))
            assertFalse(switchFinished.await(100, TimeUnit.MILLISECONDS))
            release.countDown()
            assertEquals(listOf(1, 1), commit.get(5, TimeUnit.SECONDS))
            switching.get(5, TimeUnit.SECONDS)
            assertEquals(2, profile.get())
            assertNull(gate.runIfCurrent(owner) { error("stale write") })
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }
}
