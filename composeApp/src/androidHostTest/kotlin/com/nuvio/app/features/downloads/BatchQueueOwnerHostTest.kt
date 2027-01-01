package com.nuvio.app.features.downloads

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull

class BatchQueueOwnerHostTest {
    @Test
    fun retiredOwnerCannotStartResolver() = runTest {
        var requests = 0
        val result = resolveOwnedBatchSource(isCurrent = { false }) {
            requests++
            "resolved"
        }
        assertNull(result)
        assertEquals(0, requests)
    }

    @Test
    fun sameIndexReplacementAndAwayBackCannotActOnDelayedResolver() = runTest {
        val original = BatchSourceOwnerStamp(1, "profile", "account", 1)
        var current = original
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var actionable: String? = "unexpected"
        val job = launch {
            actionable = resolveOwnedBatchSource(isCurrent = { original == current }) {
                entered.complete(Unit)
                release.await()
                "resolved"
            }
        }
        entered.await()
        current = BatchSourceOwnerStamp(2, "other", "account", 2)
        current = BatchSourceOwnerStamp(1, "profile", "account", 3)
        release.complete(Unit)
        job.join()
        assertNull(actionable)
    }

    @Test
    fun legitimateCurrentOwnerStillReceivesExactlyOneResolvedSource() = runTest {
        var requests = 0
        val result = resolveOwnedBatchSource(isCurrent = { true }) {
            requests++
            "resolved"
        }
        assertEquals("resolved", result)
        assertEquals(1, requests)
    }

    @Test
    fun cancellationDoesNotPublishAResolvedValue() = runTest {
        val entered = CompletableDeferred<Unit>()
        var completed = false
        var unwound = false
        val job = launch {
            resolveOwnedBatchSource(isCurrent = { true }) {
                entered.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    unwound = true
                }
            }
            completed = true
        }
        entered.await()
        job.cancelAndJoin()
        assertTrue(unwound)
        assertFalse(completed)
    }
}
