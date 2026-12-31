package com.nuvio.app.features.downloads

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.details.MetaVideo
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

private const val MAX_STORED_VIDEOS = 2_000
private const val MAX_STORED_CAST = 50
private const val MAX_STORED_DESCRIPTION_LENGTH = 4_000
private const val MAX_STORED_TITLE_LENGTH = 500

private fun String?.boundedDescription(): String? = this?.take(MAX_STORED_DESCRIPTION_LENGTH)
private fun String.boundedTitle(): String = take(MAX_STORED_TITLE_LENGTH)

@Serializable
data class StoredDownloadedVideoMeta(
    val id: String,
    val title: String,
    val released: String? = null,
    val thumbnail: String? = null,
    val seasonPoster: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val overview: String? = null,
    val runtime: Int? = null,
    val tmdbRating: Double? = null,
    val imdbRating: Double? = null,
    val rating: Double? = null,
)

@Serializable
data class StoredDownloadedCastMeta(
    val name: String,
    val role: String? = null,
    val photo: String? = null,
    val tmdbId: Int? = null,
)

@Serializable
data class StoredOfflineMeta(
    val showId: String,
    val title: String,
    val type: String = "series",
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val status: String? = null,
    val imdbRating: String? = null,
    val genres: List<String> = emptyList(),
    val seasonPosters: Map<Int, String> = emptyMap(),
    val videos: List<StoredDownloadedVideoMeta> = emptyList(),
    val cast: List<StoredDownloadedCastMeta> = emptyList(),
)

/**
 * Offline copies of title details, kept only for titles that have downloads so their
 * details page still works without a connection.
 */
internal class OfflineMetadataStore {
    private val byShowId = mutableMapOf<String, StoredOfflineMeta>()

    operator fun get(showId: String): StoredOfflineMeta? = byShowId[showId]

    fun snapshot(): Map<String, StoredOfflineMeta> = byShowId.toMap()

    fun replaceAll(stored: Map<String, StoredOfflineMeta>) {
        byShowId.clear()
        byShowId.putAll(stored)
    }

    fun clear() = byShowId.clear()

    fun remove(showId: String) {
        byShowId.remove(showId)
    }

    /** Merges fresh details into the stored copy, keeping stored values the new copy lacks. */
    fun merge(meta: MetaDetails, retainedDownloads: List<DownloadItem> = emptyList()): Boolean {
        val existing = byShowId[meta.id]
        val updated = StoredOfflineMeta(
            showId = meta.id,
            title = meta.name.boundedTitle(),
            type = meta.type,
            poster = meta.poster ?: existing?.poster,
            background = meta.background ?: existing?.background,
            logo = meta.logo ?: existing?.logo,
            description = (meta.description ?: existing?.description).boundedDescription(),
            releaseInfo = meta.releaseInfo ?: existing?.releaseInfo,
            status = meta.status ?: existing?.status,
            imdbRating = meta.imdbRating ?: existing?.imdbRating,
            genres = meta.genres.ifEmpty { existing?.genres.orEmpty() },
            seasonPosters = existing?.seasonPosters.orEmpty() + meta.seasonPosters,
            videos = mergeOfflineVideos(
                fresh = meta.videos,
                existing = existing?.takeIf { it.type == meta.type }?.videos.orEmpty(),
                retainedEpisodes = retainedDownloads.asSequence()
                    .filter { it.parentMetaId == meta.id && it.parentMetaType == meta.type }
                    .mapNotNull { item -> episodeCoordinates(item.seasonNumber, item.episodeNumber) }
                    .toSet(),
            ),
            cast = (meta.cast.map { it.toStored() }.ifEmpty { existing?.cast.orEmpty() }).take(MAX_STORED_CAST),
        )
        if (updated == existing) return false
        byShowId[meta.id] = updated
        return true
    }

