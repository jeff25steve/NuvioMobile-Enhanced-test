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
        session.refresh()
        assertEquals(0, reads)
        session.open()
        assertSame<InAppLogDiagnosticSummary?>(first, session.snapshot)
        assertEquals(1, reads)
        session.open()
        assertEquals(1, reads)
        session.refresh()
        assertSame<InAppLogDiagnosticSummary?>(second, session.snapshot)
        assertEquals(2, reads)
        session.close()
        assertNull(session.snapshot)
        session.refresh()
        assertEquals(2, reads)
        session.open()
        assertEquals(3, reads)
    }
    @Test fun retiredSessionCannotBeReopenedByAQueuedAction() {
        var reads = 0
        val session = DebugDiagnosticsSession { reads++; summary(reads) }
        session.open()
        assertEquals(1, reads)
        session.retire()
        assertNull(session.snapshot)
        session.open()
        session.refresh()
        assertEquals(1, reads)
        assertNull(session.snapshot)
    }

    private fun summary(count: Int) = InAppLogDiagnosticSummary(count, 3000, emptyMap(), emptyMap())
}
