package com.nuvio.app.features.home

import com.nuvio.app.core.storage.AppFileCache
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.profiles.CachedProfileAssociation
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileSettingsOwner
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

private val homeSnapshotJson = Json {
    ignoreUnknownKeys = true
}

@Serializable
internal data class SnapshotMeta(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val banner: String? = null,
    val logo: String? = null,
    val posterShape: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val rawReleaseDate: String? = null,
    val popularity: Double? = null,
    val voteCount: Int? = null,
    val imdbRating: String? = null,
    val genres: List<String> = emptyList(),
    val rawPosterUrl: String? = null,
    val landscapePoster: String? = null,
    val rawLandscapePosterUrl: String? = null,
    val customPosterOverlayApplied: Boolean = false,
    val alternateTitles: List<String> = emptyList(),
    val preferredMetaProviderKey: String? = null,
    val detailArtworkUrl: String? = null,
    val detailArtworkFallbackUrls: List<String> = emptyList(),
    val runtime: String? = null,
    val status: String? = null,
    val ageRating: String? = null,
    val language: String? = null,
    val externalRatings: List<SnapshotExternalRating> = emptyList(),
    val catalogMetaProviderKey: String? = null,
)

@Serializable
internal data class SnapshotExternalRating(
    val source: String,
    val value: Double,
    val isCertified: Boolean = false,
)

@Serializable
private data class SnapshotTarget(
    val kind: String,
    val contentType: String,
    val supportsPagination: Boolean = false,
    val manifestUrl: String? = null,
    val catalogId: String? = null,
    val genre: String? = null,
    val connectionId: String? = null,
    val libraryId: String? = null,
    val collectionId: String? = null,
)

@Serializable
private data class SnapshotSection(
    val cacheKey: String,
    val key: String,
    val title: String,
    val subtitle: String,
    val addonName: String,
    val target: SnapshotTarget,
    val items: List<SnapshotMeta>,
    val availableItemCount: Int,
    val hasMore: Boolean = false,
)

@Serializable
private data class SnapshotPayload(
    val profileKey: String,
    val savedAtMillis: Long,
    val sections: List<SnapshotSection> = emptyList(),
    val heroItems: List<SnapshotMeta> = emptyList(),
)

internal class HomeSnapshot(
    val profileKey: String,
    val savedAtMillis: Long,
    val sections: List<Pair<String, HomeCatalogSection>>,
    val heroItems: List<MetaPreview>,
)


internal class HomeSnapshotRevisionCache {
    private val lock = SynchronizedObject()
    private val revisions = mutableMapOf<String, Long>()

    fun getOrRead(profileKey: String, read: () -> Long?): Long? = synchronized(lock) {
        revisions[profileKey]?.let { return@synchronized it }
        read()?.also { revisions[profileKey] = it }
    }

    fun update(profileKey: String, revision: Long) = synchronized(lock) {
        revisions[profileKey] = revision
    }
}

/** An admitted local profile lease plus its exact existing snapshot partition. */
internal data class HomeSnapshotWriteOwner(
    val lease: ProfileSettingsOwner,
    val association: CachedProfileAssociation,
    val profileKey: String,
) {
    override fun toString(): String = "HomeSnapshotWriteOwner"
}

private fun snapshotProfileKey(profile: NuvioProfile): String =
    "${profile.userId}|${profile.id}|${profile.profileIndex}"

internal fun homeSnapshotWriteOwner(
    lease: ProfileSettingsOwner?,
    association: CachedProfileAssociation?,
    profile: NuvioProfile?,
): HomeSnapshotWriteOwner? {
    if (lease == null || association == null || profile == null) return null
    if (profile.profileIndex != lease.profileId || association.profileIndex != lease.profileId) return null
    // Do not write to a legacy account-less partition: it cannot establish an
    // account association. A known account's locally created blank record id
    // still has its exact index and ready revision for this admission.
    if (profile.userId.isBlank() || profile.userId != association.accountId ||
        profile.id != association.profileRecordId
    ) return null
    return HomeSnapshotWriteOwner(lease, association, snapshotProfileKey(profile))
}

