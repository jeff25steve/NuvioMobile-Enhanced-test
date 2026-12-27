package com.nuvio.app.features.downloads

/** First non-failed status per requested logical key, preserving the download list's order. */
internal fun batchDownloadStatuses(
    downloads: List<DownloadItem>,
    logicalKeys: Set<String>,
): Map<String, DownloadStatus> = batchDownloadStatuses(downloads, logicalKeys) { true }

internal fun batchDownloadStatuses(
    downloads: List<DownloadItem>,
    logicalKeys: Set<String>,
    parentMetaType: String,
    parentMetaId: String,
): Map<String, DownloadStatus> {
    val id = parentMetaId.trim().takeIf { it.isNotBlank() } ?: return emptyMap()
    val type = canonicalDownloadParentType(parentMetaType) ?: return emptyMap()
    return batchDownloadStatuses(downloads, logicalKeys) { download ->
        download.parentMetaId.trim() == id && canonicalDownloadParentType(download.parentMetaType) == type
    }
}

private inline fun batchDownloadStatuses(
    downloads: List<DownloadItem>,
    logicalKeys: Set<String>,
    matchesParent: (DownloadItem) -> Boolean,
): Map<String, DownloadStatus> {
    if (logicalKeys.isEmpty()) return emptyMap()
    val statuses = mutableMapOf<String, DownloadStatus>()
    for (download in downloads) {
        if (download.status == DownloadStatus.Failed) continue
        val key = download.logicalContentKey
        if (key in logicalKeys && key !in statuses && matchesParent(download)) {
            statuses[key] = download.status
            if (statuses.size == logicalKeys.size) break
        }
    }
    return statuses
}