    /** Records what is known about a title when no full details are cached, e.g. from a deep link. */
    fun recordBasic(
        showId: String,
        type: String,
        title: String,
        logo: String?,
        poster: String?,
        background: String?,
        episode: StoredDownloadedVideoMeta?,
    ) {
        val existing = byShowId[showId] ?: StoredOfflineMeta(showId = showId, title = title.boundedTitle(), type = type)
        val videos = if (episode == null) {
            existing.videos
        } else {
            val bounded = episode.copy(
                title = episode.title.boundedTitle(),
                overview = episode.overview.boundedDescription(),
            )
            val index = existing.videos.indexOfFirst { it.season == episode.season && it.episode == episode.episode }
            if (index < 0) {
                existing.videos + bounded
            } else if (existing.type == type && episode.season != null && episode.episode != null) {
                // A later stream-screen download can supply details that were missing
                // when this episode was first saved. Retain the richer stored fields.
                val previous = existing.videos[index]
                val updated = previous.copy(
                    title = previous.title.takeIf { it.isNotBlank() }
                        ?: bounded.title.takeIf { it.isNotBlank() } ?: previous.title,
                    thumbnail = previous.thumbnail?.takeIf { it.isNotBlank() }
                        ?: bounded.thumbnail?.takeIf { it.isNotBlank() } ?: previous.thumbnail,
                    overview = previous.overview?.takeIf { it.isNotBlank() }
                        ?: bounded.overview?.takeIf { it.isNotBlank() } ?: previous.overview,
                )
                if (updated == previous) existing.videos else existing.videos.toMutableList().apply { this[index] = updated }
            } else {
                existing.videos
            }
        }
        byShowId[showId] = existing.copy(
            logo = existing.logo ?: logo,
            poster = existing.poster ?: poster,
            background = existing.background ?: background,
            videos = videos.take(MAX_STORED_VIDEOS),
        )
    }
}

private fun episodeCoordinates(season: Int?, episode: Int?): Pair<Int, Int>? =
    if (season != null && episode != null) season to episode else null

private fun StoredDownloadedVideoMeta.coordinates() = episodeCoordinates(season, episode)

/** Fresh values win, but an incomplete provider row must not erase saved offline details. */
private fun StoredDownloadedVideoMeta.fillMissingFrom(previous: StoredDownloadedVideoMeta) = copy(
    title = title.takeIf { it.isNotBlank() } ?: previous.title,
    released = released?.takeIf { it.isNotBlank() } ?: previous.released,
    thumbnail = thumbnail?.takeIf { it.isNotBlank() } ?: previous.thumbnail,
    seasonPoster = seasonPoster?.takeIf { it.isNotBlank() } ?: previous.seasonPoster,
    overview = overview?.takeIf { it.isNotBlank() } ?: previous.overview,
    runtime = runtime ?: previous.runtime,
    tmdbRating = tmdbRating ?: previous.tmdbRating,
    imdbRating = imdbRating ?: previous.imdbRating,
    rating = rating ?: previous.rating.takeIf { tmdbRating == null && imdbRating == null },
)

private fun mergeOfflineVideos(
    fresh: List<MetaVideo>,
    existing: List<StoredDownloadedVideoMeta>,
    retainedEpisodes: Set<Pair<Int, Int>>,
): List<StoredDownloadedVideoMeta> {
    if (fresh.isEmpty()) return existing.take(MAX_STORED_VIDEOS)
    if (retainedEpisodes.isEmpty()) return fresh.take(MAX_STORED_VIDEOS).map { it.toStored() }

    val previousByEpisode = existing.mapNotNull { row ->
        row.coordinates()?.takeIf { it in retainedEpisodes }?.let { it to row }
    }.toMap()
    val prefix = ArrayList<StoredDownloadedVideoMeta>(minOf(fresh.size, MAX_STORED_VIDEOS))
    val retainedRows = linkedMapOf<Pair<Int, Int>, StoredDownloadedVideoMeta>()
    for (video in fresh) {
        val key = episodeCoordinates(video.season, video.episode)
        if (key != null && key in retainedEpisodes) {
            if (retainedRows.size >= MAX_STORED_VIDEOS || key in retainedRows) continue
            val row = video.toStored().let { freshRow ->
                previousByEpisode[key]?.let(freshRow::fillMissingFrom) ?: freshRow
            }
            retainedRows[key] = row
            if (prefix.size < MAX_STORED_VIDEOS) prefix.add(row)
        } else if (prefix.size < MAX_STORED_VIDEOS) {
            prefix.add(video.toStored())
        }
    }

    // Keep details for downloaded episodes omitted by a partial provider response.
    // The existing cap remains in force, with downloaded rows taking precedence.
    for ((key, row) in previousByEpisode) {
        if (retainedRows.size >= MAX_STORED_VIDEOS) break
        if (key !in retainedRows) retainedRows[key] = row
    }
    val prefixKeys = prefix.mapNotNullTo(mutableSetOf()) { it.coordinates() }
    val missing = retainedRows.filterKeys { it !in prefixKeys }.values
    if (missing.isEmpty()) return prefix
    if (prefix.size + missing.size <= MAX_STORED_VIDEOS) return prefix + missing
    return (retainedRows.values + prefix.filter { it.coordinates() !in retainedEpisodes })
        .take(MAX_STORED_VIDEOS)
}

