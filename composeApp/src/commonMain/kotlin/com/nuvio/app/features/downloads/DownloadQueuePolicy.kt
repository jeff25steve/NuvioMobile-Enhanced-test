package com.nuvio.app.features.downloads

/** Decides which downloads may run, given the user's concurrency limits and network policy. */
internal data class DownloadQueuePolicy(
    val maxDownloads: Int,
    val maxEpisodesPerShow: Int,
    val maxShows: Int,
    val isNetworkAllowed: Boolean,
) {
    /** Whether a download for [showKey] can start next to [downloading] without exceeding the limits. */
    fun canStart(showKey: String?, downloading: List<DownloadItem>): Boolean {
        if (!isNetworkAllowed || downloading.size >= maxDownloads) return false
        if (showKey == null) return true
        val activeShows = mutableMapOf<String, Int>()
        for (item in downloading) {
            item.showKey?.let { key -> activeShows[key] = (activeShows[key] ?: 0) + 1 }
        }
        return canStartShow(showKey, activeShows)
    }

    private fun canStartShow(showKey: String?, activeShows: Map<String, Int>): Boolean {
        if (showKey == null) return true
        val activeEpisodes = activeShows[showKey]
        if (activeEpisodes == null && activeShows.size >= maxShows) return false
        return (activeEpisodes ?: 0) < maxEpisodesPerShow
    }

    /** The oldest queued download that may start now, or null when none can. */
    fun nextToStart(items: List<DownloadItem>): DownloadItem? {
        // Queue advancement can run while offline or when no slot is free.
        // Do not filter and sort the entire queue when starting anything is impossible.
        if (!isNetworkAllowed || maxDownloads <= 0) return null

        var downloadingCount = 0
        val activeShows = mutableMapOf<String, Int>()
        for (item in items) {
            if (item.status != DownloadStatus.Downloading) continue
            if (++downloadingCount >= maxDownloads) return null
            item.showKey?.let { key -> activeShows[key] = (activeShows[key] ?: 0) + 1 }
        }

        // Find the same first eligible item as a stable sort, without allocating a sorted queue
        // or rebuilding the active-show set for every candidate.
        var next: DownloadItem? = null
        for (item in items) {
            if (item.status != DownloadStatus.Queued || !canStartShow(item.showKey, activeShows)) continue
            val previous = next
            if (previous == null || queueOrder.compare(item, previous) < 0) next = item
        }
        return next
    }

    companion object {
        private val queueOrder = compareBy<DownloadItem> { it.createdAtEpochMs }
            .thenBy { it.seasonNumber ?: 0 }
            .thenBy { it.episodeNumber ?: 0 }
            .thenBy { it.id }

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

/** The show an episode download counts against for per-show limits; null for movies. */
internal val DownloadItem.showKey: String?
    get() = parentMetaId.takeIf { isEpisode && it.isNotBlank() }
