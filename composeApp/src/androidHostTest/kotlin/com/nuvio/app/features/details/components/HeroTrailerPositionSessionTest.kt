package com.nuvio.app.features.details.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeroTrailerPositionSessionTest {
    @Test
    fun terminalCallbackRetiresPositionWritesBeforeItClearsTheStore() {
        val session = HeroTrailerPositionSession()
        val positions = mutableListOf<Long>()
        val report: (Long) -> Unit = { positions.add(it) }
        session.reportPosition(500L, report)
        assertTrue(session.markTerminal())
        positions.clear() // Home onEnded/onError clears its saved position.
        session.reportPosition(900L, report) // queued periodic update
        session.dispose(1000L, playerTerminal = true, callback = report)
        assertEquals(emptyList<Long>(), positions)
        assertFalse(session.markTerminal())
    }

    @Test
    fun normalDisposalWritesTheFinalPausePositionOnce() {
        val session = HeroTrailerPositionSession()
        val positions = mutableListOf<Long>()
        val report: (Long) -> Unit = { positions.add(it) }
        session.reportPosition(500L, report)
        session.dispose(650L, playerTerminal = false, callback = report)
        session.reportPosition(700L, report)
        session.dispose(900L, playerTerminal = false, callback = report)
        assertEquals(listOf(500L, 650L), positions)
    }

    @Test
    fun disposedOldSessionCannotWriteIntoReplacementPlayback() {
        val old = HeroTrailerPositionSession()
        val replacement = HeroTrailerPositionSession()
        val oldPositions = mutableListOf<Long>()
        val newPositions = mutableListOf<Long>()
        old.dispose(800L, playerTerminal = false) { oldPositions.add(it) }
        old.reportPosition(900L) { newPositions.add(it) }
        replacement.reportPosition(100L) { newPositions.add(it) }
        assertEquals(listOf(800L), oldPositions)
        assertEquals(listOf(100L), newPositions)
    }

    @Test
    fun disposalWithAlreadyTerminalPlayerNeverWritesWithoutListenerEvent() {
        val session = HeroTrailerPositionSession()
        val positions = mutableListOf<Long>()
        session.dispose(1000L, playerTerminal = true) { positions.add(it) }
        session.reportPosition(1000L) { positions.add(it) }
        assertEquals(emptyList<Long>(), positions)
    }
}
