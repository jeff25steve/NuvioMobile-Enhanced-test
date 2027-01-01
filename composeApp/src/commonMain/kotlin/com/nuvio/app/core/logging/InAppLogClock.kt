package com.nuvio.app.core.logging

private const val LOG_DAY_MS = 86_400_000L

/** ASCII HH:mm:ss, matching the previous US formatter for the supplied local
 * offset. Reduce the epoch before adding the offset to avoid overflow. */
internal fun formatInAppLogClockTime(epochMillis: Long, offsetMillis: Int): String {
    var localMillis = (epochMillis % LOG_DAY_MS + offsetMillis.toLong()) % LOG_DAY_MS
    if (localMillis < 0L) localMillis += LOG_DAY_MS
    val secondsOfDay = (localMillis / 1_000L).toInt()
    val hour = secondsOfDay / 3_600
    val minute = secondsOfDay / 60 % 60
    val second = secondsOfDay % 60
    return charArrayOf(
        '0' + hour / 10, '0' + hour % 10, ':',
        '0' + minute / 10, '0' + minute % 10, ':',
        '0' + second / 10, '0' + second % 10,
    ).concatToString()
}
