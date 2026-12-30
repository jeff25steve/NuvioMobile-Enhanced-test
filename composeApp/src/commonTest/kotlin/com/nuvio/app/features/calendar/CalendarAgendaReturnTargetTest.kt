package com.nuvio.app.features.calendar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CalendarAgendaReturnTargetTest {
    private fun state(today: Long, dates: List<Long>, focus: Int, loading: Boolean = false): CalendarUiState {
        val days = dates.map { CalendarDay(it, emptyList()) }
        return CalendarUiState(
            days = days,
            daysByDate = if (loading) emptyMap() else days.associateBy { it.epochDay },
            today = today,
            focusDayIndex = focus,
            hasRefreshed = !loading,
            isRefreshing = loading,
        )
    }

    @Test
    fun exactTodayUsesActualLayoutKeyAndHeaderOffset() {
        val state = state(100, listOf(99, 100, 103), focus = 1)
        assertEquals(CalendarAgendaReturnTarget(100, 2, "calendar_agenda_100"), calendarAgendaReturnTarget(state, CalendarAgendaLayout.Phone))
        assertEquals(CalendarAgendaReturnTarget(100, 1, "calendar_agenda_100"), calendarAgendaReturnTarget(state, CalendarAgendaLayout.Compact))
        assertEquals(CalendarAgendaReturnTarget(100, 1, 100L), calendarAgendaReturnTarget(state, CalendarAgendaLayout.Wide))
    }

    @Test
    fun nearestUpcomingFocusIsValidAndDateRolloverChangesIdentity() {
        val before = state(100, listOf(99, 103, 105), focus = 1)
        val after = state(104, listOf(99, 103, 105), focus = 2)
        assertEquals(CalendarAgendaReturnTarget(103, 1, 103L), calendarAgendaReturnTarget(before, CalendarAgendaLayout.Wide))
        assertEquals(CalendarAgendaReturnTarget(105, 2, 105L), calendarAgendaReturnTarget(after, CalendarAgendaLayout.Wide))
        assertNull(calendarAgendaReturnTarget(after.copy(focusDayIndex = 1), CalendarAgendaLayout.Wide))
    }

    @Test
    fun loadingEmptyPastOnlyAndInconsistentFocusHaveNoTodayAction() {
        for (layout in CalendarAgendaLayout.entries) {
            assertNull(calendarAgendaReturnTarget(state(100, emptyList(), 0), layout))
            assertNull(calendarAgendaReturnTarget(state(100, listOf(100), 0, loading = true), layout))
            assertNull(calendarAgendaReturnTarget(state(100, listOf(97, 99), 1), layout))
            assertNull(calendarAgendaReturnTarget(state(100, listOf(100), 9), layout))
            assertNull(calendarAgendaReturnTarget(state(100, listOf(100, 101), 1), layout))
        }
    }
}
