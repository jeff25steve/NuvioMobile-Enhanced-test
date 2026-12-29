package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.details.MetadataAccessOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class ResumePromptOwnerTest {
    private class SyntheticRuntime {
        var generation = 1
        var live = true
        var row = "account-A:slot-1:row-A"
        var pending: String? = "video-A"

        fun capture(): ResumePromptOwner {
            val capturedRow = row
            val capturedGeneration = generation
            val metadata = MetadataAccessOwner(capturedRow) { action ->
                if (row != capturedRow) false else { action(); true }
            }
            return ResumePromptOwner(metadata, capturedGeneration) {
                live && generation == capturedGeneration
            }
        }

        fun consumeMarker(): String? = pending.also { pending = null }
    }

    @Test
    fun replacementInSameNumericSlotRejectsOldConsumeAndKeepsNewMarker() = runTest {
        val runtime = SyntheticRuntime()
        val previous = runtime.capture()
        runtime.row = "account-B:slot-1:row-B"
        runtime.pending = "video-B"
        assertFalse(previous.isCurrent())
        assertNull(consumeResumePromptWhileCurrent(previous, runtime::consumeMarker) {
            error("revoked old owner must not load")
        })
        assertEquals("video-B", runtime.pending)
        val current = runtime.capture()
        assertTrue(current.isCurrent())
        assertEquals("video-B", consumeResumePromptWhileCurrent(current, runtime::consumeMarker) { it })
        assertNull(runtime.pending)
        assertNull(consumeResumePromptWhileCurrent(current, runtime::consumeMarker) { it })
    }

    @Test
    fun replacementDuringSuspendedLookupRejectsOldResultAndKeepsNewMarker() = runTest {
        val runtime = SyntheticRuntime()
        val previous = runtime.capture()
        val lookupStarted = CompletableDeferred<Unit>()
        val finishLookup = CompletableDeferred<Unit>()
        val deferred = async {
            consumeResumePromptWhileCurrent(previous, runtime::consumeMarker) { marker ->
                lookupStarted.complete(Unit)
                finishLookup.await()
                marker
            }
        }
        lookupStarted.await()
        runtime.row = "account-A:slot-1:replacement-row"
        runtime.pending = "video-B"
        finishLookup.complete(Unit)
        assertNull(deferred.await())
        assertEquals("video-B", runtime.pending)
        assertEquals("video-B", consumeResumePromptWhileCurrent(runtime.capture(), runtime::consumeMarker) { it })
    }

    @Test
    fun cancellationDuringLookupPropagatesWithoutConsumingFutureMarker() = runTest {
        val runtime = SyntheticRuntime()
        val owner = runtime.capture()
        val lookupStarted = CompletableDeferred<Unit>()
        val finishLookup = CompletableDeferred<Unit>()
        val deferred = async {
            consumeResumePromptWhileCurrent(owner, runtime::consumeMarker) {
                lookupStarted.complete(Unit)
                finishLookup.await()
                it
            }
        }
        lookupStarted.await()
        runtime.pending = "future-marker"
        deferred.cancel()
        assertFailsWith<CancellationException> { deferred.await() }
        assertEquals("future-marker", runtime.pending)
    }

    @Test
    fun generationOrDisposeInvalidatesOldActionAndDoesNotMutateLocalState() {
        val runtime = SyntheticRuntime()
        val previous = runtime.capture()
        var writes = 0
        assertEquals(1, previous.readIfCurrent { ++writes })
        runtime.generation++
        assertNull(previous.readIfCurrent { ++writes })
        val current = runtime.capture()
        assertEquals(2, current.readIfCurrent { ++writes })
        runtime.live = false
        assertNull(current.readIfCurrent { ++writes })
        assertEquals(2, writes)
    }
}
