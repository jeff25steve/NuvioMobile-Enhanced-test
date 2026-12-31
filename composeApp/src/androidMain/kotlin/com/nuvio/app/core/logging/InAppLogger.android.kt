package com.nuvio.app.core.logging

import java.util.TimeZone

internal actual fun currentInAppLogTimestamp(): String {
    val now = System.currentTimeMillis()
    // Sample the current system zone for every event, just as the previous
    // formatter did. No retained formatter or stale zone/DST state.
    return formatInAppLogClockTime(now, TimeZone.getDefault().getOffset(now))
}