internal object HomeSnapshotStore {
    private val revisionCache = HomeSnapshotRevisionCache()
    fun currentProfileKey(): String? {
        val profile = ProfileRepository.state.value.activeProfile ?: return null
        return snapshotProfileKey(profile)
    }

    /** Capture before refresh preparation or any asynchronous provider work. */
    fun captureWriteOwner(): HomeSnapshotWriteOwner? {
        val lease = ProfileRepository.captureProfileSettingsOwner(ProfileRepository.activeProfileId) ?: return null
        val association = ProfileRepository.captureCachedProfileAssociation(lease) ?: return null
        return ProfileRepository.runIfCurrentCachedProfileAssociation(lease, association) {
            homeSnapshotWriteOwner(lease, association, ProfileRepository.state.value.activeProfile)
        }
    }

    fun isWriteOwnerCurrent(owner: HomeSnapshotWriteOwner): Boolean =
        ProfileRepository.runIfCurrentCachedProfileAssociation(owner.lease, owner.association) {
            homeSnapshotWriteOwner(owner.lease, owner.association, ProfileRepository.state.value.activeProfile) == owner
        } == true

    private fun pathFor(profileKey: String): String =
        "home/${profileKey.length}_${profileKey.hashCode().toUInt()}.json"

    /**
     * Reads only the persisted revision field so a warm voice index does not deserialize every
     * home catalogue item on each activation.
     */
    fun revision(profileKey: String): Long? = revisionCache.getOrRead(profileKey) {
        runCatching {
            val payload = AppFileCache.read(pathFor(profileKey))?.takeIf(String::isNotBlank) ?: return@runCatching null
            val root = homeSnapshotJson.parseToJsonElement(payload) as? JsonObject ?: return@runCatching null
            if (root["profileKey"]?.jsonPrimitive?.content != profileKey) return@runCatching null
            root["savedAtMillis"]?.jsonPrimitive?.longOrNull
        }.getOrNull()
    }

    fun load(profileKey: String): HomeSnapshot? = runCatching {
        val payload = AppFileCache.read(pathFor(profileKey))?.takeIf(String::isNotBlank) ?: return null
        val decoded = homeSnapshotJson.decodeFromString<SnapshotPayload>(payload)
        if (decoded.profileKey != profileKey) return null
        HomeSnapshot(
            profileKey = profileKey,
            savedAtMillis = decoded.savedAtMillis,
            sections = decoded.sections.mapNotNull { section ->
                val target = section.target.toTarget() ?: return@mapNotNull null
                section.cacheKey to HomeCatalogSection(
                    key = section.key,
                    title = section.title,
                    subtitle = section.subtitle,
                    addonName = section.addonName,
                    target = target,
                    items = section.items.map { it.toMetaPreview() },
                    availableItemCount = section.availableItemCount,
                    hasMore = section.hasMore,
                )
            },
            heroItems = decoded.heroItems.map { it.toMetaPreview() },
        )
    }.getOrNull()

    fun save(
        owner: HomeSnapshotWriteOwner,
        savedAtMillis: Long,
        sections: List<Pair<String, HomeCatalogSection>>,
        heroItems: List<MetaPreview>,
        isCurrent: () -> Boolean,
    ) {
        if (!isCurrent()) return
        val profileKey = owner.profileKey
        runCatching {
            val payload = SnapshotPayload(
                profileKey = profileKey,
                savedAtMillis = savedAtMillis,
                sections = sections.mapNotNull { (cacheKey, section) ->
                    val target = section.target.toSnapshotTarget() ?: return@mapNotNull null
                    SnapshotSection(
                        cacheKey = cacheKey,
                        key = section.key,
                        title = section.title,
                        subtitle = section.subtitle,
                        addonName = section.addonName,
                        target = target,
                        items = section.items.map { it.toSnapshotMeta() },
                        availableItemCount = section.availableItemCount,
                        hasMore = section.hasMore,
                    )
                },
                heroItems = heroItems.map { it.toSnapshotMeta() },
            )
            val encoded = homeSnapshotJson.encodeToString(payload)
            // Serialization can outlive a profile/refresh transition. Check
            // again immediately before I/O, outside every ownership lock.
            if (!isCurrent()) return@runCatching
            AppFileCache.write(pathFor(profileKey), encoded)
            revisionCache.update(profileKey, savedAtMillis)
        }
    }
}

