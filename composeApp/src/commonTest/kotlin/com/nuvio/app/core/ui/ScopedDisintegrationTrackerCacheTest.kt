package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ScopedDisintegrationTrackerCacheTest {
    @Test
    fun unchangedSnapshotReusesThePreviousDisplayEntriesInstance() {
        val tracker = ScopedDisintegrationTracker<String, String, String>(itemKey = { it })
        val items = listOf("first", "second")

        val first = tracker.sync(scope = "home", items = items)
        val second = tracker.sync(scope = "home", items = items)

        assertSame(first, second)
    }

    @Test
    fun inPlaceReorderInvalidatesTheCachedSnapshot() {
        val tracker = ScopedDisintegrationTracker<String, String, String>(itemKey = { it })
        val items = mutableListOf("first", "second")
        val first = tracker.sync(scope = "home", items = items)

        items[0] = "second"
        items[1] = "first"
        val reordered = tracker.sync(scope = "home", items = items)

        assertNotSame(first, reordered)
        assertEquals(listOf("second", "first"), reordered.map { it.item })
    }

    @Test
    fun changedRequestAndCompletedDisintegrationInvalidateTheCachedEntries() {
        val tracker = ScopedDisintegrationTracker<String, String, String>(itemKey = { it })
        val items = mutableListOf("first", "second")
        tracker.sync(scope = "home", items = items)
        val request = DisintegrationRequest(id = 7L, key = "first")

        val armed = tracker.sync(scope = "home", items = items, request = request)
        assertTrue(armed.none { it.exiting })

        items.remove("first")
        val exiting = tracker.sync(scope = "home", items = items, request = request)
        assertEquals(listOf("first", "second"), exiting.map { it.item })
        assertTrue(exiting.first { it.item == "first" }.exiting)

        tracker.onDisintegrated("first")
        val completed = tracker.sync(scope = "home", items = items, request = request)

        assertEquals(listOf("second"), completed.map { it.item })
        assertTrue(completed.none { it.exiting })
    }

    @Test
    fun changingScopeOrResettingNeverReusesThePreviousScopeSnapshot() {
        val tracker = ScopedDisintegrationTracker<String, String, String>(itemKey = { it })
        val items = listOf("first")
        val first = tracker.sync(scope = "home", items = items)

        val otherScope = tracker.sync(scope = "library", items = items)
        assertNotSame(first, otherScope)

        tracker.reset()
        val afterReset = tracker.sync(scope = "library", items = items)
        assertNotSame(otherScope, afterReset)
        assertEquals(listOf("first"), afterReset.map { it.item })
    }
}
