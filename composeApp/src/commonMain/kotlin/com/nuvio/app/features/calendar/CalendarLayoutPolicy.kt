package com.nuvio.app.features.calendar

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal enum class CalendarLayoutType {
    PHONE,
    COMPACT_LANDSCAPE,
    WIDE,
}

/**
 * Selects a responsive calendar surface from the available window size.
 *
 * Landscape tablets and tablet agenda views use the wide layout. Portrait
 * month view only uses the wide split when its width can comfortably fit both
 * the month grid and the fixed-width day panel.
 */
internal fun resolveCalendarLayout(
    width: Dp,
    height: Dp,
    viewMode: CalendarViewMode,
): CalendarLayoutType {
    val landscape = width > height
    val largeScreen = minOf(width, height) >= 600.dp
    val widePortraitMonth = !landscape &&
        viewMode == CalendarViewMode.MONTH &&
        width >= 840.dp

    return when {
        (largeScreen && (landscape || viewMode == CalendarViewMode.AGENDA)) || widePortraitMonth ->
            CalendarLayoutType.WIDE
        landscape -> CalendarLayoutType.COMPACT_LANDSCAPE
        else -> CalendarLayoutType.PHONE
    }
}
