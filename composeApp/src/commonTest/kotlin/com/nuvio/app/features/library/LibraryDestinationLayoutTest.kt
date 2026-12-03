package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import androidx.compose.ui.unit.dp

class LibraryDestinationLayoutTest {
    @Test
    fun onlySavedUsesThePinnedDestinationSelectorOwner() {
        assertEquals(
            LibrarySourceSwitchSlot.SAVED_PINNED_OVERLAY,
            librarySourceSwitchSlot(LibraryViewMode.Saved),
        )
        assertEquals(
            LibrarySourceSwitchSlot.STANDARD_HEADER,
            librarySourceSwitchSlot(LibraryViewMode.Downloaded),
        )
        assertEquals(
            LibrarySourceSwitchSlot.STANDARD_HEADER,
            librarySourceSwitchSlot(LibraryViewMode.Cloud),
        )
        assertEquals(
            LibrarySourceSwitchSlot.STANDARD_HEADER,
            librarySourceSwitchSlot(LibraryViewMode.Servers),
        )
    }

    @Test
    fun cloudSearchActionDescriptionMatchesWhetherSearchIsOpen() {
        assertEquals(
            "Search cloud library",
            libraryCloudSearchActionLabel(
                searchVisible = false,
                searchLabel = "Search cloud library",
                cancelLabel = "Cancel",
            ),
        )
        assertEquals(
            "Cancel",
            libraryCloudSearchActionLabel(
                searchVisible = true,
                searchLabel = "Search cloud library",
                cancelLabel = "Cancel",
            ),
        )
    }

    @Test
    fun inactiveLibraryDoesNotKeepBackdropCaptureAlive() {
        assertFalse(libraryBackdropCaptureAllowed(screenActive = false, captureRequired = true))
        assertFalse(libraryBackdropCaptureAllowed(screenActive = false, captureRequired = false))
        assertFalse(libraryBackdropCaptureAllowed(screenActive = true, captureRequired = false))
        assertTrue(libraryBackdropCaptureAllowed(screenActive = true, captureRequired = true))
    }
}