/**
 * Batch-local witness for repeating the same immutable details merge. It never keeps
 * a second serialized metadata payload or copies embedded source streams, and cannot
 * outlive the queue owner's batch. A proof is intentionally conservative: any richer
 * saved row, omitted coordinate, duplicate, cap, changed input or store epoch falls
 * back to the existing complete merge.
 */
class OfflineBatchMetadataMemo internal constructor(
    meta: MetaDetails,
    private val isOwnerCurrent: () -> Boolean,
) {
    private var expected: MetaDetails? = meta
    private var witness: InputWitness? = null
    private var evaluatedStored: StoredOfflineMeta? = null
    private var evaluatedEpoch: Long = Long.MIN_VALUE
    private var acceptedStored: StoredOfflineMeta? = null
    private var acceptedStoredSnapshot: StoredOfflineMeta? = null

    internal fun ownerCurrent(): Boolean {
        if (expected == null) return false
        return try {
            isOwnerCurrent()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            clear()
            false
        }
    }

    internal fun clear() {
        expected = null
        witness = null
        evaluatedStored = null
        acceptedStored = null
        acceptedStoredSnapshot = null
        evaluatedEpoch = Long.MIN_VALUE
    }

    internal fun mergeIfNeeded(
        meta: MetaDetails,
        existing: () -> StoredOfflineMeta?,
        retainedDownloads: List<DownloadItem>,
        epoch: Long,
        ownerCurrent: Boolean,
        canonicalMerge: () -> Boolean,
    ): Boolean {
        if (!ownerCurrent || meta !== expected) {
            clear()
            return canonicalMerge()
        }
        val reusable = try {
            canReuse(meta, existing(), retainedDownloads, epoch)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            clear()
            false
        }
        if (reusable) return false

        val changed = canonicalMerge()
        // The optimization must never turn a completed ordinary merge into a failure.
        try {
            evaluate(meta, existing(), epoch)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            clear()
        }
        return changed
    }

    private fun canReuse(
        meta: MetaDetails,
        stored: StoredOfflineMeta?,
        retainedDownloads: List<DownloadItem>,
        epoch: Long,
    ): Boolean {
        val input = witness ?: return false
        if (!input.matches(meta)) {
            clear()
            return false
        }
        if (acceptedStored != null && acceptedStored === stored && acceptedStoredSnapshot != stored) {
            // A mutable backing collection must not silently invalidate the proof even if
            // the stored object retains its identity.
            acceptedStored = null
            acceptedStoredSnapshot = null
            evaluatedStored = null
        }
        // The previous canonical result contains each fresh row exactly once in order,
        // with no retained-only/richer row. Retaining or not retaining any of those
        // identical rows cannot change the merge; no canonical persistence is due.
        return acceptedStored != null && acceptedStored === stored &&
            acceptedStoredSnapshot == stored && evaluatedEpoch == epoch &&
            retainedDownloads.all { item ->
                if (item.parentMetaId != meta.id || item.parentMetaType != meta.type) true
                else {
                    val key = episodeCoordinates(item.seasonNumber, item.episodeNumber)
                    key == null || key in input.coordinates
                }
            }
    }

    private fun evaluate(meta: MetaDetails, stored: StoredOfflineMeta?, epoch: Long) {
        if (meta !== expected || stored == null) return
        if (evaluatedStored === stored && evaluatedEpoch == epoch) return
        evaluatedStored = stored
        evaluatedEpoch = epoch
        acceptedStored = null
        acceptedStoredSnapshot = null
        val input = witness ?: InputWitness.capture(meta)?.also { witness = it } ?: run {
            clear()
            return
        }
        if (!input.matches(meta)) {
            clear()
            return
        }
        if (stored.showId != meta.id || stored.type != meta.type || stored.videos.size != input.videos.size ||
            stored.genres.size > 128 || stored.seasonPosters.size > MAX_STORED_VIDEOS ||
            stored.cast.size > MAX_STORED_CAST
        ) return
        // Compare the actual canonical persisted row representation, including all
        // bounded scalar/detail fields, before proving a future merge is a no-op.
        if (input.videos.indices.all { input.videos[it].toStored() == stored.videos[it] }) {
            acceptedStored = stored
            acceptedStoredSnapshot = stored.copy(
                videos = stored.videos.toList(),
                genres = stored.genres.toList(),
                seasonPosters = stored.seasonPosters.toMap(),
                cast = stored.cast.toList(),
            )
        }
    }

    private class InputWitness(
        val videos: List<MetaVideo>,
        private val genres: List<String>,
        private val seasonPosters: Map<Int, String>,
        private val castPrefix: List<MetaPerson>,
        val coordinates: Set<Pair<Int, Int>>,
    ) {
        fun matches(meta: MetaDetails): Boolean =
            videos.size == meta.videos.size &&
                videos.indices.all { videos[it] === meta.videos[it] } &&
                genres == meta.genres && seasonPosters == meta.seasonPosters &&
                castPrefix.size == minOf(meta.cast.size, MAX_STORED_CAST) &&
                castPrefix.indices.all { castPrefix[it] == meta.cast[it] }

        companion object {
            fun capture(meta: MetaDetails): InputWitness? {
                if (meta.videos.size !in 64..MAX_STORED_VIDEOS ||
                    meta.genres.size > 128 || meta.seasonPosters.size > MAX_STORED_VIDEOS
                ) return null
                val coordinates = mutableSetOf<Pair<Int, Int>>()
                for (video in meta.videos) {
                    val key = episodeCoordinates(video.season, video.episode) ?: continue
                    if (!coordinates.add(key)) return null
                }
                return InputWitness(
                    videos = meta.videos.toList(),
                    genres = meta.genres.toList(),
                    seasonPosters = meta.seasonPosters.toMap(),
                    castPrefix = meta.cast.take(MAX_STORED_CAST),
                    coordinates = coordinates,
                )
            }
        }
    }
}

