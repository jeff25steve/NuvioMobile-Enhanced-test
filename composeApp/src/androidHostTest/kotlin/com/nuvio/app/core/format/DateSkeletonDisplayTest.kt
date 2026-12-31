package com.nuvio.app.core.format

import android.app.Application
import android.icu.util.TimeZone as IcuTimeZone
import java.util.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DateSkeletonDisplayTest {
    @Test
    fun weekdayAndMonthSkeletonsUseTheActualLocalizedPatternDialect() {
        // The Calendar DateBadge's actual EEE skeleton generated 'c' in the
        // hosted Android runtime; Java SimpleDateFormat failed before layout.
        assertEquals("Wed", formatDateSkeleton("2026-12-30", "en-US", "EEE"))
        assertEquals("Dec", formatDateSkeleton("2026-12-30", "en-US", "MMM"))
        val date = "2024-02-29"
        for (locale in listOf("en-IE", "fr-FR", "pl-PL", "ru-RU", "ar-EG", "ja-JP")) {
            for (skeleton in listOf("EEE", "MMM", "MMMM", "yMMMM", "EEEEMMMMd")) {
                val formatted = formatDateSkeleton(date, locale, skeleton)
                assertTrue(formatted.isNotBlank() && formatted != date,
                    "Expected localized date for $locale / $skeleton")
            }
        }
        assertEquals("2026-02-30", formatDateSkeleton("2026-02-30", "en-US", "EEE"))
    }

    @Test
    fun dateOnlyFormattingDoesNotShiftDayWithDefaultTimeZone() {
        val oldJava = TimeZone.getDefault()
        val oldIcu = IcuTimeZone.getDefault()
        try {
            for (zone in listOf("Pacific/Kiritimati", "America/Los_Angeles")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                setHostIcuDefault(IcuTimeZone.getTimeZone(zone))
                assertEquals(zone, TimeZone.getDefault().id)
                assertEquals(zone, IcuTimeZone.getDefault().id)
                assertEquals("Thu", formatDateSkeleton("2024-02-29", "en-US", "EEE"))
                assertEquals("Feb", formatDateSkeleton("2024-02-29", "en-US", "MMM"))
            }
        } finally {
            TimeZone.setDefault(oldJava)
            setHostIcuDefault(oldIcu)
        }
    }

    private fun setHostIcuDefault(zone: IcuTimeZone) {
        // Unlike Android libcore, the host JDK does not invalidate ICU's default
        // cache when java.util.TimeZone changes. This pinned SDK 35 Robolectric
        // fixture mirrors that Android bridge without relying on a hidden SDK
        // symbol at compile time. No production code uses this reflection.
        IcuTimeZone::class.java.getMethod("setICUDefault", IcuTimeZone::class.java)
            .invoke(null, zone)
    }
}
