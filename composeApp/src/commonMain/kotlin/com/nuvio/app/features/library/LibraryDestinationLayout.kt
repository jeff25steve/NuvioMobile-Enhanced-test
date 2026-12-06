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

internal fun libraryMeasuredHeight(
    measuredHeightPx: Int,
    density: Float,
    fallback: Dp,
): Dp = if (measuredHeightPx > 0 && density > 0f) {
    (measuredHeightPx / density).dp
} else {
    fallback
}

internal fun libraryLayoutUsesFacetedControls(layoutMode: LibraryLayoutMode): Boolean =
    layoutMode != LibraryLayoutMode.HORIZONTAL

internal fun nextLibraryLayoutMode(layoutMode: LibraryLayoutMode): LibraryLayoutMode =
    when (layoutMode) {
        LibraryLayoutMode.HORIZONTAL -> LibraryLayoutMode.VERTICAL
        LibraryLayoutMode.VERTICAL -> LibraryLayoutMode.LIST
        LibraryLayoutMode.LIST -> LibraryLayoutMode.HORIZONTAL
    }

/** An active Saved query stays visible even when the field was not explicitly expanded. */
internal fun librarySavedSearchFieldVisible(
    searchExpanded: Boolean,
    query: String,
): Boolean = searchExpanded || query.isNotBlank()

/** Timeout fallback only; the normal path uses the measured height in LibraryPinnedChromeViewport. */
internal fun librarySavedControlsInset(
    advancedFiltersExpanded: Boolean,
    layoutMode: LibraryLayoutMode,
    searchFieldVisible: Boolean = true,
): Dp {
    val controlsInset = if (advancedFiltersExpanded && libraryLayoutUsesFacetedControls(layoutMode)) {
        180.dp
    } else {
        132.dp
    }
    // Density is now in Display options, not in the pinned filter stack. Removing its
    // ~36 dp chip row and the adjacent 4 dp Column gap reduces the fallback by 40 dp.
    return if (searchFieldVisible) controlsInset else (controlsInset - 60.dp).coerceAtLeast(0.dp)
}

/** True only when the entire item bounds fit within the LazyRow's visible viewport. */
internal fun librarySourceTabIsFullyVisible(
    itemStartPx: Int,
    itemEndPx: Int,
    viewportStartPx: Int,
    viewportEndPx: Int,
): Boolean = itemEndPx > itemStartPx &&
    itemStartPx >= viewportStartPx &&
    itemEndPx <= viewportEndPx

/** Keeps the Cloud search action name aligned with its icon and current action. */
internal fun libraryCloudSearchActionLabel(
    searchVisible: Boolean,
    searchLabel: String,
    cancelLabel: String,
): String = if (searchVisible) cancelLabel else searchLabel

/**
 * Keeps the same item at the same viewport position when the pinned controls grow or shrink.
 * Positive inset deltas move the lazy-list offset forward by the same amount.
 */
internal fun librarySavedControlsScrollOffset(
    currentScrollOffset: Int,
    insetDeltaPx: Int,
): Int = (currentScrollOffset + insetDeltaPx).coerceAtLeast(0)
