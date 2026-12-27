package com.nuvio.app.features.downloads

/** Canonical aliases used by Downloaded Library identity; anime remains distinct. */
internal fun canonicalDownloadParentType(type: String): String? =
    when (val normalized = type.trim().lowercase()) {
        "" -> null
        "tv", "show", "tvshow", "tv show" -> "series"
        "film" -> "movie"
        else -> normalized
    }

/** First exact typed match; only this record can own replacement of its local/partial file. */
internal fun findDownloadReplacement(
    items: List<DownloadItem>,
    logicalKey: String,
    parentMetaType: String,
    parentMetaId: String,
): DownloadItem? {
    val id = parentMetaId.trim().takeIf { it.isNotBlank() } ?: return null
    val type = canonicalDownloadParentType(parentMetaType) ?: return null
    // Stream contentType can differ from parentMetaType. Never infer ownership from it.
    return items.firstOrNull {
        it.logicalContentKey == logicalKey && it.parentMetaId.trim() == id &&
            canonicalDownloadParentType(it.parentMetaType) == type
    }
}
