package com.nuvio.app.features.voice

import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.StoredDownloadsPayload
import com.nuvio.app.features.downloads.OfflineMetadataRepository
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
    val profileIdentity: String,
    val homeSnapshotRevision: Long,
    val libraryContentRevision: Long,
    val downloadMetadataRevision: Long,
    val offlineMetadataRevision: Long,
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

    fun readContextualPhrases(maxPhrases: Int = 100): List<String> =
        buildVoiceSearchContextualPhrases(readSourceOrderedCandidates(), maxPhrases)

    fun findCandidate(type: String, id: String): LocalTitleCandidate? =
        readCandidates().firstOrNull {
            it.id == id && it.type == normalizeType(type)
        }

    fun readCandidates(): List<LocalTitleCandidate> = readSourceOrderedCandidates().sortedWith(
        compareBy<LocalTitleCandidate> { it.title.lowercase() }
            .thenBy { it.type }
            .thenBy { it.id },
    )

    private fun readSourceOrderedCandidates(): List<LocalTitleCandidate> {
        val profileIndex = ProfileRepository.activeProfileId
        val profile = ProfileRepository.state.value.profiles.firstOrNull {
            it.profileIndex == profileIndex
        }
        val profileIdentity = buildString {
            append(profile?.userId.orEmpty())
            append('|')
            append(profile?.id.orEmpty())
            append('|')
            append(profileIndex)
        }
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
            ?: libraryPayload?.let(LibraryStoragePayloadCodec::contentRevision)
            ?: libraryPayload?.hashCode()?.toLong()
            ?: 0L
        val downloadsSnapshot = DownloadsRepository.voiceSearchTitleMetadataSnapshot(profileIndex)
        val offlineMetadata = OfflineMetadataRepository.voiceSearchSnapshot()
        val revision = LocalVoiceTitleIndexRevision(
            profileIndex = profileIndex,
            profileIdentity = profileIdentity,
            homeSnapshotRevision = homeRevision,
            libraryContentRevision = libraryRevision,
            downloadMetadataRevision = downloadsSnapshot.revision,
            offlineMetadataRevision = offlineMetadata.revision,
        )

        return cache.getOrBuild(revision) {
            buildCandidates(
                profileKey = profileKey,
                librarySnapshot = librarySnapshot,
                libraryPayload = libraryPayload,
                offlineMetadata = offlineMetadata.items,
                downloadsPayload = downloadsSnapshot.payload,
            )
        }
    }

    private fun buildCandidates(
        profileKey: String?,
        librarySnapshot: LibraryLocalSnapshot?,
        libraryPayload: String?,
        offlineMetadata: List<com.nuvio.app.features.downloads.StoredOfflineMeta>,
        downloadsPayload: StoredDownloadsPayload,
    ): List<LocalTitleCandidate> {
        val candidates = linkedMapOf<String, LocalTitleCandidate>()

        fun add(
            type: String,
            id: String,
            title: String,
            artworkUrl: String? = null,
            alternateTitles: List<String> = emptyList(),
        ) {
            val mediaType = normalizeType(type) ?: return
            if (id.isBlank() || title.isBlank()) return
            val key = "$mediaType:$id"
            val usableArtwork = artworkUrl?.takeIf(String::isNotBlank)
            val existing = candidates[key]
            when {
                existing == null && candidates.size < MAX_INDEX_CANDIDATES -> {
                    candidates[key] = LocalTitleCandidate(
                        id = id,
                        type = mediaType,
                        title = title,
                        artworkUrl = usableArtwork,
                        alternateTitles = alternateTitles,
                    )
                }
                existing != null && existing.artworkUrl.isNullOrBlank() && usableArtwork != null -> {
                    candidates[key] = existing.copy(artworkUrl = usableArtwork)
                }
            }
        }

        fun addPreview(preview: MetaPreview) {
            add(
                type = preview.type,
                id = preview.id,
                title = preview.name,
                artworkUrl = preview.landscapePoster?.takeIf(String::isNotBlank)
                    ?: preview.rawLandscapePosterUrl?.takeIf(String::isNotBlank)
                    ?: preview.banner?.takeIf(String::isNotBlank)
                    ?: preview.poster?.takeIf(String::isNotBlank)
                    ?: preview.rawPosterUrl?.takeIf(String::isNotBlank),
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

        offlineMetadata.forEach { stored ->
            add(
                stored.type,
                stored.showId,
                stored.title,
                stored.background?.takeIf(String::isNotBlank) ?: stored.poster,
            )
        }

        if (downloadsPayload.items.isNotEmpty() || downloadsPayload.showMetadata.isNotEmpty()) {
            val decoded = downloadsPayload
            // Group once instead of rescanning the complete downloads list for every show.
            val itemsByShowId = decoded.items.groupBy(DownloadItem::parentMetaId)
            decoded.showMetadata.values.forEach { stored ->
                val meta = stored.toMetaDetails(itemsByShowId[stored.showId].orEmpty())
                add(meta.type, meta.id, meta.name, meta.background?.takeIf(String::isNotBlank) ?: meta.poster)
            }
            decoded.items.asSequence()
                .filter { !it.isEpisode && it.parentMetaId.isNotBlank() }
                .forEach { item ->
                    add(
                        item.parentMetaType,
                        item.parentMetaId,
                        item.title,
                        item.background?.takeIf(String::isNotBlank) ?: item.poster,
                    )
                }
        }

        // Preserve source insertion order (Home, Library, offline metadata, Downloads).
        // The contextual phrase selector samples this order so a large Home section does not
        // consume every recogniser hint. Matching itself ranks by score, not input order.
        return candidates.values.toList()
    }

    private fun normalizeType(type: String): String? = when (
        type.trim().lowercase().replace(" ", "").replace("_", "")
    ) {
        "movie", "film" -> "movie"
        "series", "show", "tv", "tvshow" -> "series"
        else -> null
    }
}
