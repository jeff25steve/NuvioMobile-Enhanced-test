package com.nuvio.app.features.library

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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


/** Height reserved for the pinned Saved controls, including the optional facet row. */
internal fun librarySavedControlsInset(
    advancedFiltersExpanded: Boolean,
    layoutMode: LibraryLayoutMode,
): Dp = if (advancedFiltersExpanded && layoutMode == LibraryLayoutMode.VERTICAL) 160.dp else 112.dp

/** Use measured Compose chrome height when available, retaining a safe first-frame fallback. */
internal fun libraryMeasuredHeight(
    measuredHeightPx: Int,
    density: Float,
    fallback: Dp,
): Dp = if (measuredHeightPx > 0 && density > 0f) {
    (measuredHeightPx / density).dp
} else {
    fallback

/** Keeps the Cloud search action name aligned with its icon and current action. */
internal fun libraryCloudSearchActionLabel(
    searchVisible: Boolean,
    searchLabel: String,
    cancelLabel: String,
): String = if (searchVisible) cancelLabel else searchLabel

}

/**
 * Keeps the same item at the same viewport position when the pinned controls grow or shrink.
 * Positive inset deltas move the lazy-list offset forward by the same amount.
 */
internal fun librarySavedControlsScrollOffset(
    currentScrollOffset: Int,
    insetDeltaPx: Int,
): Int = (currentScrollOffset + insetDeltaPx).coerceAtLeast(0)
