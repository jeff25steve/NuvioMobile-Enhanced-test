package com.nuvio.app.features.home

import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watched.watchedItemKey
import com.nuvio.app.features.watchprogress.WatchProgressEntry

/** Shared only by the initial and deferred candidates of one Home resolution. */
internal class HomeNextUpHistory(
    private val entries: List<WatchProgressEntry>,
    watched: List<WatchedItem>,
) {
    private val watchedByTitle = watched.groupBy { it.id.trim() }
    private val progressByTitle = entries.groupBy { it.parentMetaId.trim() }

    // Reconciliation uses raw item keys, without provider-added aliases.
    private val watchedKeys = watched.mapTo(hashSetOf()) {
        watchedItemKey(it.type, it.id, it.season, it.episode)
    }

    // Only local reconciliation needs this index. Keep all rows for duplicate
    // playback IDs and evaluate the current completion threshold at lookup time.
    private val progressByVideo by lazy { entries.groupBy { it.videoId } }

    fun isWatched(key: String): Boolean = key in watchedKeys

    fun watchedFor(id: String): List<WatchedItem> = watchedByTitle[id.trim()].orEmpty()

    // Provider-owned playback remaps episode numbers only within the requested
    // show. Local reconciliation also checks duplicate video IDs across shows.
    fun forEpisodeMapping(id: String, providerOwnsCompletedHistory: Boolean): List<WatchProgressEntry> =
        if (providerOwnsCompletedHistory) progressByTitle[id.trim()].orEmpty() else entries

    fun progressFor(id: String, prepared: List<WatchProgressEntry>): List<WatchProgressEntry> {
        val key = id.trim()
        // Providers may remap episodes, or the profile snapshot may have refreshed.
        val scoped = progressByTitle[key].orEmpty()
        return if (prepared === entries || prepared === scoped) scoped
        else prepared.filter { it.parentMetaId.trim() == key }
    }

    fun isCompleted(videoId: String, prepared: List<WatchProgressEntry>): Boolean =
        if (prepared === entries) {
            progressByVideo[videoId]?.any { it.isEffectivelyCompleted } == true
        } else {
            prepared.any { it.videoId == videoId && it.isEffectivelyCompleted }
        }
}
