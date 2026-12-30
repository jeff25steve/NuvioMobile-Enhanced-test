package com.nuvio.app.core.format

import android.icu.text.SimpleDateFormat as IcuSimpleDateFormat
import android.icu.util.Calendar
import android.icu.util.TimeZone as IcuTimeZone
import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

internal actual fun formatDateSkeleton(isoDate: String, localeTag: String, skeleton: String): String {
    val locale = Locale.forLanguageTag(localeTag)
    val utc = TimeZone.getTimeZone("UTC")
    val parser = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
        isLenient = false
        timeZone = utc
    }
    val date = runCatching { parser.parse(isoDate) }.getOrNull() ?: return isoDate
    val pattern = DateFormat.getBestDateTimePattern(locale, skeleton)
    // Android's CLDR skeleton generator may emit ICU-only pattern letters
    // (for example c for a stand-alone weekday). Format with the matching
    // ICU implementation, not the host Java pattern dialect.
    return IcuSimpleDateFormat(pattern, locale).apply {
        timeZone = IcuTimeZone.getTimeZone("UTC")
    }.format(date)
}

internal actual fun firstDayOfWeek(): Int {
    val first = Calendar.getInstance(Locale.getDefault()).firstDayOfWeek
    return if (first == Calendar.SUNDAY) 7 else first - 1
}
