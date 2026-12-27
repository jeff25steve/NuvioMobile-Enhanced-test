package com.nuvio.app.features.profiles

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileSettingsOwnershipTest {
    @Test
    fun onlyFinishedSelectionMayReadOrCommitSettings() {
        val gate = ProfileSettingsOwnership(1)
        assertNull(gate.capture(1))
        val selecting = gate.beginSelection(1) {}
        assertNull(gate.capture(1))
        assertNull(gate.runIfCurrent(selecting) { error("settings not loaded") })
        assertTrue(gate.finishSelection(selecting))
        assertEquals(selecting, gate.capture(1))
        assertEquals("valid", gate.runIfCurrent(selecting) { "valid" })
    }

    @Test
    fun switchedOrReselectedProfileCannotReuseOldLease() {
        val gate = ProfileSettingsOwnership(1)
        val a = gate.beginSelection(1) {}
        assertTrue(gate.finishSelection(a))
        var activeProfile = 1
        gate.publishProfileIndex(2) { activeProfile = 2 }
        assertEquals(2, activeProfile)
        assertNull(gate.capture(2))
        assertNull(gate.runIfCurrent(a) { error("obsolete local write") })
        val b = gate.beginSelection(2) {}
        assertTrue(gate.finishSelection(b))
        val newA = gate.beginSelection(1) { activeProfile = 1 }
        assertFalse(gate.finishSelection(a))
        assertTrue(gate.finishSelection(newA))
        assertNull(gate.runIfCurrent(a) { error("ABA local write") })
        assertEquals(newA, assertNotNull(gate.capture(1)))
        val sameA = gate.beginSelection(1) {}
        assertNull(gate.runIfCurrent(newA) { error("same-index reload in progress") })
        assertTrue(gate.finishSelection(sameA))
    }

    @Test
    fun staleReloadCompletionCannotMarkReplacementReady() {
        val gate = ProfileSettingsOwnership(1)
        val old = gate.beginSelection(1) {}
        val replacement = gate.beginSelection(3) {}
        assertFalse(gate.finishSelection(old))
        assertNull(gate.capture(3))
        assertTrue(gate.finishSelection(replacement))
        assertEquals(replacement, gate.capture(3))
    }

    @Test
    fun explicitAccountClearRevokesEvenWhenProfileIndexIsTheSame() {
        val gate = ProfileSettingsOwnership(1)
        val a = gate.beginSelection(1) {}
        assertTrue(gate.finishSelection(a))
        gate.invalidate()
        assertNull(gate.capture(1))
        assertNull(gate.runIfCurrent(a) { error("cleared account") })
    }

    @Test
    fun backgroundProfilePublicationDoesNotInterruptSelectionReload() {
        val gate = ProfileSettingsOwnership(1)
        val selection = gate.beginSelection(2) {}
        assertNull(gate.runIfNotSelecting { error("background index publication during reload") })
        gate.cancelSelection(selection)
        assertEquals("allowed after cancellation", gate.runIfNotSelecting { "allowed after cancellation" })
        assertNull(gate.capture(2))
        val retry = gate.beginSelection(2) {}
        assertTrue(gate.finishSelection(retry))
        assertEquals("allowed after ready", gate.runIfNotSelecting { "allowed after ready" })
    }

    @Test
    fun delayedRemoteResultCannotWriteAfterProfileRoundTrip() = runBlocking {
        val gate = ProfileSettingsOwnership(1)
        val old = gate.beginSelection(1) {}
        assertTrue(gate.finishSelection(old))
        val started = CompletableDeferred<Unit>()
        val remoteResult = CompletableDeferred<Unit>()
        var commits = 0
        val pending = async {
            started.complete(Unit)
            remoteResult.await()
            gate.runIfCurrent(old) { commits++; true }
        }
        withTimeout(5_000) { started.await() }
        val b = gate.beginSelection(2) {}
        assertTrue(gate.finishSelection(b))
        val newA = gate.beginSelection(1) {}
        assertTrue(gate.finishSelection(newA))
        remoteResult.complete(Unit)
        assertNull(pending.await())
        assertEquals(0, commits)
        assertTrue(gate.runIfCurrent(newA) { commits++; true } == true)
        assertEquals(1, commits)
    }

    @Test
    fun fetchedProfilePublicationWaitsForLocalReloadToFinish() = runBlocking {
        val gate = ProfileSettingsOwnership(1)
        val selection = gate.beginSelection(2) {}
        val waiting = async { gate.awaitSelectionSettled(); "apply existing result" }
        yield()
        assertFalse(waiting.isCompleted)
        assertTrue(gate.finishSelection(selection))
        assertEquals("apply existing result", withTimeout(5_000) { waiting.await() })
    }
}
