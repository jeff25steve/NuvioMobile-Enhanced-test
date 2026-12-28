package com.nuvio.app.features.details

internal data class ResolvedMeta<T>(
    val manifest: T,
    val meta: MetaDetails,
)

/**
 * Resolves metadata in manifest priority order.
 *
 * For series, the first usable response remains the preferred metadata source,
 * but it is not considered complete until it contains displayable season/episode
 * groups. If it does not, lower-priority manifests are checked for episode data.
 * The preferred response supplies the descriptive metadata; the first complete
 * response supplies the videos.
 *
 * [fetchMeta] may await a previously-started Deferred, allowing callers to keep
 * their existing concurrent network prefetch while preserving manifest priority.
 * [onSelectedMeta] publishes the selected base result before callers perform
 * slower enrichment work. If a series has a usable episode list, the selected
 * or merged result is published; otherwise the existing preferred fallback is
 * published after the manifest scan completes.
 */
internal suspend fun <T> resolveMetaFromManifests(
    requestedType: String,
    manifests: List<T>,
    onSelectedMeta: suspend (ResolvedMeta<T>) -> Unit = {},
    fetchMeta: suspend (T) -> MetaDetails?,
): ResolvedMeta<T>? {
    val isSeriesRequest = requestedType.trim().lowercase() in SERIES_REQUEST_TYPES
    var preferred: ResolvedMeta<T>? = null

    for (manifest in manifests) {
        val meta = fetchMeta(manifest) ?: continue
        if (!isSeriesRequest) {
            val resolved = ResolvedMeta(manifest, meta)
            onSelectedMeta(resolved)
            return resolved
        }

        val seriesMeta = if (meta.type.equals("series", ignoreCase = true)) {
            meta
        } else {
            meta.copy(type = "series")
        }

        if (!seriesMeta.hasDisplayableEpisodes()) {
            if (preferred == null) preferred = ResolvedMeta(manifest, meta)
            continue
        }

        val first = preferred
        val resolved = if (first == null) {
            ResolvedMeta(manifest, seriesMeta)
        } else {
            ResolvedMeta(
                manifest = first.manifest,
                meta = mergePreferredSeriesMeta(first.meta, seriesMeta),
            )
        }
        onSelectedMeta(resolved)
        return resolved
    }

    return preferred?.also { onSelectedMeta(it) }
}

/**
 * Keeps the preferred provider's descriptive fields while taking the actual
 * numbered episode list from [episodeSource]. A default video id is retained
 * only when it exists in that resulting list.
 */
internal fun mergePreferredSeriesMeta(
    preferred: MetaDetails,
    episodeSource: MetaDetails,
): MetaDetails {
    fun hasVideo(id: String): Boolean = id.isNotBlank() && episodeSource.videos.any { it.id == id }
    val defaultVideoId = preferred.defaultVideoId
        ?.takeIf(::hasVideo)
        ?: episodeSource.defaultVideoId?.takeIf(::hasVideo)

    return preferred.copy(
        type = "series",
        name = preferred.name.ifBlank { episodeSource.name },
        poster = preferred.poster?.takeIf { it.isNotBlank() } ?: episodeSource.poster,
        background = preferred.background?.takeIf { it.isNotBlank() } ?: episodeSource.background,
        logo = preferred.logo?.takeIf { it.isNotBlank() } ?: episodeSource.logo,
        description = preferred.description?.takeIf { it.isNotBlank() } ?: episodeSource.description,
        imdbId = preferred.imdbId?.takeIf { it.isNotBlank() } ?: episodeSource.imdbId,
        defaultVideoId = defaultVideoId,
        trailers = preferred.trailers.ifEmpty { episodeSource.trailers },
        videos = episodeSource.videos,
        seasonPosters = episodeSource.seasonPosters + preferred.seasonPosters.filterValues { it.isNotBlank() },
        hasScheduledVideos = preferred.hasScheduledVideos || episodeSource.hasScheduledVideos,
    )
}

private val SERIES_REQUEST_TYPES = setOf("series", "show", "tv", "tvshow")
