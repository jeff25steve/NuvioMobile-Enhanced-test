package com.nuvio.app.core.logging

import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class InAppLogTimestampHostTest {
    @Test fun exactClockProjectionMatchesExistingFormatterAcrossZonesDstAndEpochs() {
        val fixed = listOf(
            "1900-01-01T00:00:00Z", "1969-12-31T23:59:59.999Z", "1970-01-01T00:00:00Z",
            "2026-03-08T06:59:59Z", "2026-03-08T07:00:00Z",
            "2026-03-29T00:59:59Z", "2026-03-29T01:00:00Z",
            "2026-10-25T00:59:59Z", "2026-10-25T01:00:00Z",
            "2026-11-01T05:59:59Z", "2026-11-01T06:00:00Z",
            "2099-12-31T23:59:59.999Z",
        ).map { Instant.parse(it).toEpochMilli() }
        val random = Random(31)
        val instants = fixed + List(500) { random.nextLong(-2_208_988_800_000L, 4_102_444_800_000L) }
        val zones = listOf("UTC", "Europe/Dublin", "America/New_York", "Asia/Kathmandu",
            "Pacific/Chatham", "Pacific/Kiritimati", "America/St_Johns", "Australia/Lord_Howe", "GMT-12:00")
        for (zoneId in zones) {
            val zone = TimeZone.getTimeZone(zoneId)
            val formatter = SimpleDateFormat("HH:mm:ss", Locale.US).apply { timeZone = zone }
            for (instant in instants) {
                assertEquals(formatter.format(Date(instant)),
                    formatInAppLogClockTime(instant, zone.getOffset(instant)),
                    "clock projection differs in $zoneId")
            }
        }
    }

    @Test fun localDayArithmeticFloorsNegativeEpochAndDoesNotOverflowLong() {
        assertEquals("23:59:59", formatInAppLogClockTime(-1L, 0))
        assertEquals("00:00:00", formatInAppLogClockTime(-1L, 1))
        assertEquals("23:59:59", formatInAppLogClockTime(0L, -1))
        assertEquals("05:30:00", formatInAppLogClockTime(0L, 19_800_000))
        // Equivalent modulo days, without ever adding an offset to a full epoch.
        val day = 86_400_000L
        assertEquals(formatInAppLogClockTime(Long.MAX_VALUE % day, 50_400_000),
            formatInAppLogClockTime(Long.MAX_VALUE, 50_400_000))
        assertEquals(formatInAppLogClockTime(Long.MIN_VALUE % day, -43_200_000),
            formatInAppLogClockTime(Long.MIN_VALUE, -43_200_000))
    }
}
