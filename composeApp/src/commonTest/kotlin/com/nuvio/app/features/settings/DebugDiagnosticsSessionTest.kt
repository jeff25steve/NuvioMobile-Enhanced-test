package com.nuvio.app.features.settings

import com.nuvio.app.core.logging.InAppLogDiagnosticSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class DebugDiagnosticsSessionTest {
    @Test fun noSnapshotUntilExplicitOpenAndRefreshOnlyWhileOpen() {
        var reads = 0
        val first = summary(1)
        val second = summary(2)
        val session = DebugDiagnosticsSession { if (++reads == 1) first else second }
        assertEquals(0, reads)
        assertNull(session.snapshot)
        val unopened = session.actionToken
        session.refresh(unopened)
        assertEquals(0, reads)
        session.open(unopened)
        assertSame<InAppLogDiagnosticSummary?>(first, session.snapshot)
        assertEquals(1, reads)
        val opened = session.actionToken
        session.open(unopened)
        session.open(opened)
        assertEquals(1, reads)
        session.refresh(opened)
        assertSame<InAppLogDiagnosticSummary?>(second, session.snapshot)
        assertEquals(2, reads)
        session.close(opened)
        assertNull(session.snapshot)
        val closed = session.actionToken
        session.open(unopened)
        session.refresh(opened)
        assertNull(session.snapshot)
        assertEquals(2, reads)
        session.open(closed)
        assertEquals(3, reads)
        session.refresh(opened)
        session.close(opened)
        assertSame<InAppLogDiagnosticSummary?>(second, session.snapshot)
        assertEquals(3, reads)
        session.refresh(session.actionToken)
        assertEquals(4, reads)
        session.close(session.actionToken)
        assertNull(session.snapshot)
    }
    @Test fun retiredSessionCannotBeReopenedByAQueuedAction() {
        var reads = 0
        val session = DebugDiagnosticsSession { reads++; summary(reads) }
        val unopened = session.actionToken
        session.open(unopened)
        assertEquals(1, reads)
        val opened = session.actionToken
        session.retire()
        assertNull(session.snapshot)
        session.open(unopened)
        session.open(opened)
        session.refresh(opened)
        assertEquals(1, reads)
        assertNull(session.snapshot)
    }

    private fun summary(count: Int) = InAppLogDiagnosticSummary(count, 3000, emptyMap(), emptyMap())
}
