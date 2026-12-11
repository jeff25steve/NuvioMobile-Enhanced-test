package com.nuvio.app.features.downloads

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AndroidDownloadKeyedMutexTest {
    @Test
    fun actionsForTheSameKeyNeverOverlapAndResumeInOrder() = runBlocking {
        val keyedMutex = KeyedMutex<String>()
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val secondEntered = CompletableDeferred<Unit>()

        val first = async(start = CoroutineStart.UNDISPATCHED) {
            keyedMutex.withLock("same-file") {
                firstEntered.complete(Unit)
                releaseFirst.await()
            }
        }
        firstEntered.await()

        val second = async(start = CoroutineStart.UNDISPATCHED) {
            keyedMutex.withLock("same-file") {
                secondEntered.complete(Unit)
            }
        }

        assertFalse(secondEntered.isCompleted, "A second transfer for the same key must wait")
        releaseFirst.complete(Unit)
        withTimeout(2_000L) {
            first.await()
            second.await()
        }
        assertTrue(secondEntered.isCompleted)
    }

    @Test
    fun differentKeysCanMakeProgressConcurrently() = runBlocking {
        val keyedMutex = KeyedMutex<String>()
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val secondEntered = CompletableDeferred<Unit>()

        val first = async(start = CoroutineStart.UNDISPATCHED) {
            keyedMutex.withLock("file-a") {
                firstEntered.complete(Unit)
                releaseFirst.await()
            }
        }
        firstEntered.await()

        val second = async(start = CoroutineStart.UNDISPATCHED) {
            keyedMutex.withLock("file-b") {
                secondEntered.complete(Unit)
            }
        }

        assertTrue(
            secondEntered.isCompleted,
            "A slow transfer for one file must not block an unrelated file",
        )
        releaseFirst.complete(Unit)
        withTimeout(2_000L) {
            first.await()
            second.await()
        }
        Unit
    }

    @Test
    fun cancellingAWaitingCallerDoesNotStrandLaterCallers() = runBlocking {
        val keyedMutex = KeyedMutex<String>()
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val laterEntered = CompletableDeferred<Unit>()

        val first = async(start = CoroutineStart.UNDISPATCHED) {
            keyedMutex.withLock("same-file") {
                firstEntered.complete(Unit)
                releaseFirst.await()
            }
        }
        firstEntered.await()

        val cancelledWaiter = async(start = CoroutineStart.UNDISPATCHED) {
            keyedMutex.withLock("same-file") {
                error("A cancelled waiter must never enter the critical section")
            }
        }
        cancelledWaiter.cancelAndJoin()

        releaseFirst.complete(Unit)
        first.await()

        withTimeout(2_000L) {
            keyedMutex.withLock("same-file") {
                laterEntered.complete(Unit)
            }
            laterEntered.await()
        }
        assertEquals(true, laterEntered.isCompleted)
    }

    @Test
    fun throwingActionReleasesTheKeyForTheNextTransfer() = runBlocking {
        val keyedMutex = KeyedMutex<String>()
        val nextActionEntered = CompletableDeferred<Unit>()

        val failure = runCatching {
            keyedMutex.withLock("same-file") {
                throw IllegalStateException("simulated transfer failure")
            }
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals("simulated transfer failure", failure?.message)

        withTimeout(2_000L) {
            keyedMutex.withLock("same-file") {
                nextActionEntered.complete(Unit)
            }
        }
        assertTrue(nextActionEntered.isCompleted)
    }
}
