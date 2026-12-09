package com.nuvio.app.features.calendar

import kotlin.test.Test
import kotlin.test.assertEquals
import androidx.compose.ui.unit.dp

class CalendarLayoutPolicyTest {
    @Test
    fun `portrait phone uses phone layout`() {
        assertEquals(CalendarLayoutType.PHONE, resolveCalendarLayout(390.dp, 844.dp))
    }

    @Test
    fun `landscape phone uses compact layout`() {
        assertEquals(CalendarLayoutType.COMPACT_LANDSCAPE, resolveCalendarLayout(844.dp, 390.dp))
    }

    @Test
    fun `portrait tablet uses wide layout`() {
        assertEquals(CalendarLayoutType.WIDE, resolveCalendarLayout(800.dp, 1280.dp))
    }

    @Test
    fun `landscape tablet uses wide layout`() {
        assertEquals(CalendarLayoutType.WIDE, resolveCalendarLayout(1280.dp, 800.dp))
    }

    @Test
    fun `short side below wide threshold stays compact or phone`() {
        assertEquals(CalendarLayoutType.PHONE, resolveCalendarLayout(599.dp, 1000.dp))
        assertEquals(CalendarLayoutType.COMPACT_LANDSCAPE, resolveCalendarLayout(1000.dp, 599.dp))
    }

    @Test
    fun `short side at wide threshold selects wide layout`() {
        assertEquals(CalendarLayoutType.WIDE, resolveCalendarLayout(600.dp, 1000.dp))
        assertEquals(CalendarLayoutType.WIDE, resolveCalendarLayout(1000.dp, 600.dp))
    }
}
