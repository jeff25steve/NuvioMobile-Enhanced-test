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

/**
 * Preserve the catalogue's display label, except a lone known start year can
 * gain the actual final air year from the exact current online series detail.
 * Explicit spans, open ends, and full date labels remain provider-owned.
 */
internal fun MetaPreview.homeHeroReleaseInfoWithDetails(meta: HomeHeroMeta): String? {
    val details = meta.details
    val existing = releaseInfo?.takeIf { it.isNotBlank() }
        ?: details?.releaseInfo?.takeIf { it.isNotBlank() }
    if (type.trim().lowercase() !in setOf("series", "tv") ||
        meta.detailsFromOffline || details == null || details.id != id || details.type != type
    ) return existing
    // Require a known terminal status, not a substring that could describe
    // an ongoing series or negate an ended state.
    if (details.status?.trim()?.lowercase() !in setOf("ended", "canceled", "cancelled")) return existing
    val startYear = (existing?.trim() ?: homeHeroReleaseInfo()).exactHeroReleaseYear() ?: return existing
    // A valid catalogue released date is independent start-year evidence,
    // even when an explicit lone display year exists. Keep the old display
    // precedence but never synthesize a span from disagreeing start years.
    val catalogueStart = rawReleaseDate.validHeroReleaseCalendarYear()
    if (catalogueStart != null && catalogueStart != startYear) return existing
    val endYear = details.lastAirDate.validHeroReleaseYearOrDate() ?: return existing
    if (endYear <= startYear) return existing

    // If online details also state a release year or closed range, it must
    // agree with the catalogue start and independently supplied final date.
    val detailRelease = details.releaseInfo?.trim()?.takeIf { it.isNotEmpty() }
    if (detailRelease != null) {
        val span = exactClosedHeroReleaseSpan.matchEntire(detailRelease)
        if (span != null) {
            if (span.groupValues[1].exactHeroReleaseYear() != startYear ||
                span.groupValues[2].exactHeroReleaseYear() != endYear
            ) return existing
        } else if (detailRelease.validHeroReleaseYearOrDate() != startYear) {
            return existing
        }
    }
    return "$startYear - $endYear"
}

private val exactClosedHeroReleaseSpan = Regex("""([0-9]{4})\s*[-–]\s*([0-9]{4})""")

private fun String?.exactHeroReleaseYear(): Int? =
    this?.takeIf { it.length == 4 && it.all { digit -> digit in '0'..'9' } }
        ?.toIntOrNull()?.takeIf { it in 1000..9999 }

private fun String?.validHeroReleaseYearOrDate(): Int? {
    val raw = this?.trim() ?: return null
    return raw.exactHeroReleaseYear() ?: raw.validHeroReleaseCalendarYear()
}

private fun String?.validHeroReleaseCalendarYear(): Int? {
    val raw = this?.trim() ?: return null
    val date = parseIsoCalendarDate(raw) ?: if (parseZonedIsoDateTimeToEpochMs(raw) != null) {
        raw.take(10)
    } else {
        return null
    }
    return date.take(4).exactHeroReleaseYear()
}