internal fun MetaPreview.toSnapshotMeta(): SnapshotMeta = SnapshotMeta(
    id = id,
    type = type,
    name = name,
    poster = poster,
    banner = banner,
    logo = logo,
    posterShape = posterShape.name,
    description = description,
    releaseInfo = releaseInfo,
    rawReleaseDate = rawReleaseDate,
    popularity = popularity,
    voteCount = voteCount,
    imdbRating = imdbRating,
    genres = genres,
    rawPosterUrl = rawPosterUrl,
    landscapePoster = landscapePoster,
    rawLandscapePosterUrl = rawLandscapePosterUrl,
    customPosterOverlayApplied = customPosterOverlayApplied,
    alternateTitles = alternateTitles,
    preferredMetaProviderKey = preferredMetaProviderKey,
    detailArtworkUrl = detailArtworkUrl,
    detailArtworkFallbackUrls = detailArtworkFallbackUrls,
    runtime = runtime,
    status = status,
    ageRating = ageRating,
    language = language,
    externalRatings = externalRatings.mapNotNull { rating ->
        rating.value.takeIf(Double::isFinite)?.let { value ->
            SnapshotExternalRating(rating.source, value, rating.isCertified)
        }
    },
    catalogMetaProviderKey = catalogMetaProviderKey,
)

internal fun SnapshotMeta.toMetaPreview(): MetaPreview = MetaPreview(
    id = id,
    type = type,
    name = name,
    poster = poster,
    banner = banner,
    logo = logo,
    posterShape = PosterShape.entries.firstOrNull { it.name == posterShape } ?: PosterShape.Poster,
    description = description,
    releaseInfo = releaseInfo,
    rawReleaseDate = rawReleaseDate,
    popularity = popularity,
    voteCount = voteCount,
    imdbRating = imdbRating,
    genres = genres,
    rawPosterUrl = rawPosterUrl,
    landscapePoster = landscapePoster,
    rawLandscapePosterUrl = rawLandscapePosterUrl,
    customPosterOverlayApplied = customPosterOverlayApplied,
    alternateTitles = alternateTitles,
    preferredMetaProviderKey = preferredMetaProviderKey,
    detailArtworkUrl = detailArtworkUrl,
    detailArtworkFallbackUrls = detailArtworkFallbackUrls,
    runtime = runtime,
    status = status,
    ageRating = ageRating,
    language = language,
    externalRatings = externalRatings.map { rating ->
        MetaExternalRating(rating.source, rating.value, rating.isCertified)
    },
    catalogMetaProviderKey = catalogMetaProviderKey,
)

private fun CatalogTarget.toSnapshotTarget(): SnapshotTarget? = when (this) {
    is CatalogTarget.Addon -> SnapshotTarget(
        kind = "addon",
        contentType = contentType,
        supportsPagination = supportsPagination,
        manifestUrl = manifestUrl,
        catalogId = catalogId,
        genre = genre,
    )
    is CatalogTarget.Server -> SnapshotTarget(
        kind = "server",
        contentType = contentType,
        connectionId = connectionId,
        libraryId = libraryId,
        collectionId = collectionId,
    )
    else -> null
}

private fun SnapshotTarget.toTarget(): CatalogTarget? = when (kind) {
    "addon" -> CatalogTarget.Addon(
        manifestUrl = manifestUrl ?: return null,
        contentType = contentType,
        catalogId = catalogId ?: return null,
        genre = genre,
        supportsPagination = supportsPagination,
    )
    "server" -> CatalogTarget.Server(
        connectionId = connectionId ?: return null,
        libraryId = libraryId,
        contentType = contentType,
        collectionId = collectionId,
    )
    else -> null
}
