package com.nuvio.app.features.downloads

/** First non-failed status per requested logical key, preserving the download list's order. */
internal fun batchDownloadStatuses(
    downloads: List<DownloadItem>,
    logicalKeys: Set<String>,
): Map<String, DownloadStatus> {
    if (logicalKeys.isEmpty()) return emptyMap()
    val statuses = mutableMapOf<String, DownloadStatus>()
    for (download in downloads) {
        if (download.status == DownloadStatus.Failed) continue
        val key = download.logicalContentKey
        if (key in logicalKeys && key !in statuses) {
            statuses[key] = download.status
            if (statuses.size == logicalKeys.size) break
        }
    }
    return statuses
}
