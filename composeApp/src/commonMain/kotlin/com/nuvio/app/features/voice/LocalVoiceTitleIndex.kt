package com.nuvio.app.features.voice

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.downloads.DownloadsCodec
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.DownloadsStorage
import com.nuvio.app.features.downloads.toMetaDetails
import com.nuvio.app.features.home.HomeSnapshotStore
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.LibraryLocalSnapshot
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.LibraryStorage
import com.nuvio.app.features.library.LibraryStoragePayloadCodec
import com.nuvio.app.features.library.toMetaPreview
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

internal data class LocalVoiceTitleIndexRevision(
    val profileIndex: Int,
    val homeSnapshotRevision: Long,
    val libraryContentRevision: Long,
    val downloadMetadataRevision: Long,
)

/**
 * A single-profile, single-revision cache bounds retained data and avoids holding an old
 * profile's metadata after a profile switch. The builder runs once for each revision tuple.
 */
internal class LocalVoiceTitleIndexCache<T> {
    private val lock = SynchronizedObject()
    private var cachedRevision: LocalVoiceTitleIndexRevision? = null
    private var cachedCandidates: List<T> = emptyList()

    fun getOrBuild(
        revision: LocalVoiceTitleIndexRevision,
        build: () -> List<T>,
    ): List<T> = synchronized(lock) {
        if (cachedRevision == revision) return@synchronized cachedCandidates
        build().toList().also { candidates ->
            cachedRevision = revision
            cachedCandidates = candidates
        }
    }
}

/**
 * Reads only already-persisted, profile-scoped media metadata.
 *
 * This class deliberately avoids repository ensureLoaded/refresh methods: those can resume sync,
 * restore active downloads, fetch add-ons or otherwise perform network work. The warm path reads
 * only small revision values; the larger JSON payloads are decoded only after a source revision
 * changes.
 */
internal object LocalVoiceTitleIndex {
    private const val MAX_INDEX_CANDIDATES = 4_000
    private val cache = LocalVoiceTitleIndexCache<LocalTitleCandidate>()

    fun findCandidate(type: String, id: String): LocalTitleCandidate? =
        readCandidates().firstOrNull {
            it.id == id && it.type == normalizeType(type)
        }

    fun readCandidates(): List<LocalTitleCandidate> {
        val profileIndex = ProfileRepository.activeProfileId
        val profileKey = HomeSnapshotStore.currentProfileKey()
        val homeRevision = profileKey?.let(HomeSnapshotStore::revision) ?: 0L

        // A loaded in-memory Library snapshot is both revisioned and already copied. If Library
        // has not been opened, read its persisted payload without calling ensureLoaded().
        val librarySnapshot = LibraryRepository.voiceSearchSnapshot(profileIndex)
        val libraryPayload = if (librarySnapshot == null) {
            LibraryStorage.loadPayload(profileIndex)?.takeIf(String::isNotBlank)
        } else {
            null
        }
        val libraryRevision = librarySnapshot?.contentRevision
            ?: libraryPayload?.hashCode()?.toLong()
            ?: 0L
        val downloadsRevision = DownloadsRepository.voiceSearchTitleMetadataRevision(profileIndex)
        val revision = LocalVoiceTitleIndexRevision(
            profileIndex = profileIndex,
            homeSnapshotRevision = homeRevision,
            libraryContentRevision = libraryRevision,
            downloadMetadataRevision = downloadsRevision,
        )

        return cache.getOrBuild(revision) {
            buildCandidates(
                profileIndex = profileIndex,
                profileKey = profileKey,
                librarySnapshot = librarySnapshot,
                libraryPayload = libraryPayload,
            )
        }
    }

    private fun buildCandidates(
        profileIndex: Int,
        profileKey: String?,
        librarySnapshot: LibraryLocalSnapshot?,
        libraryPayload: String?,
    ): List<LocalTitleCandidate> {
        val candidates = linkedMapOf<String, LocalTitleCandidate>()

        fun add(meta: MetaDetails) {
            val mediaType = normalizeType(meta.type) ?: return
            if (meta.id.isBlank() || meta.name.isBlank()) return
            val normalized = meta.copy(type = mediaType)
            val key = "$mediaType:${meta.id}"
            val candidate = LocalTitleCandidate(meta.id, mediaType, meta.name, normalized)
            val existing = candidates[key]
            if (existing == null) {
                if (candidates.size < MAX_INDEX_CANDIDATES) candidates[key] = candidate
            } else if (metadataCompleteness(normalized) > metadataCompleteness(existing.meta)) {
                candidates[key] = candidate
            }
        }

        fun addPreview(preview: MetaPreview) {
            val mediaType = normalizeType(preview.type) ?: return
            add(
                MetaDetails(
                    id = preview.id,
                    type = mediaType,
                    name = preview.name,
                    poster = preview.poster,
                    background = preview.banner,
                    logo = preview.logo,
                    description = preview.description,
                    releaseInfo = preview.releaseInfo,
                    status = preview.status,
                    imdbRating = preview.imdbRating,
                    ageRating = preview.ageRating,
                    runtime = preview.runtime,
                    language = preview.language,
                    externalRatings = preview.externalRatings,
                    genres = preview.genres,
                ),
            )
        }

        if (!profileKey.isNullOrBlank()) {
            HomeSnapshotStore.load(profileKey)?.let { snapshot ->
                snapshot.heroItems.forEach(::addPreview)
                snapshot.sections.forEach { (_, section) -> section.items.forEach(::addPreview) }
            }
        }

        val libraryItems: List<LibraryItem> = when {
            librarySnapshot != null -> librarySnapshot.items
            !libraryPayload.isNullOrBlank() ->
                LibraryStoragePayloadCodec.decode(libraryPayload).items
            else -> emptyList()
        }
        libraryItems.forEach { item -> addPreview(item.toMetaPreview()) }

        val downloadsPayload = DownloadsStorage.loadPayload(profileIndex).orEmpty()
        if (downloadsPayload.isNotBlank()) {
            val decoded = DownloadsCodec.decodePayload(downloadsPayload)
            decoded.showMetadata.values.forEach { stored ->
                add(stored.toMetaDetails(decoded.items.filter { it.parentMetaId == stored.showId }))
            }
            decoded.items.asSequence()
                .filter { !it.isEpisode && it.parentMetaId.isNotBlank() }
                .forEach { item ->
                    add(
                        MetaDetails(
                            id = item.parentMetaId,
                            type = normalizeType(item.parentMetaType) ?: return@forEach,
                            name = item.title,
                            poster = item.poster,
                            background = item.background,
                            logo = item.logo,
                        ),
                    )
                }
        }

        return candidates.values.sortedWith(
            compareBy<LocalTitleCandidate> { it.title.lowercase() }
                .thenBy { it.type }
                .thenBy { it.id },
        )
    }

    private fun metadataCompleteness(meta: MetaDetails): Int =
        (if (!meta.poster.isNullOrBlank()) 1 else 0) +
            (if (!meta.background.isNullOrBlank()) 1 else 0) +
            (if (!meta.description.isNullOrBlank()) 2 else 0) +
            (if (meta.genres.isNotEmpty()) 1 else 0) +
            (if (meta.videos.isNotEmpty()) 4 else 0) +
            (if (!meta.releaseInfo.isNullOrBlank()) 1 else 0)

    private fun normalizeType(type: String): String? = when (type.trim().lowercase()) {
        "movie", "film" -> "movie"
        "series", "show", "tv", "tvshow", "tv_show" -> "series"
        else -> null
    }
}
