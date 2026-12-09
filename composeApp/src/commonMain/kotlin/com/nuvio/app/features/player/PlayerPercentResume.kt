package com.nuvio.app.features.player

import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.watchprogress.WatchProgressEntry

/**
 * Providers whose playback rows carry a percentage against provider metadata runtime rather than
 * a reliable absolute position in the selected stream.
 */
private val percentOnlyResumeProviders = setOf(
    TrackingProviderId.MDBLIST.storageId,
    TrackingProviderId.SIMKL.storageId,
)

/** True when this row's absolute position is only an estimate derived from a provider runtime. */
internal fun WatchProgressEntry.isPercentOnlyResume(): Boolean =
    trackingProviderId?.trim()?.let { providerId ->
        percentOnlyResumeProviders.any { it.equals(providerId, ignoreCase = true) }
    } == true && (normalizedProgressPercent ?: 0f) > 0f

/** The position a player may start from; percentage-only rows must wait for the stream's duration. */
internal val WatchProgressEntry.playerResumePositionMs: Long
    get() = if (isPercentOnlyResume()) 0L else lastPositionMs.coerceAtLeast(0L)

/**
 * The fraction to seek to when [positionMs] is the position carried by this exact row.
 * The player applies it once the selected stream reports its own duration.
 */
internal fun WatchProgressEntry?.percentOnlyResumeFraction(positionMs: Long): Float? {
    val entry = this?.takeIf { it.isPercentOnlyResume() } ?: return null
    if (positionMs <= 0L || positionMs != entry.lastPositionMs) return null
    return entry.normalizedProgressPercent?.let { (it / 100f).coerceIn(0f, 1f) }
}
