package com.nuvio.app.features.voice

import com.nuvio.app.features.addons.voiceSearchProviderKey
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.StoredDownloadsPayload
import com.nuvio.app.features.downloads.OfflineMetadataRepository
import com.nuvio.app.features.downloads.toMetaDetails
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.home.HomeSnapshotStore
import com.nuvio.app.features.home.HomeUiState
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.LibraryStorageRevisionCache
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
    val homeContentRevision: Long = 0L,
)

/**
 * Lightweight fingerprint of the currently published Home rows and hero items.
 *
 * HomeSnapshotStore is persisted after a debounce, so a newly visible catalogue item can exist
 * in HomeRepository.uiState before it reaches disk. Include that transient-but-current content
 * in the voice-index cache key to avoid returning a stale index during the save window.
 */
internal fun homeVoiceSearchContentRevision(state: HomeUiState): Long =
    (state.sections.hashCode().toLong() shl 32) xor
        (state.heroItems.hashCode().toLong() and 0xFFFF_FFFFL)

/**
 * Projects the currently visible Home rows into the same local-only title candidates used by the
 * persisted Home snapshot. This lets a poster become searchable as soon as it is rendered, without
 * waiting for the snapshot debounce or fetching anything from its source.
 */
internal fun homeStateVoiceSearchCandidates(
    state: HomeUiState,
    maxCandidates: Int = 4_000,
): List<LocalTitleCandidate> {
    if (maxCandidates <= 0) return emptyList()
    val candidates = mutableListOf<LocalTitleCandidate>()
    val sectionPreviewIds = mutableSetOf<String>()

    fun addPreview(
        preview: MetaPreview,
        sectionProviderKey: String? = null,
        serverConnectionId: String? = null,
        isSectionItem: Boolean,
    ) {
        val mediaType = LocalTitleMatcher.normalizeMediaType(preview.type)
        if (mediaType != "movie" && mediaType != "series") return
        if (preview.id.isBlank() || preview.name.isBlank()) return

        val sectionIdentity = "$mediaType:${preview.id}"
        if (isSectionItem) sectionPreviewIds += sectionIdentity
        val providerKey = preview.preferredMetaProviderKey ?: sectionProviderKey
        val resolvedPreview = if (serverConnectionId != null && providerKey == null) {
            preview.withServerVoiceSearchIdentity(serverConnectionId)
        } else {
            preview
        }
        val artworkUrls = resolvedPreview.voiceSearchArtworkUrls()
        candidates += LocalTitleCandidate(
            id = resolvedPreview.id,
            type = mediaType,
            title = resolvedPreview.name,
            artworkUrl = artworkUrls.firstOrNull(),
            artworkFallbackUrls = artworkUrls.drop(1),
            alternateTitles = resolvedPreview.alternateTitles,
            preferredMetaProviderKey = providerKey,
            releaseYear = resolvedPreview.voiceSearchReleaseYear(),
            imdbRating = resolvedPreview.voiceSearchImdbRating(),
            logoUrl = resolvedPreview.logo,
        )
    }

    state.sections.forEach { section ->
        val sectionProviderKey = (section.target as? CatalogTarget.Addon)
            ?.manifestUrl
            ?.let(::voiceSearchProviderKey)
        val serverConnectionId = (section.target as? CatalogTarget.Server)?.connectionId
        section.items.forEach { preview ->
            addPreview(
                preview = preview,
                sectionProviderKey = sectionProviderKey,
                serverConnectionId = serverConnectionId,
                isSectionItem = true,
            )
        }
    }

    state.heroItems.forEach { preview ->
        val mediaType = LocalTitleMatcher.normalizeMediaType(preview.type)
        if (
            preview.preferredMetaProviderKey != null ||
            "$mediaType:${preview.id}" !in sectionPreviewIds
        ) {
            addPreview(preview = preview, isSectionItem = false)
        }
    }

    return selectFairVoiceSearchCandidates(
        sources = listOf(candidates),
        maxCandidates = maxCandidates,
    )
}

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
 * Selects candidates round-robin across independent catalogue sources. The per-source lists
 * are bounded by the caller; this final cap therefore cannot let a large Home snapshot consume
 * every slot before Library, offline metadata and Downloads are considered.
 */