/** Persists offline title details independently from frequently updated download progress. */
internal data class OfflineVoiceSearchMetadataSnapshot(
    val revision: Long,
    val items: List<StoredOfflineMeta>,
)

internal object OfflineMetadataRepository {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = SynchronizedObject()
    private val store = OfflineMetadataStore()
    private var downloads: List<DownloadItem> = emptyList()
    private var loaded = false
    private var batchMergeEpoch = 0L
    private var voiceSearchRevision = 0L
    private var voiceSearchFingerprint: Int? = null

    private fun ensureLoadedLocked() {
        if (loaded) return
        batchMergeEpoch++
        loaded = true
        store.replaceAll(runCatching {
            DownloadsStorage.loadOfflineMetadataPayload()?.let {
                json.decodeFromString<Map<String, StoredOfflineMeta>>(it)
            }.orEmpty()
        }.getOrDefault(emptyMap()))
        updateVoiceSearchFingerprintLocked()
    }

    fun ensureLoaded() = synchronized(lock) {
        ensureLoadedLocked()
    }

    fun reload() = synchronized(lock) {
        loaded = false
        ensureLoadedLocked()
    }

    fun clear() = synchronized(lock) {
        batchMergeEpoch++
        store.clear()
        downloads = emptyList()
        loaded = true
        updateVoiceSearchFingerprintLocked()
    }

