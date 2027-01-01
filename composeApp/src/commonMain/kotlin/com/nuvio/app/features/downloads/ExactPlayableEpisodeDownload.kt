package com.nuvio.app.features.downloads

internal data class ExactDownloadEpisodeIdentity(
    val parentMetaId: String,
    val parentMetaType: String,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val videoId: String,
)

/**
 * Playback identity is stricter than a download badge: a reused video ID never
 * escapes its exact typed parent and episode. An alias is allowed only when both
 * episode coordinates are known, not when a provider omitted either one.
 */
internal fun <T> findExactPlayableEpisodeDownload(
    items: List<T>,
    parentMetaId: String,
    parentMetaType: String,
    seasonNumber: Int?,
    episodeNumber: Int?,
    videoId: String?,
    identity: (T) -> ExactDownloadEpisodeIdentity,
    isPlayable: (T) -> Boolean,
): T? {
    val parentId = parentMetaId.trim().takeIf { it.isNotBlank() } ?: return null
    val parentType = canonicalDownloadParentType(parentMetaType) ?: return null
    val targetVideoId = videoId?.trim()?.takeIf { it.isNotBlank() }

    fun sameEpisode(item: ExactDownloadEpisodeIdentity): Boolean =
        item.parentMetaId.trim() == parentId && canonicalDownloadParentType(item.parentMetaType) == parentType &&
            item.seasonNumber == seasonNumber && item.episodeNumber == episodeNumber

    if (targetVideoId != null) {
        items.firstOrNull { row ->
            val item = identity(row)
            sameEpisode(item) && item.videoId.trim() == targetVideoId && isPlayable(row)
        }?.let { return it }
    }

    // With no complete episode coordinates, a different video ID is ambiguous.
    if (seasonNumber == null || episodeNumber == null) return null
    return items.firstOrNull { row ->
        val item = identity(row)
        sameEpisode(item) && item.videoId.trim() != targetVideoId && isPlayable(row)
    }
}

/** File resolution may race deletion/replacement; only the originally admitted row owns it. */
internal fun <T : Any> isCurrentExactDownloadSelection(candidate: T, currentRows: List<T>): Boolean =
    currentRows.any { current -> current === candidate }