internal fun selectFairVoiceSearchCandidates(
    sources: List<List<LocalTitleCandidate>>,
    maxCandidates: Int = 4_000,
): List<LocalTitleCandidate> {
    if (maxCandidates <= 0 || sources.isEmpty()) return emptyList()
    val selected = linkedMapOf<String, LocalTitleCandidate>()
    var sourceIndex = 0
    while (selected.size < maxCandidates && sources.any { sourceIndex < it.size }) {
        sources.forEach { source ->
            val candidate = source.getOrNull(sourceIndex) ?: return@forEach
            val key = candidate.identity
            val existing = selected[key]
            if (existing == null) {
                if (selected.size < maxCandidates) selected[key] = candidate
            } else {
                val artworkUrls = (
                    listOfNotNull(existing.artworkUrl, candidate.artworkUrl) +
                        existing.artworkFallbackUrls + candidate.artworkFallbackUrls
                    ).map(String::trim).filter(String::isNotBlank).distinct().take(5)
                val aliases = (existing.alternateTitles + candidate.alternateTitles)
                    .distinctBy(LocalTitleMatcher::normalize)
                    .take(8)
                val releaseYear = existing.releaseYear ?: candidate.releaseYear
                val imdbRating = existing.imdbRating ?: candidate.imdbRating
                val logoUrl = existing.logoUrl ?: candidate.logoUrl
                if (
                    artworkUrls.firstOrNull() != existing.artworkUrl ||
                    artworkUrls.drop(1) != existing.artworkFallbackUrls ||
                    aliases != existing.alternateTitles ||
                    releaseYear != existing.releaseYear ||
                    imdbRating != existing.imdbRating ||
                    logoUrl != existing.logoUrl
                ) {
                    selected[key] = existing.copy(
                        artworkUrl = artworkUrls.firstOrNull(),
                        artworkFallbackUrls = artworkUrls.drop(1),
                        alternateTitles = aliases,
                        releaseYear = releaseYear,
                        imdbRating = imdbRating,
                        logoUrl = logoUrl,
                    )
                }
            }
        }
        sourceIndex++
    }
    return selected.values.toList()
}

/**
 * Sort the matching view using a precomputed lowercase key. A 4,000-item catalogue needs
 * tens of thousands of comparator calls; lowercasing both titles inside each comparison
 * created avoidable temporary strings on every warm index rebuild.
 */
internal fun sortLocalVoiceTitleCandidates(
    candidates: List<LocalTitleCandidate>,
): List<LocalTitleCandidate> = candidates.sortedWith(
    compareBy<LocalTitleCandidate> { it.lowercaseTitle }
        .thenBy { it.type }
        .thenBy { it.id }
        .thenBy { it.preferredMetaProviderKey.orEmpty() },
)

/**
 * Reads profile-scoped local metadata without refreshing repositories or performing network work.
 *
 * The current in-memory Home rows are merged with the debounced persisted Home snapshot so
 * newly visible catalogue items are searchable immediately. Library, offline and download data
 * remain sourced from their existing local snapshots and revision caches.
 */
internal object LocalVoiceTitleIndex {
    private const val MAX_INDEX_CANDIDATES = 4_000

    private data class Snapshot(
        val revision: LocalVoiceTitleIndexRevision,
        val sourceOrderedCandidates: List<LocalTitleCandidate>,
    )

    private val cache = LocalVoiceTitleIndexCache<LocalTitleCandidate>()
    private val sortedCache = LocalVoiceTitleIndexCache<LocalTitleCandidate>()

    fun readContextualPhrases(maxPhrases: Int = 100): List<String> =
        buildVoiceSearchContextualPhrases(readSnapshot().sourceOrderedCandidates, maxPhrases)

    fun findCandidate(type: String, id: String): LocalTitleCandidate? =
        readCandidates().firstOrNull {
            it.id == id && it.type == normalizeType(type)
        }

    /**
     * Keep fair source order for contextual hints, but cache the separately sorted matching view.
     * Sorting the full 4,000-candidate catalogue on every warm activation was avoidable CPU work.
     */
    fun readCandidates(): List<LocalTitleCandidate> {
        val snapshot = readSnapshot()
        return sortedCache.getOrBuild(snapshot.revision) {
            sortLocalVoiceTitleCandidates(snapshot.sourceOrderedCandidates)
        }
    }

