package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import androidx.compose.ui.unit.dp

class LibraryDestinationLayoutTest {
    @Test
    fun savedSearchFieldStaysVisibleForAnActiveQueryEvenWhenCollapsed() {
        assertFalse(librarySavedSearchFieldVisible(searchExpanded = false, query = ""))
        assertTrue(librarySavedSearchFieldVisible(searchExpanded = false, query = "Dune"))
        assertTrue(librarySavedSearchFieldVisible(searchExpanded = true, query = ""))
    }

    @Test
    fun savedControlsFallbackInsetAccountsForTheOptionalSearchField() {
        assertEquals(
            112.dp,
            librarySavedControlsInset(
                advancedFiltersExpanded = false,
                layoutMode = LibraryLayoutMode.VERTICAL,
                searchFieldVisible = false,
            ),
        )
        assertEquals(
            160.dp,
            librarySavedControlsInset(
                advancedFiltersExpanded = true,
                layoutMode = LibraryLayoutMode.VERTICAL,
                searchFieldVisible = false,
            ),
        )
    }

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
    fun listAndGridLayoutsShareFacetedFiltersAndToolbarCyclesAllThreeLayouts() {
        assertFalse(libraryLayoutUsesFacetedControls(LibraryLayoutMode.HORIZONTAL))
        assertTrue(libraryLayoutUsesFacetedControls(LibraryLayoutMode.VERTICAL))
        assertTrue(libraryLayoutUsesFacetedControls(LibraryLayoutMode.LIST))
        assertEquals(LibraryLayoutMode.VERTICAL, nextLibraryLayoutMode(LibraryLayoutMode.HORIZONTAL))
        assertEquals(LibraryLayoutMode.LIST, nextLibraryLayoutMode(LibraryLayoutMode.VERTICAL))
        assertEquals(LibraryLayoutMode.HORIZONTAL, nextLibraryLayoutMode(LibraryLayoutMode.LIST))
    }

    @Test
    fun selectedSourceTabMustBeEntirelyInsideTheVisibleViewport() {
        assertTrue(
            librarySourceTabIsFullyVisible(
                itemStartPx = 12,
                itemEndPx = 88,
                viewportStartPx = 0,
                viewportEndPx = 100,
            ),
        )
        assertFalse(
            librarySourceTabIsFullyVisible(
                itemStartPx = -8,
                itemEndPx = 72,
                viewportStartPx = 0,
                viewportEndPx = 100,
            ),
        )
        assertFalse(
            librarySourceTabIsFullyVisible(
                itemStartPx = 72,
                itemEndPx = 108,
                viewportStartPx = 0,
                viewportEndPx = 100,
            ),
        )
        assertFalse(
            librarySourceTabIsFullyVisible(
                itemStartPx = 16,
                itemEndPx = 16,
                viewportStartPx = 0,
                viewportEndPx = 100,
            ),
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
