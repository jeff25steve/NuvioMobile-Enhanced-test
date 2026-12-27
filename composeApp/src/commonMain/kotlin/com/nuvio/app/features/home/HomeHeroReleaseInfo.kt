package com.nuvio.app.features.home

import com.nuvio.app.core.time.parseIsoCalendarDate
import com.nuvio.app.core.time.parseZonedIsoDateTimeToEpochMs

/** Use the provider's display value first; a valid initial release date can supply a missing year. */
internal fun MetaPreview.homeHeroReleaseInfo(): String? {
    releaseInfo?.takeIf { it.isNotBlank() }?.let { return it }
    when (type.trim().lowercase()) {
        "movie", "series", "tv" -> Unit
        else -> return null
    }

    val raw = rawReleaseDate?.trim() ?: return null
    val date = parseIsoCalendarDate(raw) ?: if (parseZonedIsoDateTimeToEpochMs(raw) != null) {
        // Release years belong to the supplied calendar date, not the viewer's time zone.
        raw.take(10)
    } else {
        return null
    }
    return date.take(4).takeIf { it != "0000" }
}
