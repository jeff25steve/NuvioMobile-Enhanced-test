package com.nuvio.app.features.debrid

import com.nuvio.app.features.profiles.ProfileSettingsOwnership
import com.nuvio.app.core.auth.AuthSessionGeneration
import com.nuvio.app.core.auth.AuthSessionOperationGate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DebridCredentialOperationTest {
    private val profiles = ProfileSettingsOwnership(1)
    private var authGeneration = 0

    private fun select(id: Int) = profiles.beginSelection(id) {}.also {
        assertTrue(profiles.finishSelection(it))
    }

    private fun capture(profileId: Int): DebridCredentialOperation {
        val owner = checkNotNull(profiles.capture(profileId))
        val generation = authGeneration
        return DebridCredentialOperation { action ->
            generation == authGeneration && profiles.runIfCurrent(owner) { action(); true } == true
        }
    }

    @Test
    fun `owner watcher revokes when the same profile is reselected`() = runTest {
        val owner = select(1)
        val observing = CompletableDeferred<Unit>()
        val operation = DebridCredentialOperation(profiles.revocations.map { observing.complete(Unit); Unit }) { action ->
            profiles.runIfCurrent(owner) { action(); true } == true
        }
        val revoked = async { operation.awaitRevocation() }
        observing.await()
        assertFalse(revoked.isCompleted)
        select(1)
        withTimeout(5_000) { revoked.await() }
        assertFalse(operation.isCurrent())
        assertTrue(capture(1).isCurrent())
    }

    @Test
    fun `owner watcher revokes on auth reset reservation before published auth state changes`() = runTest {
        val resetGate = AuthSessionOperationGate()
        val generations = AuthSessionGeneration()
        val expected = generations.begin()
        val observing = CompletableDeferred<Unit>()
        val operation = DebridCredentialOperation(
            combine(resetGate.resetRevisions, generations.revisions) { _, _ -> observing.complete(Unit); Unit },
        ) { action ->
            var ran = false
            resetGate.runIfOpen { generations.runIfCurrent(expected) { action(); ran = true } }
            ran
        }
        val revoked = async { operation.awaitRevocation() }
        observing.await()
        assertFalse(revoked.isCompleted)
        resetGate.beginReset()
        try {
            withTimeout(5_000) { revoked.await() }
            assertFalse(operation.isCurrent())
        } finally {
            resetGate.endReset()
        }
    }

    @Test
    fun `reset reservation permanently revokes old dialog even if gate reopens before observer runs`() = runTest {
        val gate = AuthSessionOperationGate()
        val generations = AuthSessionGeneration()
        val expectedGeneration = generations.begin()
        val expectedReset = checkNotNull(gate.captureOpenResetRevision { it })
        val observing = CompletableDeferred<Unit>()
        val operation = DebridCredentialOperation(
            gate.resetRevisions.map { observing.complete(Unit); Unit },
        ) { action ->
            var ran = false
            gate.runIfOpenAtResetRevision(expectedReset) {
                generations.runIfCurrent(expectedGeneration) { action(); ran = true }
            }
            ran
        }
        val revoked = async { operation.awaitRevocation() }
        observing.await()
        assertFalse(revoked.isCompleted)
        // No scheduling point for the observer and no session generation increment.
        gate.beginReset()
        gate.endReset()
        assertFalse(operation.isCurrent())
        assertTrue(gate.runIfOpen {})
        assertEquals(expectedGeneration, generations.current())
        withTimeout(5_000) { revoked.await() }
        assertFalse(gate.runIfOpenAtResetRevision(expectedReset) { error("Old dialog ran") })
        val replacement = checkNotNull(gate.captureOpenResetRevision { it })
        assertTrue(gate.runIfOpenAtResetRevision(replacement) {})
    }

    @Test
    fun `owner watcher revokes on auth generation change without reset`() = runTest {
        val generations = AuthSessionGeneration()
        val expected = generations.begin()
        val observing = CompletableDeferred<Unit>()
        val operation = DebridCredentialOperation(generations.revisions.map { observing.complete(Unit); Unit }) { action ->
            generations.runIfCurrent(expected, action)
        }
        val revoked = async { operation.awaitRevocation() }
        observing.await()
        assertFalse(revoked.isCompleted)
        generations.invalidate()
        withTimeout(5_000) { revoked.await() }
        assertFalse(operation.isCurrent())
    }

    @Test
    fun `delayed validation cannot write to replacement or reselected profile`() = runTest {
        select(1)
        val operation = capture(1)
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var writes = 0
        val old = async {
            operation.validateAndCommit(
                validate = { started.complete(Unit); finish.await(); true },
                commit = { writes += 1 },
            )
        }
        started.await()
        select(2)
        select(1)
        finish.complete(Unit)
        assertEquals(DebridCredentialCommit.Stale, old.await())
        assertEquals(0, writes)
        assertEquals(DebridCredentialCommit.Committed, capture(1).validateAndCommit({ true }) { writes += 1 })
        assertEquals(1, writes)
    }

    @Test
    fun `stale account operation rejects pending code storage and validation admission`() = runTest {
        select(1)
        val operation = capture(1)
        authGeneration += 1
        var attempted = false
        var writes = 0
        assertFalse(operation.runIfCurrent { writes += 1 })
        assertEquals(DebridCredentialCommit.Stale, operation.validateAndCommit({ attempted = true; true }) { writes += 1 })
        assertFalse(attempted)
        assertEquals(0, writes)
        assertTrue(capture(1).runIfCurrent { writes += 1 })
        assertEquals(1, writes)
    }

    @Test
    fun `late device attempt cannot clear newer pending session in same profile`() {
        select(1)
        val operation = capture(1)
        var pending: String? = "new"
        var writes = 0
        assertFalse(operation.commitPending("old", { pending }) {
            pending = null
            writes += 1
        })
        assertEquals("new", pending)
        assertTrue(operation.commitPending("new", { pending }) {
            pending = null
            writes += 1
        })
        assertEquals(null, pending)
        assertEquals(1, writes)
    }

    @Test
    fun `dismissal cancels commit even if validation finishes noncancellably`() = runTest {
        select(1)
        val operation = capture(1)
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var writes = 0
        val pending = async {
            operation.validateAndCommit(
                validate = {
                    withContext(NonCancellable) {
                        started.complete(Unit)
                        finish.await()
                        true
                    }
                },
                commit = { writes += 1 },
            )
        }
        started.await()
        pending.cancel()
        finish.complete(Unit)
        pending.join()
        assertTrue(pending.isCancelled)
        assertEquals(0, writes)
    }

    @Test
    fun `fenced dialog read pins current owner value and never reads replacement value`() {
        select(1)
        val operation = capture(1)
        var storage = "synthetic-current"
        var reads = 0
        val initial = operation.readIfCurrent { reads++; storage }
        assertEquals("synthetic-current", initial)
        select(2)
        storage = "synthetic-replacement"
        assertNull(operation.readIfCurrent { reads++; storage })
        assertEquals("synthetic-current", initial)
        assertEquals(1, reads)
    }

    @Test
    fun `same owner invalid validation does not commit`() = runTest {
        select(1)
        var writes = 0
        assertEquals(DebridCredentialCommit.Invalid, capture(1).validateAndCommit({ false }) { writes += 1 })
        assertEquals(0, writes)
    }

    @Test
    fun `pending state stays owned across a late device authorization result`() = runTest {
        select(1)
        val stale = capture(1)
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val pending = mutableMapOf<Int, String>()
        val result = async {
            started.complete(Unit)
            finish.await()
            stale.runIfCurrent { pending[2] = "stale" }
        }
        started.await()
        select(2)
        val current = capture(2)
        assertTrue(current.runIfCurrent { pending[2] = "new" })
        finish.complete(Unit)
        assertFalse(result.await())
        assertFalse(stale.runIfCurrent { pending.remove(2) })
        assertEquals(mapOf(2 to "new"), pending)
    }
}
