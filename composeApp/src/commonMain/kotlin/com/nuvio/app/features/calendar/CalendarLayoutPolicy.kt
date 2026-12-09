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
 * A short side of 600.dp or more uses the wide layout in either orientation.
 */
internal fun resolveCalendarLayout(width: Dp, height: Dp): CalendarLayoutType = when {
    minOf(width, height) >= 600.dp -> CalendarLayoutType.WIDE
    width > height -> CalendarLayoutType.COMPACT_LANDSCAPE
    else -> CalendarLayoutType.PHONE
}
