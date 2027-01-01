package com.nuvio.app.features.player

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class OwnerBoundNowPlayingPublicationTest {
    private data class Owner(val id: Int)

    @Test
    fun exactOwnerAndPublicationIdentitySurviveRetiredClear() {
        val state = OwnerBoundNowPlayingPublication<Any>()
        val first = Owner(1)
        val replacement = Owner(1)
        val sameValue = Any()
        val retired = state.publish(first, sameValue)
        val current = state.publish(replacement, sameValue)

        assertEquals(first, replacement)
        assertFalse(retired === current)
        assertSame(current, state.current())
        assertFalse(state.clear(first))
        assertSame(current, state.current())

        val updated = state.publish(replacement, sameValue)
        assertFalse(current === updated)
        assertSame(updated, state.current())
        assertTrue(state.clear(replacement))
        assertNull(state.current())
        assertTrue(state.clear(first)) // Retain the empty-service cleanup path.
    }

    @Test
    fun concurrentRetiredClearCannotEraseReplacementPublication() {
        val executor = Executors.newFixedThreadPool(2)
        try {
            repeat(32) {
                val state = OwnerBoundNowPlayingPublication<String>()
                val old = Any()
                val replacement = Any()
                state.publish(old, "old")
                val start = CountDownLatch(1)
                val clear = executor.submit<Boolean> {
                    check(start.await(5, TimeUnit.SECONDS))
                    state.clear(old)
                }
                val publish = executor.submit<OwnerBoundNowPlayingPublication.Entry<String>> {
                    check(start.await(5, TimeUnit.SECONDS))
                    state.publish(replacement, "new")
                }
                start.countDown()
                clear.get(5, TimeUnit.SECONDS)
                assertSame(publish.get(5, TimeUnit.SECONDS), state.current())
            }
        } finally {
            executor.shutdownNow()
        }
    }
}
