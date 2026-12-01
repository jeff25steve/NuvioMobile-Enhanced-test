package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryDestinationLayoutTest {
    @Test
    fun eachDestinationUsesOnlyItsIntendedSelectorOwner() {
        assertEquals(LibrarySourceSwitchSlot.SAVED_PINNED_OVERLAY, librarySourceSwitchSlot(LibraryViewMode.Saved))
        assertEquals(LibrarySourceSwitchSlot.STANDARD_HEADER, librarySourceSwitchSlot(LibraryViewMode.Downloaded))
        assertEquals(LibrarySourceSwitchSlot.STANDARD_HEADER, librarySourceSwitchSlot(LibraryViewMode.Cloud))
        assertEquals(LibrarySourceSwitchSlot.STANDARD_HEADER, librarySourceSwitchSlot(LibraryViewMode.Servers))
    }
}
