package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CastBridgeStopGateTest {
    @Test
    fun replacementBridgeStartingBeforeOldReleasePreventsOldStop() {
        val gate = CastBridgeStopGate<Any, Any>()
        val a = CastBridgeStopGate.Owner()
        val b = CastBridgeStopGate.Owner()
        val session = Any()
        val client = Any()
        gate.start(a)
        gate.start(b)
        assertNull(gate.release(a, session, client, "same"))
        val ticket = assertNotNull(gate.release(b, session, client, "same"))
        var stops = 0
        assertTrue(gate.runIfCurrent(ticket, session, client, "same") { stops++ })
        assertFalse(gate.runIfCurrent(ticket, session, client, "same") { stops++ })
        assertEquals(1, stops)
    }

    @Test
    fun releasingNewestBridgeWhilePreviousBridgeRemainsActiveDoesNotStop() {
        val gate = CastBridgeStopGate<Any, Any>()
        val a = CastBridgeStopGate.Owner()
        val b = CastBridgeStopGate.Owner()
        val s = Any()
        val c = Any()
        gate.start(a)
        gate.start(b)
        assertNull(gate.release(b, s, c, "same"))
        val ticket = assertNotNull(gate.release(a, s, c, "same"))
        assertTrue(gate.runIfCurrent(ticket, s, c, "same") {})
    }

    @Test
    fun replacementSessionOrClientAfterScheduleIsNeverStopped() {
        val gate = CastBridgeStopGate<Any, Any>()
        val owner = CastBridgeStopGate.Owner()
        val session = Any()
        val client = Any()
        gate.start(owner)
        val oldSession = assertNotNull(gate.release(owner, session, client, "same"))
        assertFalse(gate.runIfCurrent(oldSession, Any(), Any(), "same") { error("replacement session") })
        gate.start(owner)
        val oldClient = assertNotNull(gate.release(owner, session, client, "same"))
        assertFalse(gate.runIfCurrent(oldClient, session, Any(), "same") { error("replacement client") })
    }

    @Test
    fun matchingAcknowledgedMediaStopsButChangedOrUnknownContentDoesNot() {
        val gate = CastBridgeStopGate<Any, Any>()
        val owner = CastBridgeStopGate.Owner()
        val session = Any()
        val client = Any()
        gate.start(owner)
        val changed = assertNotNull(gate.release(owner, session, client, "old"))
        assertFalse(gate.runIfCurrent(changed, session, client, "new") { error("other receiver media") })
        gate.start(owner)
        val unknown = assertNotNull(gate.release(owner, session, client, "old"))
        assertFalse(gate.runIfCurrent(unknown, session, client, null) { error("unacknowledged receiver media") })
        gate.start(owner)
        val exact = assertNotNull(gate.release(owner, session, client, "old"))
        assertTrue(gate.runIfCurrent(exact, session, client, "old") {})
    }

    @Test
    fun pendingLoadAcknowledgedBeforeTimeoutStillStopsIntendedMedia() {
        val gate = CastBridgeStopGate<Any, Any>()
        val owner = CastBridgeStopGate.Owner()
        val session = Any()
        val client = Any()
        gate.start(owner)
        // The sender remembers the requested content before the receiver has
        // acknowledged it. The timer verifies the acknowledgment on firing.
        val ticket = assertNotNull(gate.release(owner, session, client, "requested"))
        var stops = 0
        assertTrue(gate.runIfCurrent(ticket, session, client, "requested") { stops++ })
        assertEquals(1, stops)
    }

    @Test
    fun startCancelsPendingTicketAndRepeatedOldReleaseCannotRemoveNewTicket() {
        val gate = CastBridgeStopGate<Any, Any>()
        val a = CastBridgeStopGate.Owner()
        val b = CastBridgeStopGate.Owner()
        val s = Any()
        val c = Any()
        gate.start(a)
        val old = assertNotNull(gate.release(a, s, c, "same"))
        gate.start(b)
        assertFalse(gate.runIfCurrent(old, s, c, "same") { error("new bridge active") })
        val fresh = assertNotNull(gate.release(b, s, c, "same"))
        assertNull(gate.release(a, s, c, "same"))
        assertFalse(gate.runIfCurrent(old, s, c, "same") { error("stale ticket") })
        assertTrue(gate.runIfCurrent(fresh, s, c, "same") {})
        gate.start(b)
        assertNull(gate.release(b, null, null, null))
    }
}
