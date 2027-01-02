package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.tracking.WatchProgressSource
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

internal data class WatchProgressMetadataKey(
    val metaId: String,
    val metaType: String,
)

internal fun WatchProgressEntry.metadataKey(): WatchProgressMetadataKey = WatchProgressMetadataKey(
    metaId = parentMetaId,
    metaType = parentMetaType.ifBlank { contentType },
)

internal fun enrichWatchProgressEntry(
    current: WatchProgressEntry,
    meta: MetaDetails,
): WatchProgressEntry {
    val episodeVideo = if (current.seasonNumber != null && current.episodeNumber != null) {
        meta.videos.firstOrNull { video ->
            video.season == current.seasonNumber && video.episode == current.episodeNumber
        }
    } else {
        null
    }
    return enrichWatchProgressEntry(current, meta, episodeVideo)
}

private fun enrichWatchProgressEntry(
    current: WatchProgressEntry,
    meta: MetaDetails,
    episodeVideo: MetaVideo?,
): WatchProgressEntry =
    current.copy(
        videoId = if (current.source != WatchProgressSourceLocal && episodeVideo != null) {
            episodeVideo.id.takeIf(String::isNotBlank) ?: current.videoId
        } else {
            current.videoId
        },
        title = meta.name.takeIf(String::isNotBlank) ?: current.title,
        poster = meta.poster?.takeIf(String::isNotBlank) ?: current.poster,
        background = meta.background?.takeIf(String::isNotBlank) ?: current.background,
        logo = meta.logo?.takeIf(String::isNotBlank) ?: current.logo,
        episodeTitle = episodeVideo?.title?.takeIf(String::isNotBlank) ?: current.episodeTitle,
        episodeThumbnail = episodeVideo?.thumbnail?.takeIf(String::isNotBlank) ?: current.episodeThumbnail,
        pauseDescription = episodeVideo?.overview?.takeIf(String::isNotBlank)
            ?: meta.description?.takeIf(String::isNotBlank)
            ?: current.pauseDescription,
    )

private data class ProgressEpisodeSlot(val season: Int, val episode: Int)

private fun WatchProgressEntry.episodeSlot(): ProgressEpisodeSlot? =
    if (seasonNumber != null && episodeNumber != null) ProgressEpisodeSlot(seasonNumber, episodeNumber) else null

/**
 * Only build a lookup when more than one progress row needs the same metadata.
 * Retain only requested episodes and stop scanning once all are found; the
 * first provider row for each slot wins, exactly like firstOrNull.
 */
private fun requestedEpisodeLookups(
    entries: Collection<WatchProgressEntry>,
    metadata: Map<WatchProgressMetadataKey, MetaDetails>,
): Map<WatchProgressMetadataKey, Map<ProgressEpisodeSlot, MetaVideo>> {
    if (entries.size < 2 || metadata.isEmpty()) return emptyMap()
    val firstByKey = mutableMapOf<WatchProgressMetadataKey, ProgressEpisodeSlot>()
    val repeated = mutableMapOf<WatchProgressMetadataKey, MutableSet<ProgressEpisodeSlot>>()
    for (entry in entries) {
        val slot = entry.episodeSlot() ?: continue
        val key = entry.metadataKey()
        if (key !in metadata) continue
        val first = firstByKey[key]
        if (first == null) {
            firstByKey[key] = slot
        } else {
            repeated.getOrPut(key) { mutableSetOf(first) }.add(slot)
        }
    }
    return repeated.mapValues { (key, remaining) ->
        val found = HashMap<ProgressEpisodeSlot, MetaVideo>(remaining.size)
        for (video in metadata.getValue(key).videos) {
            val season = video.season ?: continue
            val episode = video.episode ?: continue
            val slot = ProgressEpisodeSlot(season, episode)
            if (remaining.remove(slot)) {
                found[slot] = video
                if (remaining.isEmpty()) break
            }
        }
        found
    }
}

internal fun WatchProgressEntry.needsRemoteMetadataEnrichment(): Boolean =
    title.isBlank() ||
        title.equals(parentMetaId, ignoreCase = true) ||
        poster.isNullOrBlank() ||
        background.isNullOrBlank()

internal class ProviderProgressMetadataOverlay {
    private val lock = SynchronizedObject()
    private var source: WatchProgressSource? = null
    private val metadataByKey = mutableMapOf<WatchProgressMetadataKey, MetaDetails>()

    fun clear() {
        synchronized(lock) {
            source = null
            metadataByKey.clear()
        }
    }

    fun put(
        source: WatchProgressSource,
        key: WatchProgressMetadataKey,
        metadata: MetaDetails,
    ): Boolean = synchronized(lock) {
        if (this.source != source) {
            this.source = source
            metadataByKey.clear()
        }
        val previous = metadataByKey.put(key, metadata)
        previous != metadata
    }

    fun project(
        source: WatchProgressSource,
        entries: Collection<WatchProgressEntry>,
        exclude: ((WatchProgressEntry) -> Boolean)? = null,
    ): MutableList<WatchProgressEntry> {
        val metadata = synchronized(lock) {
            if (this.source == source) metadataByKey.toMap() else emptyMap()
        }
        val projectedEntries = ArrayList<WatchProgressEntry>(entries.size)
        if (metadata.isEmpty()) {
            if (exclude == null) projectedEntries.addAll(entries)
            else entries.filterNotTo(projectedEntries, exclude)
            return projectedEntries
        }
        val episodeLookups = requestedEpisodeLookups(entries, metadata)
        for (entry in entries) {
            val key = entry.metadataKey()
            val projected = metadata[key]?.let { meta ->
                val lookup = episodeLookups[key]
                if (lookup == null) enrichWatchProgressEntry(current = entry, meta = meta)
                else enrichWatchProgressEntry(entry, meta, entry.episodeSlot()?.let(lookup::get))
            } ?: entry
            if (exclude?.invoke(projected) != true) {
                projectedEntries += projected
            }
        }
        return projectedEntries
    }
}
