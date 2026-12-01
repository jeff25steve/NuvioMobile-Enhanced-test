package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryDestinationLayoutTest {
    @Test
    fun inactiveLibraryNeverKeepsABackdropCaptureAlive() {
        assertEquals(false, libraryBackdropCaptureAllowed(screenActive = false, captureRequired = true))
        assertEquals(false, libraryBackdropCaptureAllowed(screenActive = false, captureRequired = false))
        assertEquals(false, libraryBackdropCaptureAllowed(screenActive = true, captureRequired = false))
        assertEquals(true, libraryBackdropCaptureAllowed(screenActive = true, captureRequired = true))
    }

    @Test
    fun eachDestinationUsesOnlyItsIntendedSelectorOwner() {
        assertEquals(LibrarySourceSwitchSlot.SAVED_PINNED_OVERLAY, librarySourceSwitchSlot(LibraryViewMode.Saved))
        assertEquals(LibrarySourceSwitchSlot.STANDARD_HEADER, librarySourceSwitchSlot(LibraryViewMode.Downloaded))
        assertEquals(LibrarySourceSwitchSlot.STANDARD_HEADER, librarySourceSwitchSlot(LibraryViewMode.Cloud))
        assertEquals(LibrarySourceSwitchSlot.STANDARD_HEADER, librarySourceSwitchSlot(LibraryViewMode.Servers))
    }
}
