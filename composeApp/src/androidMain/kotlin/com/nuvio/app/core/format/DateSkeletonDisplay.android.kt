package com.nuvio.app.core.format

import android.icu.util.Calendar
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
    return SimpleDateFormat(pattern, locale).apply {
        timeZone = utc
    }.format(date)
}

internal actual fun firstDayOfWeek(): Int {
    val first = Calendar.getInstance(Locale.getDefault()).firstDayOfWeek
    return if (first == Calendar.SUNDAY) 7 else first - 1
}