    private fun readSnapshot(): Snapshot {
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
        val liveHomeState = HomeRepository.uiState.value
        val liveHomeRevision = homeVoiceSearchContentRevision(liveHomeState)

        // A loaded in-memory Library snapshot is already copied and revisioned.
        val librarySnapshot = LibraryRepository.voiceSearchSnapshot(profileIndex)
        // Once this profile's revision is known, a warm candidate-cache hit avoids reading the
        // large persisted JSON value from SharedPreferences/NSUserDefaults entirely.
        val cachedLibraryRevision = if (librarySnapshot == null) {
            LibraryStorageRevisionCache.cachedRevision(profileIndex)
        } else {
            null
        }
        val libraryPayloadWasChecked = librarySnapshot == null && cachedLibraryRevision == null
        val libraryPayloadForRevision = if (libraryPayloadWasChecked) {
            LibraryStorage.loadPayload(profileIndex)?.takeIf(String::isNotBlank)
                .also { payload ->
                    if (payload == null) LibraryStorageRevisionCache.rememberRevision(profileIndex, 0L)
                }
        } else {
            null
        }
        val libraryRevision = librarySnapshot?.contentRevision
            ?: cachedLibraryRevision
            ?: libraryPayloadForRevision?.let {
                LibraryStorageRevisionCache.getOrFingerprint(profileIndex, it)
            }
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
            homeContentRevision = liveHomeRevision,
        )

