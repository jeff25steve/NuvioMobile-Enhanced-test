package com.nuvio.app.features.settings

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.features.library.LibraryViewMode

internal const val LIQUID_GLASS_PLAYER_PREVIEW_DESIGN_WIDTH_DP = 800f

/** Enough vertical room for the stream search field and resume banner together. */
internal const val LIQUID_GLASS_STREAM_SELECTION_PREVIEW_HEIGHT_DP = 152f

/**
 * Preferred height for the Library Studio's inner viewport. The caller supplies the space
 * remaining below the compact sticky title row and its inter-item gap; the preview must never
 * force its LazyColumn item beyond the measured sheet viewport.
 */
internal const val LIQUID_GLASS_LIBRARY_STUDIO_MIN_PREVIEW_HEIGHT_DP = 224f

/** Remaining visible height after the sticky title row and the single inter-item gap. */
internal fun liquidGlassLibraryStudioAvailablePreviewHeight(
    viewportHeight: Dp,
    stickyHeaderHeight: Dp,
    spacingReserve: Dp = 12.dp,
): Dp = (viewportHeight - stickyHeaderHeight - spacingReserve).coerceAtLeast(0.dp)

internal fun liquidGlassLibraryStudioPreviewHeight(
    width: Dp,
    availableHeight: Dp = Dp.Infinity,
): Dp {
    val preferredHeight = if (width >= 600.dp) 520.dp else 440.dp
    val finiteAvailableHeight = availableHeight
        .takeIf { it.value.isFinite() && it >= 0.dp }
        ?: preferredHeight

    return minOf(preferredHeight, finiteAvailableHeight)
        .coerceAtLeast(minOf(LIQUID_GLASS_LIBRARY_STUDIO_MIN_PREVIEW_HEIGHT_DP.dp, finiteAvailableHeight))
}

/** Keeps the miniature player in the same 16:9 landscape proportion as the real player. */
internal fun liquidGlassPlayerPreviewHeight(width: Dp): Dp =
    width.coerceAtMost(LIQUID_GLASS_PLAYER_PREVIEW_DESIGN_WIDTH_DP.dp) * 9f / 16f

/**
 * The real player is laid out at the same 800 dp logical width used by landscape tablet metrics.
 * The canvas is then scaled uniformly to the preview viewport instead of resizing its controls.
 */
internal fun liquidGlassPlayerPreviewScale(width: Dp): Float =
    (width.value / LIQUID_GLASS_PLAYER_PREVIEW_DESIGN_WIDTH_DP).coerceIn(0f, 1f)


/**
 * Surface targets present in the actual detail-action layout. The separate primary download
 * action is absent when the detail page uses the icon action row.
 */
internal fun liquidGlassDetailActionPreviewSelectableSurfaces(
    iconActionRow: Boolean,
    downloadActionAvailable: Boolean,
): Set<LiquidGlassSurface> = if (!iconActionRow && downloadActionAvailable) {
    setOf(LiquidGlassSurface.DETAILS, LiquidGlassSurface.DETAIL_PRIMARY_ACTION)
} else {
    setOf(LiquidGlassSurface.DETAILS)
}


/** Glass targets which are actually present in the selected Library Studio destination. */
internal fun libraryStudioSelectableSurfaces(
    mode: LibraryViewMode,
    calendarVisible: Boolean,
    cloudToolbarVisible: Boolean = true,
): Set<LiquidGlassSurface> = when (mode) {
    // The Studio preview is intentionally fixed to the phone's horizontal shelves. That
    // production layout exposes the sort capsule but not the vertical-layout type facet.
    LibraryViewMode.Saved -> buildSet {
        add(LiquidGlassSurface.LIBRARY)
        add(LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER)
        if (calendarVisible) add(LiquidGlassSurface.LIBRARY_CALENDAR)
    }
    LibraryViewMode.Downloaded -> setOf(LiquidGlassSurface.LIBRARY)
    LibraryViewMode.Cloud -> buildSet {
        add(LiquidGlassSurface.LIBRARY)
        if (cloudToolbarVisible) {
            add(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS)
            add(LiquidGlassSurface.LIBRARY_CLOUD_SEARCH)
        }
    }
    LibraryViewMode.Servers -> setOf(LiquidGlassSurface.LIBRARY)
}

internal fun libraryStudioPrimarySurface(mode: LibraryViewMode): LiquidGlassSurface =
    if (mode == LibraryViewMode.Cloud) LiquidGlassSurface.LIBRARY_CLOUD_FILTERS
    else LiquidGlassSurface.LIBRARY

/** Only Saved has poster-backed pinned glass in the production Library. */
internal fun libraryStudioUsesPosterBackdrop(mode: LibraryViewMode): Boolean =
    mode == LibraryViewMode.Saved

/** Keeps the settings editor on a real, visible target as preview panels and results change. */
internal fun libraryStudioResolvedPreviewSurface(
    mode: LibraryViewMode,
    selectedSurface: LiquidGlassSurface,
    selectableSurfaces: Set<LiquidGlassSurface>,
): LiquidGlassSurface =
    selectedSurface.takeIf { it in selectableSurfaces }
        ?: libraryStudioPrimarySurface(mode).takeIf { it in selectableSurfaces }
        ?: LiquidGlassSurface.LIBRARY
