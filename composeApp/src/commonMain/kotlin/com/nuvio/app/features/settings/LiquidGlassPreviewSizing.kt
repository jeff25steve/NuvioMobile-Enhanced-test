package com.nuvio.app.features.settings

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.features.library.LibraryViewMode

internal const val LIQUID_GLASS_PLAYER_PREVIEW_DESIGN_WIDTH_DP = 800f

/** Enough vertical room for the stream search field and resume banner together. */
internal const val LIQUID_GLASS_STREAM_SELECTION_PREVIEW_HEIGHT_DP = 152f

/** Gives the Library Studio enough room to show its real destination controls and content. */
internal fun liquidGlassLibraryStudioPreviewHeight(width: Dp): Dp =
    if (width >= 600.dp) 520.dp else 440.dp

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
    cloudCardsVisible: Boolean = true,
): Set<LiquidGlassSurface> = when (mode) {
    LibraryViewMode.Saved -> buildSet {
        add(LiquidGlassSurface.LIBRARY)
        add(LiquidGlassSurface.LIBRARY_SAVED_TYPE_FILTER)
        add(LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER)
        if (calendarVisible) add(LiquidGlassSurface.LIBRARY_CALENDAR)
    }
    LibraryViewMode.Downloaded -> setOf(LiquidGlassSurface.LIBRARY)
    LibraryViewMode.Cloud -> buildSet {
        add(LiquidGlassSurface.LIBRARY)
        add(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS)
        add(LiquidGlassSurface.LIBRARY_CLOUD_SEARCH)
        if (cloudCardsVisible) add(LiquidGlassSurface.LIBRARY_CLOUD_CARDS)
    }
    LibraryViewMode.Servers -> setOf(LiquidGlassSurface.LIBRARY)
}

internal fun libraryStudioPrimarySurface(mode: LibraryViewMode): LiquidGlassSurface =
    if (mode == LibraryViewMode.Cloud) LiquidGlassSurface.LIBRARY_CLOUD_FILTERS
    else LiquidGlassSurface.LIBRARY
