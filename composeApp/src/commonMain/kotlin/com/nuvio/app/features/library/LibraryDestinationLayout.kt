package com.nuvio.app.features.library

/**
 * The Saved selector belongs to its pinned chrome overlay. The other destinations keep it
 * beside their standard title header. A mode must never render both owners.
 */
internal enum class LibrarySourceSwitchSlot {
    SAVED_PINNED_OVERLAY,
    STANDARD_HEADER,
}

internal fun librarySourceSwitchSlot(mode: LibraryViewMode): LibrarySourceSwitchSlot =
    if (mode == LibraryViewMode.Saved) {
        LibrarySourceSwitchSlot.SAVED_PINNED_OVERLAY
    } else {
        LibrarySourceSwitchSlot.STANDARD_HEADER
    }

/** Prevent retained, inactive Library destinations from keeping a backdrop capture alive. */
internal fun libraryBackdropCaptureAllowed(
    screenActive: Boolean,
    captureRequired: Boolean,
): Boolean = screenActive && captureRequired
