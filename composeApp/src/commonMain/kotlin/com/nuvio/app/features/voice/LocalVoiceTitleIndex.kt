package com.nuvio.app.features.voice

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.downloads.DownloadsCodec
import com.nuvio.app.features.downloads.DownloadsStorage
import com.nuvio.app.features.downloads.toMetaDetails
import com.nuvio.app.features.home.HomeSnapshotStore
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryStorage
import com.nuvio.app.features.library.LibraryStoragePayloadCodec
import com.nuvio.app.features.library.toMetaPreview
import com.nuvio.app.features.profiles.ProfileRepository

/**
 * Reads only already-persisted, profile-scoped media metadata.
 *
 * This class deliberately avoids repository ensureLoaded/refresh methods: those can resume sync,
 * restore active downloads, fetch add-ons or otherwise perform network work.
 */
internal object LocalVoiceTitleIndex {
    fun findCandidate(type: String, id: String): LocalTitleCandidate? =
        readCandidates().firstOrNull {
            it.id == id && it.type == normalizeType(type)
        }

    fun readCandidates(): List<LocalTitleCandidate> {
        val profileIndex = ProfileRepository.activeProfileId
        val candidates = linkedMapOf<String, LocalTitleCandidate>()

        fun add(meta: MetaDetails) {
            val mediaType = normalizeType(meta.type) ?: return
            if (meta.id.isBlank() || meta.name.isBlank()) return
            val normalized = meta.copy(type = mediaType)
            val key = "$mediaType:${meta.id}"
            val candidate = LocalTitleCandidate(meta.id, mediaType, meta.name, normalized)
            val existing = candidates[key]
            if (existing == null || metadataCompleteness(normalized) > metadataCompleteness(existing.meta)) {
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

        val profileKey = HomeSnapshotStore.currentProfileKey()
        if (!profileKey.isNullOrBlank()) {
            HomeSnapshotStore.load(profileKey)?.let { snapshot ->
                snapshot.heroItems.forEach(::addPreview)
                snapshot.sections.forEach { (_, section) -> section.items.forEach(::addPreview) }
            }
        }

        LibraryStorage.loadPayload(profileIndex)
            ?.takeIf(String::isNotBlank)
            ?.let(LibraryStoragePayloadCodec::decode)
            ?.items
            ?.forEach { item -> addPreview(item.toMetaPreview()) }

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