        val candidates = cache.getOrBuild(revision) {
            buildCandidates(
                profileKey = profileKey,
                liveHomeState = liveHomeState,
                librarySnapshot = librarySnapshot,
                libraryPayload = when {
                    librarySnapshot != null -> null
                    libraryPayloadWasChecked -> libraryPayloadForRevision
                    else -> LibraryStorage.loadPayload(profileIndex)?.takeIf(String::isNotBlank)
                },
                offlineMetadata = offlineMetadata.items,
                downloadsPayload = downloadsSnapshot.payload,
            )
        }
        return Snapshot(revision, candidates)
    }

    private fun buildCandidates(
        profileKey: String?,
        liveHomeState: HomeUiState,
        librarySnapshot: LibraryLocalSnapshot?,
        libraryPayload: String?,
        offlineMetadata: List<com.nuvio.app.features.downloads.StoredOfflineMeta>,
        downloadsPayload: StoredDownloadsPayload,
    ): List<LocalTitleCandidate> {
        val homeCandidates = linkedMapOf<String, LocalTitleCandidate>()
        val libraryCandidates = linkedMapOf<String, LocalTitleCandidate>()
        val offlineCandidates = linkedMapOf<String, LocalTitleCandidate>()
        val downloadCandidates = linkedMapOf<String, LocalTitleCandidate>()

        fun add(
            target: MutableMap<String, LocalTitleCandidate>,
            type: String,
            id: String,
            title: String,
            artworkUrl: String? = null,
            alternateTitles: List<String> = emptyList(),
            preferredMetaProviderKey: String? = null,
            artworkFallbackUrls: List<String> = emptyList(),
            releaseYear: Int? = null,
            imdbRating: String? = null,
            logoUrl: String? = null,
        ) {
            val mediaType = normalizeType(type) ?: return
            if (id.isBlank() || title.isBlank()) return
            val providerKey = preferredMetaProviderKey?.takeIf(String::isNotBlank)
            val key = "$mediaType:${providerKey ?: "local"}:$id"
            val safeArtworkUrls = (listOfNotNull(artworkUrl) + artworkFallbackUrls)
                .asSequence()
                .map(String::trim)
                .filter(String::isNotBlank)
                .distinct()
                .take(5)
                .toList()
            val usableArtwork = safeArtworkUrls.firstOrNull()
            val safeFallbackArtworkUrls = safeArtworkUrls.drop(1)
            val safeLogoUrl = logoUrl?.trim()?.takeIf(String::isNotBlank)
            val safeImdbRating = imdbRating?.trim()?.takeIf(String::isNotBlank)
            val safeAlternateTitles = alternateTitles.asSequence()
                .map { it.trim().take(160) }
                .filter(String::isNotBlank)
                .distinctBy(LocalTitleMatcher::normalize)
                .take(8)
                .toList()
            val existing = target[key]
            when {
                existing == null && target.size < MAX_INDEX_CANDIDATES -> {
                    target[key] = LocalTitleCandidate(
                        id = id,
                        type = mediaType,
                        title = title,
                        artworkUrl = usableArtwork,
                        artworkFallbackUrls = safeFallbackArtworkUrls,
                        alternateTitles = safeAlternateTitles,
                        preferredMetaProviderKey = providerKey,
                        releaseYear = releaseYear,
                        imdbRating = safeImdbRating,
                        logoUrl = safeLogoUrl,
                    )
                }
                existing != null -> {
                    val mergedArtworkUrls = (
                        listOfNotNull(existing.artworkUrl, usableArtwork) +
                            existing.artworkFallbackUrls + safeFallbackArtworkUrls
                        ).distinct().take(5)
                    val aliases = (existing.alternateTitles + safeAlternateTitles)
                        .distinctBy(LocalTitleMatcher::normalize)
                        .take(8)
                    val mergedReleaseYear = existing.releaseYear ?: releaseYear
                    val mergedImdbRating = existing.imdbRating ?: safeImdbRating
                    val mergedLogoUrl = existing.logoUrl ?: safeLogoUrl
                    if (
                        mergedArtworkUrls.firstOrNull() != existing.artworkUrl ||
                        mergedArtworkUrls.drop(1) != existing.artworkFallbackUrls ||
                        aliases != existing.alternateTitles ||
                        mergedReleaseYear != existing.releaseYear ||
                        mergedImdbRating != existing.imdbRating ||
                        mergedLogoUrl != existing.logoUrl
                    ) {
                        target[key] = existing.copy(
                            artworkUrl = mergedArtworkUrls.firstOrNull(),
                            artworkFallbackUrls = mergedArtworkUrls.drop(1),
                            alternateTitles = aliases,
                            releaseYear = mergedReleaseYear,
                            imdbRating = mergedImdbRating,
                            logoUrl = mergedLogoUrl,
                        )
                    }
                }
            }
        }

        fun addPreview(
            target: MutableMap<String, LocalTitleCandidate>,
            preview: MetaPreview,
            sectionProviderKey: String? = null,
            serverConnectionId: String? = null,
        ) {
            val providerKey = preview.preferredMetaProviderKey ?: sectionProviderKey
            val resolvedPreview = if (serverConnectionId != null && providerKey == null) {
                preview.withServerVoiceSearchIdentity(serverConnectionId)
            } else {
                preview
            }
            val artworkUrls = resolvedPreview.voiceSearchArtworkUrls()
            add(
                target = target,
                type = resolvedPreview.type,
                id = resolvedPreview.id,
                title = resolvedPreview.name,
                artworkUrl = artworkUrls.firstOrNull(),
                artworkFallbackUrls = artworkUrls.drop(1),
                alternateTitles = resolvedPreview.alternateTitles,
                preferredMetaProviderKey = providerKey,
                releaseYear = resolvedPreview.voiceSearchReleaseYear(),
                imdbRating = resolvedPreview.voiceSearchImdbRating(),
                logoUrl = resolvedPreview.logo,
            )
        }

        val liveSectionPreviewIds = liveHomeState.sections
            .flatMap { section ->
                section.items.map { preview ->
                    "${LocalTitleMatcher.normalizeMediaType(preview.type)}:${preview.id}"
                }
            }
            .toMutableSet()
        homeStateVoiceSearchCandidates(
            state = liveHomeState,
            maxCandidates = MAX_INDEX_CANDIDATES,
        ).forEach { candidate ->
            add(
                target = homeCandidates,
                type = candidate.type,
                id = candidate.id,
                title = candidate.title,
                artworkUrl = candidate.artworkUrl,
                artworkFallbackUrls = candidate.artworkFallbackUrls,
                alternateTitles = candidate.alternateTitles,
                preferredMetaProviderKey = candidate.preferredMetaProviderKey,
                releaseYear = candidate.releaseYear,
                imdbRating = candidate.imdbRating,
                logoUrl = candidate.logoUrl,
            )
        }

        if (!profileKey.isNullOrBlank()) {
            HomeSnapshotStore.load(profileKey)?.let { snapshot ->
                val sectionPreviewIds = liveSectionPreviewIds.toMutableSet()
                snapshot.sections.forEach { (_, section) ->
                    val sectionProviderKey = (section.target as? CatalogTarget.Addon)
                        ?.manifestUrl
                        ?.let(::voiceSearchProviderKey)
                    val serverConnectionId = (section.target as? CatalogTarget.Server)?.connectionId
                    section.items.forEach { preview ->
                        val normalizedType = normalizeType(preview.type) ?: preview.type.lowercase()
                        sectionPreviewIds += "$normalizedType:${preview.id}"
                        addPreview(
                            target = homeCandidates,
                            preview = preview,
                            sectionProviderKey = sectionProviderKey,
                            serverConnectionId = serverConnectionId,
                        )
                    }
                }
                snapshot.heroItems.forEach { preview ->
                    val normalizedType = normalizeType(preview.type) ?: preview.type.lowercase()
                    if (preview.preferredMetaProviderKey != null ||
                        "$normalizedType:${preview.id}" !in sectionPreviewIds
                    ) {
                        addPreview(homeCandidates, preview)
                    }
                }
            }
        }

        val libraryItems: List<LibraryItem> = when {
            librarySnapshot != null -> librarySnapshot.items
            !libraryPayload.isNullOrBlank() ->
                LibraryStoragePayloadCodec.decode(libraryPayload).items
            else -> emptyList()
        }
        libraryItems.forEach { item -> addPreview(libraryCandidates, item.toMetaPreview()) }

        offlineMetadata.forEach { stored ->
            add(
                target = offlineCandidates,
                type = stored.type,
                id = stored.showId,
                title = stored.title,
                artworkUrl = stored.poster?.takeIf(String::isNotBlank) ?: stored.background,
                artworkFallbackUrls = listOfNotNull(stored.background, stored.poster),
            )
        }

        if (downloadsPayload.items.isNotEmpty() || downloadsPayload.showMetadata.isNotEmpty()) {
            val decoded = downloadsPayload
            // Group once instead of rescanning the complete downloads list for every show.
            val itemsByShowId = decoded.items.groupBy(DownloadItem::parentMetaId)
            decoded.showMetadata.values.forEach { stored ->
                val meta = stored.toMetaDetails(itemsByShowId[stored.showId].orEmpty())
                add(
                    target = downloadCandidates,
                    type = meta.type,
                    id = meta.id,
                    title = meta.name,
                    artworkUrl = meta.poster?.takeIf(String::isNotBlank) ?: meta.background,
                    artworkFallbackUrls = listOfNotNull(meta.background, meta.poster),
                    releaseYear = voiceSearchReleaseYear(null, meta.releaseInfo),
                    imdbRating = meta.voiceSearchImdbRating(),
                    logoUrl = meta.logo,
                )
            }
            decoded.items.asSequence()
                .filter { !it.isEpisode && it.parentMetaId.isNotBlank() }
                .forEach { item ->
                    add(
                        target = downloadCandidates,
                        type = item.parentMetaType,
                        id = item.parentMetaId,
                        title = item.title,
                        artworkUrl = item.poster?.takeIf(String::isNotBlank) ?: item.background,
                        artworkFallbackUrls = listOfNotNull(item.background, item.poster),
                    )
                }
        }

        return selectFairVoiceSearchCandidates(
            sources = listOf(
                homeCandidates.values.toList(),
                libraryCandidates.values.toList(),
                offlineCandidates.values.toList(),
                downloadCandidates.values.toList(),
            ),
            maxCandidates = MAX_INDEX_CANDIDATES,
        )
    }

    private fun normalizeType(type: String): String? = when (
        type.trim().lowercase().replace(" ", "").replace("_", "")
    ) {
        "movie", "film" -> "movie"
        "series", "show", "tv", "tvshow" -> "series"
        else -> null
    }
}
