package com.nuvio.app.features.calendar

internal enum class CalendarAgendaLayout(val headerRows: Int) {
    Phone(1),
    Compact(0),
    Wide(0);

    fun rowKey(epochDay: Long): Any = if (this == Wide) epochDay else agendaKey(epochDay)

    fun isDayKey(key: Any): Boolean =
        if (this == Wide) key is Long else key is String && key.startsWith("calendar_agenda_")
}

internal fun agendaKey(epochDay: Long): String = "calendar_agenda_$epochDay"

internal data class CalendarAgendaReturnTarget(
    val epochDay: Long,
    val index: Int,
    val key: Any,
)

/** Use the actual current/upcoming agenda focus; never call a past-only row "Today". */
internal fun calendarAgendaReturnTarget(
    state: CalendarUiState,
    layout: CalendarAgendaLayout,
): CalendarAgendaReturnTarget? {
    if (state.isLoading || state.daysByDate.isEmpty()) return null
    val index = state.focusDayIndex
    val day = state.days.getOrNull(index) ?: return null
    if (day.epochDay < state.today ||
        (index > 0 && state.days[index - 1].epochDay >= state.today)
    ) return null
    // A real agenda row must still belong to the same current projection.
    if (state.daysByDate[day.epochDay] != day) return null
    return CalendarAgendaReturnTarget(day.epochDay, index + layout.headerRows, layout.rowKey(day.epochDay))
}
