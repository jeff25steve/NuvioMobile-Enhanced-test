package com.nuvio.app.features.downloads

/** Decides which downloads may run, given the user's concurrency limits and network policy. */
internal data class DownloadQueuePolicy(
    val maxDownloads: Int,
    val maxEpisodesPerShow: Int,
    val maxShows: Int,
    val isNetworkAllowed: Boolean,
) {
    /** Whether a download for [showKey] can start next to [downloading] without exceeding the limits. */
    fun canStart(showKey: DownloadQueueShowKey?, downloading: List<DownloadItem>): Boolean {
        if (!isNetworkAllowed || downloading.size >= maxDownloads) return false
        if (showKey == null) return true
        val activeShows = ActiveQueueShows()
        for (item in downloading) activeShows.record(item)
        return activeShows.canStart(showKey.parentId, showKey.parentType, maxShows, maxEpisodesPerShow)
    }

    /** The oldest queued download that may start now, or null when none can. */
    fun nextToStart(items: List<DownloadItem>): DownloadItem? {
        // Queue advancement can run while offline or when no slot is free.
        // Do not filter and sort the entire queue when starting anything is impossible.
        if (!isNetworkAllowed || maxDownloads <= 0) return null

        var downloadingCount = 0
        val activeShows = ActiveQueueShows()
        for (item in items) {
            if (item.status != DownloadStatus.Downloading) continue
            if (++downloadingCount >= maxDownloads) return null
            activeShows.record(item)
        }

        // Find the same first eligible item as a stable sort, without allocating a sorted queue
        // or rebuilding the active-show set for every candidate.
        var next: DownloadItem? = null
        var lastParentId: String? = null
        var lastParentType: String? = null
        var lastEpisodeEligible = false
        for (item in items) {
            if (item.status != DownloadStatus.Queued) continue
            val previous = next
            // A candidate that cannot beat an already eligible selection needs no show-policy work.
            if (previous != null && !precedes(item, previous)) continue
            if (item.isEpisode) {
                // Consecutive batch episodes have identical raw parent identity. The active
                // budget is immutable during this scan, so reuse one exact decision.
                if (lastParentId != item.parentMetaId || lastParentType != item.parentMetaType) {
                    lastParentId = item.parentMetaId
                    lastParentType = item.parentMetaType
                    lastEpisodeEligible = activeShows.canStart(item, maxShows, maxEpisodesPerShow)
                }
                if (!lastEpisodeEligible) continue
            }
            next = item
        }
        return next
    }

    companion object {
        /** Same stable queue ordering as the previous compareBy chain, without boxed numeric keys. */
        private fun precedes(left: DownloadItem, right: DownloadItem): Boolean {
            val created = left.createdAtEpochMs.compareTo(right.createdAtEpochMs)
            if (created != 0) return created < 0
            val season = (left.seasonNumber ?: 0).compareTo(right.seasonNumber ?: 0)
            if (season != 0) return season < 0
            val episode = (left.episodeNumber ?: 0).compareTo(right.episodeNumber ?: 0)
            if (episode != 0) return episode < 0
            return left.id < right.id
        }

        fun current(): DownloadQueuePolicy {
            DownloadsSettingsRepository.ensureLoaded()
            val limits = DownloadsSettingsRepository.concurrencyLimits.value
            return DownloadQueuePolicy(
                maxDownloads = limits.getValue(DownloadConcurrencyLimit.TotalDownloads),
                maxEpisodesPerShow = limits.getValue(DownloadConcurrencyLimit.EpisodesPerShow),
                maxShows = limits.getValue(DownloadConcurrencyLimit.ConcurrentShows),
                isNetworkAllowed = isDownloadNetworkAllowed(),
            )
        }
    }
}

/** False when the user only allows downloads on Wi-Fi and the device is on mobile data. */
internal fun isDownloadNetworkAllowed(): Boolean {
    DownloadsSettingsRepository.ensureLoaded()
    return DownloadsSettingsRepository.allowMobileDataDownloads.value || DownloadNetworkGuard.transportState.value
}

/**
 * Exact typed show identity for queue limits. Unknown/malformed types remain
 * episode work, not standalone movies; null parent IDs retain the old global-only behavior.
 */
internal data class DownloadQueueShowKey(val parentId: String, val parentType: String?) {
    override fun toString(): String = "DownloadQueueShowKey"
}

private val DownloadItem.queueShowParentId: String?
    get() = if (isEpisode) parentMetaId.trim().takeIf { it.isNotEmpty() } else null

private val DownloadItem.queueShowParentType: String?
    get() = when (val type = parentMetaType) {
        "series", "anime" -> type // Canonical hot path; all other spellings use the shared vocabulary.
        "movie" -> null
        // Only known episodic parent types may split concurrency. Unknown add-on
        // types retain the previous conservative bare-parent cap rather than guessing.
        else -> canonicalDownloadParentType(type)?.takeIf { it == "series" || it == "anime" }
    }

internal val DownloadItem.showKey: DownloadQueueShowKey?
    get() = queueShowParentId?.let { DownloadQueueShowKey(it, queueShowParentType) }

/** The active set is normally at most the device's five configured transfer slots. */
private class ActiveQueueShows {
    private class Show(val parentId: String, val parentType: String?, var count: Int = 1)
    private val shows = ArrayList<Show>(DownloadConcurrencyLimit.MAX_VALUE)

    fun record(item: DownloadItem) {
        val parentId = item.queueShowParentId ?: return
        val parentType = item.queueShowParentType
        for (index in shows.indices) {
            val show = shows[index]
            if (show.parentId == parentId && show.parentType == parentType) {
                show.count++
                return
            }
        }
        shows.add(Show(parentId, parentType))
    }

    fun canStart(item: DownloadItem, maxShows: Int, maxEpisodesPerShow: Int): Boolean {
        val parentId = item.queueShowParentId ?: return true
        return canStartForParent(parentId, { item.queueShowParentType }, maxShows, maxEpisodesPerShow)
    }

    fun canStart(parentId: String, parentType: String?, maxShows: Int, maxEpisodesPerShow: Int): Boolean =
        canStartForParent(parentId, { parentType }, maxShows, maxEpisodesPerShow)

    private inline fun canStartForParent(
        parentId: String,
        parentType: () -> String?,
        maxShows: Int,
        maxEpisodesPerShow: Int,
    ): Boolean {
        var normalizedType: String? = null
        var parentCount = 0
        var exactCount = 0
        var ambiguous = false
        // The small active set avoids a compound-key allocation or nested map per queued candidate.
        for (index in shows.indices) {
            val show = shows[index]
            if (show.parentId != parentId) continue
            // A new parent is always a new show; its type does not need to be normalized.
            if (parentCount == 0) normalizedType = parentType()
            parentCount += show.count
            if (show.parentType == normalizedType) exactCount = show.count
            if (show.parentType == null) ambiguous = true
        }
        // An unknown type could be a separate show, so it never bypasses the distinct-show cap.
        if (exactCount == 0 && shows.size >= maxShows) return false
        // Under ambiguous metadata, preserve the old conservative bare-parent limit.
        val episodeCount = if (normalizedType == null || ambiguous) parentCount else exactCount
        return episodeCount < maxEpisodesPerShow
    }
}
