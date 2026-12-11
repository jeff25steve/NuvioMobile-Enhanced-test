package com.nuvio.app.features.calendar

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

class CalendarLayoutPolicyTest {
    @Test
    fun `portrait phone month view uses phone layout`() {
        assertEquals(
            CalendarLayoutType.PHONE,
            resolveCalendarLayout(390.dp, 844.dp, CalendarViewMode.MONTH),
        )
    }

    @Test
    fun `landscape phone uses compact layout`() {
        assertEquals(
            CalendarLayoutType.COMPACT_LANDSCAPE,
            resolveCalendarLayout(844.dp, 390.dp, CalendarViewMode.MONTH),
        )
    }

    @Test
    fun `portrait tablet agenda uses wide layout`() {
        assertEquals(
            CalendarLayoutType.WIDE,
            resolveCalendarLayout(800.dp, 1280.dp, CalendarViewMode.AGENDA),
        )
    }

    @Test
    fun `portrait tablet month view keeps full width until split is comfortable`() {
        assertEquals(
            CalendarLayoutType.PHONE,
            resolveCalendarLayout(800.dp, 1280.dp, CalendarViewMode.MONTH),
        )
        assertEquals(
            CalendarLayoutType.WIDE,
            resolveCalendarLayout(840.dp, 1280.dp, CalendarViewMode.MONTH),
        )
    }

    @Test
    fun `landscape tablet uses wide layout`() {
        assertEquals(
            CalendarLayoutType.WIDE,
            resolveCalendarLayout(1280.dp, 800.dp, CalendarViewMode.MONTH),
        )
    }

    @Test
    fun `short side below tablet threshold keeps phone or compact layout`() {
        assertEquals(
            CalendarLayoutType.PHONE,
            resolveCalendarLayout(599.dp, 1000.dp, CalendarViewMode.MONTH),
        )
        assertEquals(
            CalendarLayoutType.COMPACT_LANDSCAPE,
            resolveCalendarLayout(1000.dp, 599.dp, CalendarViewMode.MONTH),
        )
    }

    @Test
    fun `tablet agenda uses wide layout at minimum short side`() {
        assertEquals(
            CalendarLayoutType.WIDE,
            resolveCalendarLayout(600.dp, 1000.dp, CalendarViewMode.AGENDA),
        )
    }
}