    /**
     * Read-only local title metadata for voice search. This loads only the persisted offline
     * metadata file; it never initializes DownloadsRepository or starts/resumes a transfer.
     */
    fun voiceSearchSnapshot(): OfflineVoiceSearchMetadataSnapshot = synchronized(lock) {
        ensureLoadedLocked()
        OfflineVoiceSearchMetadataSnapshot(
            revision = voiceSearchRevision,
            items = store.snapshot().values.toList(),
        )
    }

    private fun updateVoiceSearchFingerprintLocked() {
        val fingerprint = store.snapshot().hashCode()
        val previous = voiceSearchFingerprint
        if (previous != null && previous != fingerprint) voiceSearchRevision += 1L
        voiceSearchFingerprint = fingerprint
    }

    operator fun get(showId: String): StoredOfflineMeta? = synchronized(lock) {
        ensureLoadedLocked()
        store[showId]
    }

    fun getSavedMetaDetails(showId: String): MetaDetails? = synchronized(lock) {
        ensureLoadedLocked()
        val showItems = downloads.filter { it.parentMetaId == showId }
        store[showId]?.toMetaDetails(showItems)
            ?: showItems.takeIf { it.isNotEmpty() }?.toOfflineMetaDetails(showId)
    }

    fun setDownloads(items: List<DownloadItem>) = synchronized(lock) {
        downloads = items
    }

    fun onMetaLoaded(meta: MetaDetails) {
        synchronized(lock) {
            ensureLoadedLocked()
            if (downloads.none { it.parentMetaId == meta.id } && store[meta.id] == null) return@synchronized
            mergeLocked(meta)
        }
    }

    fun merge(meta: MetaDetails): Boolean = synchronized(lock) {
        ensureLoadedLocked()
        mergeLocked(meta)
    }

    internal fun mergeForBatch(meta: MetaDetails, memo: OfflineBatchMetadataMemo): Boolean {
        // Queue owner admission is local and synchronous on Main. Do not acquire another
        // ownership lock while holding the metadata store lock.
        val admitted = memo.ownerCurrent()
        val changed = synchronized(lock) {
            ensureLoadedLocked()
            memo.mergeIfNeeded(meta, { store[meta.id] }, downloads, batchMergeEpoch, admitted) {
                mergeLocked(meta)
            }
        }
        if (!memo.ownerCurrent()) memo.clear()
        return changed
    }

    private fun mergeLocked(meta: MetaDetails): Boolean {
        if (!store.merge(meta, downloads)) return false
        persistLocked()
        return true
    }

    fun recordBasic(
        showId: String,
        type: String,
        title: String,
        logo: String?,
        poster: String?,
        background: String?,
        episode: StoredDownloadedVideoMeta?,
    ) = synchronized(lock) {
        ensureLoadedLocked()
        val before = store.snapshot()
        store.recordBasic(showId, type, title, logo, poster, background, episode)
        if (store.snapshot() != before) persistLocked()
    }

    fun remove(showId: String) = synchronized(lock) {
        ensureLoadedLocked()
        if (store[showId] == null) return@synchronized
        store.remove(showId)
        persistLocked()
    }

    fun migrateLegacy(metadata: Map<String, StoredOfflineMeta>) = synchronized(lock) {
        ensureLoadedLocked()
        if (metadata.isEmpty()) return@synchronized
        val current = store.snapshot()
        val merged = current + metadata.filterKeys { it !in current }
        if (merged != current) {
            store.replaceAll(merged)
            persistLocked()
        }
    }

    private fun persistLocked() {
        updateVoiceSearchFingerprintLocked()
        DownloadsStorage.saveOfflineMetadataPayload(json.encodeToString(store.snapshot()))
    }
}

