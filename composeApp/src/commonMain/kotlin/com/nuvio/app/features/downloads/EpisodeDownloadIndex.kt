package com.nuvio.app.features.downloads

/** One title's downloads, indexed for per-episode lookup. */
class EpisodeDownloadIndex private constructor(
    private val byVideoId: Map<String, List<DownloadItem>>,
    private val byEpisode: Map<Pair<Int, Int>, List<DownloadItem>>,
    private val movieItems: List<DownloadItem>,
) {
    /**
     * The download for an episode (or the movie when both numbers are null), matched by video id
     * or by season and episode. Prefers running, queued, completed, then any remaining match.
     */
    fun find(seasonNumber: Int?, episodeNumber: Int?, videoId: String? = null): DownloadItem? {
        val byId = videoId?.trim()?.takeIf { it.isNotEmpty() }?.let { byVideoId[it] }.orEmpty()
        val byNumber = when {
            seasonNumber != null && episodeNumber != null -> byEpisode[seasonNumber to episodeNumber].orEmpty()
            seasonNumber == null && episodeNumber == null -> movieItems
            else -> emptyList()
        }
        return preferred((byId + byNumber).distinctBy { it.id })
    }

    companion object {
        fun build(items: List<DownloadItem>, parentMetaId: String, parentMetaType: String): EpisodeDownloadIndex {
            val titleItems = items.mapForEpisodeDownloadParent(parentMetaId, parentMetaType) { it }
            return EpisodeDownloadIndex(
                byVideoId = titleItems.filter { it.videoId.isNotBlank() }.groupBy { it.videoId.trim() },
                byEpisode = titleItems
                    .filter { it.isEpisode }
                    .groupBy { checkNotNull(it.seasonNumber) to checkNotNull(it.episodeNumber) },
                movieItems = titleItems.filter { it.seasonNumber == null && it.episodeNumber == null },
            )
        }

        private fun preferred(matches: List<DownloadItem>): DownloadItem? =
            matches.firstOrNull { it.status == DownloadStatus.Downloading }
                ?: matches.firstOrNull { it.status == DownloadStatus.Queued }
                ?: matches.firstOrNull { it.status == DownloadStatus.Completed }
                ?: matches.firstOrNull()
    }
}

/** Fields that affect index membership, lookup and preference; progress bytes do not. */
internal data class EpisodeDownloadIndexRowKey(
    val id: String,
    val status: DownloadStatus,
    val videoId: String,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
)

internal fun episodeDownloadIndexKey(
    items: List<DownloadItem>,
    parentMetaId: String,
    parentMetaType: String,
): List<EpisodeDownloadIndexRowKey> =
    items.mapForEpisodeDownloadParent(parentMetaId, parentMetaType) { item ->
        EpisodeDownloadIndexRowKey(
            item.id, item.status, item.videoId.trim(), item.seasonNumber, item.episodeNumber,
        )
    }

/** Only explicitly matching parent identities may contribute a playable/download badge row. */
private inline fun <T> List<DownloadItem>.mapForEpisodeDownloadParent(
    parentMetaId: String,
    parentMetaType: String,
    transform: (DownloadItem) -> T,
): List<T> {
    val id = parentMetaId.trim().takeIf { it.isNotBlank() } ?: return emptyList()
    val type = canonicalDownloadParentType(parentMetaType) ?: return emptyList()
    return buildList {
        for (item in this@mapForEpisodeDownloadParent) {
            if (item.parentMetaId.trim() == id && canonicalDownloadParentType(item.parentMetaType) == type) {
                add(transform(item))
            }
        }
    }
}
