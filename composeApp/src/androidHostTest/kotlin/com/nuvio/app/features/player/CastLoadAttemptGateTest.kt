package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CastLoadAttemptGateTest {
    @Test
    fun failureFromOldSameUrlRetryCannotEndNewerLoad() {
        val gate = CastLoadAttemptGate<Any, Any>()
        val session = Any()
        val remote = Any()
        val older = gate.begin(session, remote)
        val newer = gate.begin(session, remote)
        var failuresHandled = 0

        assertFalse(gate.runIfCurrent(older, session, remote, session, remote) { failuresHandled++ })
        assertEquals(0, failuresHandled)
        assertTrue(gate.runIfCurrent(newer, session, remote, session, remote) { failuresHandled++ })
        assertEquals(1, failuresHandled)
    }

    @Test
    fun oldSessionFailureCannotEndFrameworkReplacementBeforeOrAfterListenerHandoff() {
        val gate = CastLoadAttemptGate<Any, Any>()
        val oldSession = Any()
        val oldRemote = Any()
        val newSession = Any()
        val newRemote = Any()
        val old = gate.begin(oldSession, oldRemote)
        var failuresHandled = 0

        // Framework switched before the bridge received its session callback.
        assertFalse(gate.runIfCurrent(old, oldSession, oldRemote, newSession, newRemote) { failuresHandled++ })
        gate.clear()
        val fresh = gate.begin(newSession, newRemote)
        assertFalse(gate.runIfCurrent(old, newSession, newRemote, newSession, newRemote) { failuresHandled++ })
        assertFalse(gate.runIfCurrent(fresh, newSession, oldRemote, newSession, newRemote) { failuresHandled++ })
        assertEquals(0, failuresHandled)
        assertTrue(gate.runIfCurrent(fresh, newSession, newRemote, newSession, newRemote) { failuresHandled++ })
        assertEquals(1, failuresHandled)
    }

    @Test
    fun replacingRemoteClientWithinSameFrameworkSessionRejectsOldFailureBeforeListenerHandoff() {
        val gate = CastLoadAttemptGate<Any, Any>()
        val session = Any()
        val oldRemote = Any()
        val newRemote = Any()
        val old = gate.begin(session, oldRemote)
        var failuresHandled = 0

        assertFalse(gate.runIfCurrent(old, session, oldRemote, session, newRemote) { failuresHandled++ })
        val fresh = gate.begin(session, newRemote)
        assertFalse(gate.runIfCurrent(old, session, newRemote, session, newRemote) { failuresHandled++ })
        assertEquals(0, failuresHandled)
        assertTrue(gate.runIfCurrent(fresh, session, newRemote, session, newRemote) { failuresHandled++ })
        assertEquals(1, failuresHandled)
    }

    @Test
    fun releaseInvalidatesPendingAttemptEvenIfSDKStillReturnsSameSessionAndClient() {
        val gate = CastLoadAttemptGate<Any, Any>()
        val session = Any()
        val remote = Any()
        val pending = gate.begin(session, remote)
        gate.clear()
        var failuresHandled = 0
        assertFalse(gate.runIfCurrent(pending, session, remote, session, remote) { failuresHandled++ })
        assertEquals(0, failuresHandled)
    }
}
