package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DefaultNetworkStateTrackerTest {
    @Test
    fun newlyAvailableNetworkIsMeteredUntilCapabilitiesArrive() {
        val tracker = DefaultNetworkStateTracker<String>()

        tracker.onAvailable("wifi")

        assertEquals("wifi", tracker.activeNetwork)
        assertFalse(tracker.isUnmetered)

        tracker.onCapabilitiesChanged("wifi", isUnmetered = true)

        assertTrue(tracker.isUnmetered)
    }

    @Test
    fun capabilitiesFromAnOlderNetworkCannotOverwriteTheCurrentNetwork() {
        val tracker = DefaultNetworkStateTracker<String>()
        tracker.onAvailable("wifi")
        tracker.onCapabilitiesChanged("wifi", isUnmetered = true)

        tracker.onAvailable("mobile")
        tracker.onCapabilitiesChanged("wifi", isUnmetered = true)

        assertEquals("mobile", tracker.activeNetwork)
        assertFalse(tracker.isUnmetered)
    }

    @Test
    fun losingAnOlderNetworkDoesNotClearTheCurrentNetwork() {
        val tracker = DefaultNetworkStateTracker<String>()
        tracker.onAvailable("wifi")
        tracker.onCapabilitiesChanged("wifi", isUnmetered = true)
        tracker.onAvailable("mobile")

        tracker.onLost("wifi")

        assertEquals("mobile", tracker.activeNetwork)
        assertFalse(tracker.isUnmetered)
    }

    @Test
    fun losingTheCurrentNetworkResetsToMeteredAndNoActiveNetwork() {
        val tracker = DefaultNetworkStateTracker<String>()
        tracker.onAvailable("wifi")
        tracker.onCapabilitiesChanged("wifi", isUnmetered = true)

        tracker.onLost("wifi")

        assertNull(tracker.activeNetwork)
        assertFalse(tracker.isUnmetered)
    }
}