/** Minimal episode details for a download whose show metadata doesn't list it. */
fun DownloadItem.toMetaVideo(): MetaVideo =
    MetaVideo(
        id = videoId,
        title = displayTitle(),
        available = true,
        thumbnail = episodeThumbnail ?: background ?: poster,
        season = seasonNumber,
        episode = episodeNumber,
    )

fun MetaVideo.toStored(): StoredDownloadedVideoMeta =
    StoredDownloadedVideoMeta(
        id = id,
        title = title.boundedTitle(),
        released = released,
        thumbnail = thumbnail,
        seasonPoster = seasonPoster,
        season = season,
        episode = episode,
        overview = overview.boundedDescription(),
        runtime = runtime,
        tmdbRating = tmdbRating,
        imdbRating = imdbRating,
        rating = rating,
    )

fun StoredDownloadedVideoMeta.toMetaVideo(): MetaVideo =
    MetaVideo(
        id = id,
        title = title,
        released = released,
        available = true,
        thumbnail = thumbnail,
        seasonPoster = seasonPoster,
        season = season,
        episode = episode,
        overview = overview,
        runtime = runtime,
        tmdbRating = tmdbRating,
        imdbRating = imdbRating,
        rating = rating ?: tmdbRating ?: imdbRating,
    )

fun MetaPerson.toStored(): StoredDownloadedCastMeta =
    StoredDownloadedCastMeta(
        name = name.boundedTitle(),
        role = role,
        photo = photo,
        tmdbId = tmdbId,
    )

fun StoredDownloadedCastMeta.toMetaPerson(): MetaPerson =
    MetaPerson(
        name = name,
        role = role,
        photo = photo,
        tmdbId = tmdbId,
    )

/** Builds offline details from the stored show metadata plus the show's downloaded items. */
fun StoredOfflineMeta.toMetaDetails(showDownloads: List<DownloadItem>): MetaDetails {
    val downloadedEpisodes = showDownloads
        .filter { it.isEpisode }
        .sortedForSeriesDownloads()

    val storedVideos = videos.map { it.toMetaVideo() }
    val existingKeys = storedVideos.mapNotNull { v ->
        if (v.season != null && v.episode != null) "${v.season}:${v.episode}" else v.id.takeIf { it.isNotBlank() }
    }.toSet()

    val missingDownloaded = downloadedEpisodes
        .filter { ep ->
            val key = if (ep.seasonNumber != null && ep.episodeNumber != null) "${ep.seasonNumber}:${ep.episodeNumber}" else ep.videoId
            key !in existingKeys
        }
        .map { it.toMetaVideo() }

    val allVideos = if (storedVideos.isNotEmpty()) {
        (storedVideos + missingDownloaded).sortedWith(
            compareBy<MetaVideo> { it.season ?: Int.MAX_VALUE }
                .thenBy { it.episode ?: Int.MAX_VALUE }
                .thenBy { it.id }
        )
    } else {
        downloadedEpisodes.map { it.toMetaVideo() }
    }


    return MetaDetails(
        id = showId,
        type = type,
        name = title,
        poster = poster,
        background = background,
        logo = logo,
        description = description,
        releaseInfo = releaseInfo,
        status = status,
        imdbRating = imdbRating,
        genres = genres,
        seasonPosters = seasonPosters,
        videos = allVideos,
        cast = cast.map { it.toMetaPerson() },
    )
}

/** Basic details for downloads saved without show metadata (e.g. before it was stored). */
fun List<DownloadItem>.toOfflineMetaDetails(showId: String): MetaDetails {
    val showEpisodes = this
    val first = showEpisodes.firstOrNull()
    return MetaDetails(
        id = showId,
        type = first?.parentMetaType ?: "series",
        name = first?.title.orEmpty(),
        poster = showEpisodes.firstNotNullOfOrNull { it.poster },
        background = showEpisodes.firstNotNullOfOrNull { it.background },
        logo = showEpisodes.firstNotNullOfOrNull { it.logo },
        videos = showEpisodes.sortedForSeriesDownloads().map { it.toMetaVideo() },
    )
}
