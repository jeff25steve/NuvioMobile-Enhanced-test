package com.nuvio.app.features.home

import com.nuvio.app.features.tmdb.TmdbTitleLanguage
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.details.OpenMetadata
import com.nuvio.app.features.details.components.DetailOverallRatingPresentation
import com.nuvio.app.features.details.components.detailImdbRatingText
import com.nuvio.app.features.details.components.resolveDetailOverallRatings
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.details.parseRuntimeMinutes
import com.nuvio.app.features.mdblist.MdbListMetadataService
import com.nuvio.app.features.mdblist.MdbListSettings
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import com.nuvio.app.features.mdblist.orderRatingsForDisplay
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class HomeHeroState(
    val items: List<MetaPreview>,
    val showImdbRating: Boolean,
    val showMdbListRatings: Boolean,
    val ratingOrder: List<String> = MdbListMetadataService.PROVIDER_PRIORITY_ORDER,
    // Existing opaque local UI-session epoch, not proof of feed source ownership.
    val selectionSessionEpoch: Long? = null,
)

internal data class HomeHeroMeta(
    val details: HomeHeroFacts? = null,
    val ratings: List<MetaExternalRating> = emptyList(),
    val detailsFromOffline: Boolean = false,
) {
    constructor(
        details: MetaDetails,
        ratings: List<MetaExternalRating> = emptyList(),
        detailsFromOffline: Boolean = false,
    ) : this(details.toHomeHeroFacts(), ratings, detailsFromOffline)
}

internal fun needsHomeHeroDetailsFetch(
    cachedMeta: HomeHeroMeta?,
    repositoryCachedDetails: HomeHeroFacts? = null,
): Boolean = (cachedMeta?.details == null || cachedMeta?.detailsFromOffline == true) &&
    repositoryCachedDetails == null

internal object HomeHeroMetaRepository {
    private val dispatcher = Dispatchers.Default.limitedParallelism(1)
    private val cache = HomeHeroMetaCache()
    val metas = cache.snapshot

    suspend fun load(
        items: List<MetaPreview>,
        ratingSettings: MdbListSettings?,
        retainedItems: List<MetaPreview> = items,
        metadataRevision: Long = MetaDetailsRepository.metadataRevision.value,
    ) {
        if (!MetaDetailsRepository.prepareMetadataOwner(metadataRevision)) return
        // Keep loaded metadata for every item in the bounded carousel; page
        // changes do not replace this stable screen-owned load.
        val keys = retainedItems.mapTo(mutableSetOf(), MetaPreview::stableKey)
        if (!MetaDetailsRepository.withCurrentMetadataOwner(metadataRevision) { cache.retain(metadataRevision, keys) }) return
        val permits = Semaphore(DETAILS_FETCH_CONCURRENCY)
        withContext(dispatcher) {
            items.forEach { item ->
                launch { loadItem(item, ratingSettings, permits, metadataRevision) }
            }
        }
    }

    private suspend fun loadItem(
        item: MetaPreview,
        ratingSettings: MdbListSettings?,
        permits: Semaphore,
        metadataRevision: Long,
    ) {
        if (metadataRevision != MetaDetailsRepository.metadataRevision.value) return
        val key = item.stableKey()
        val cachedMeta = cache.snapshot.value.metasFor(metadataRevision)[key]
        // Other app surfaces may already have populated the shared details cache.
        // Reuse it instead of issuing a second provider lookup for a Home card.
        val repositoryCachedDetails = cachedMeta?.takeUnless(HomeHeroMeta::detailsFromOffline)?.details
            ?: MetaDetailsRepository.peekForHomeHero(item.type, item.id, metadataRevision)?.toHomeHeroFacts()
        // Basic downloaded metadata is useful immediately, but it does not prove
        // provider hydration finished. Never suppress the real lookup on that basis.
        if (repositoryCachedDetails == null && cachedMeta?.details == null) {
            val offline = MetaDetailsRepository.peekOfflineForHomeHero(item.type, item.id, metadataRevision)
                ?.toHomeHeroFacts()
            if (offline != null) MetaDetailsRepository.withCurrentMetadataOwner(metadataRevision) {
                cache.update(metadataRevision, key) { current ->
                    if (current.details != null) current
                    else current.copy(details = offline, detailsFromOffline = true)
                }
            }
        }
        coroutineScope {
            val details = async {
                if (needsHomeHeroDetailsFetch(cachedMeta, repositoryCachedDetails)) {
                    permits.withPermit {
                        if (MetaDetailsRepository.isCurrentMetadataOwner(metadataRevision)) fetchDetails(item, metadataRevision)
                        else null
                    }
                } else {
                    repositoryCachedDetails
                }
            }
            launch {
                if (!MetaDetailsRepository.isCurrentMetadataOwner(metadataRevision)) return@launch
                val ratings = ratingSettings
                    ?.let { settings -> fetchRatings(item, settings) { details.await() } }
                    .orEmpty()
                MetaDetailsRepository.withCurrentMetadataOwner(metadataRevision) {
                    cache.update(metadataRevision, key) { meta -> meta.copy(ratings = ratings) }
                }
            }
            val resolved = details.await() ?: return@coroutineScope
            MetaDetailsRepository.withCurrentMetadataOwner(metadataRevision) {
                cache.update(metadataRevision, key) { meta -> meta.copy(details = resolved, detailsFromOffline = false) }
            }
        }
    }

    private suspend fun fetchDetails(item: MetaPreview, metadataRevision: Long): HomeHeroFacts? =
        try {
            MetaDetailsRepository.fetchForHomeHero(type = item.type, id = item.id, expectedRevision = metadataRevision)
                ?.toHomeHeroFacts()
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            null
        }

    private suspend fun fetchRatings(
        item: MetaPreview,
        settings: MdbListSettings,
        details: suspend () -> HomeHeroFacts?,
    ): List<MetaExternalRating> {
        val preview = MetaDetails(id = item.id, type = item.type, name = item.name)
        val meta = if (MdbListMetadataService.shouldFetchForMeta(preview, item.id, settings)) {
            preview
        } else {
            details()?.ratingLookupMeta() ?: return emptyList()
        }
        return try {
            withTimeoutOrNull(RATINGS_TIMEOUT_MS) {
                MdbListMetadataService.enrichMeta(
                    meta = meta,
                    fallbackItemId = item.id,
                    settings = settings,
                ).externalRatings
            }.orEmpty()
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            emptyList()
        }
    }
}

internal fun MetaPreview.withHeroMeta(
    meta: HomeHeroMeta,
    useOriginalTitle: Boolean,
    allowedAddonRatingSources: Set<String> = emptySet(),
): MetaPreview {
    val details = meta.details
    return copy(
        name = details?.name?.takeIf { useOriginalTitle && it.isNotBlank() } ?: name,
        description = description?.takeIf { it.isNotBlank() }
            ?: details?.description?.takeIf { it.isNotBlank() },
        releaseInfo = homeHeroReleaseInfoWithDetails(meta),
        logo = details?.logo?.takeIf { it.isNotBlank() } ?: logo,
        genres = details?.genres?.takeIf { values -> values.any { it.isNotBlank() } } ?: genres,
        imdbRating = details?.imdbRating.validHeroImdbScore() ?: imdbRating.validHeroImdbScore(),
        // A provider's explicit zero duration must not hide a known positive catalogue runtime.
        runtime = details?.runtime?.takeIf { it.isNotBlank() }
            ?.takeUnless { detailRuntime ->
                isExplicitZeroHeroRuntime(detailRuntime) &&
                    parseRuntimeMinutes(runtime)?.let { it > 0 } == true
            } ?: runtime,
        status = details?.status?.takeIf { it.isNotBlank() } ?: status,
        ageRating = details?.ageRating?.takeIf { it.isNotBlank() } ?: ageRating,
        language = details?.language?.takeIf { it.isNotBlank() } ?: language,
        externalRatings = meta.ratings,
        homeHeroAddonRatings = details?.takeIf {
            !meta.detailsFromOffline && it.id == id && it.type == type
        }?.addonRatings?.filter { it.source in allowedAddonRatingSources }.orEmpty(),
    )
}

/** Mirror Details' keyless/basic-info consent and active source selection without a new fetch. */
internal fun allowedHomeHeroAddonRatingSources(
    useBasicInfo: Boolean,
    privateViewingEnabled: Boolean,
    openMetadataEnabled: Boolean,
    showOverallRatings: Boolean,
    showMdbListRatings: Boolean,
    enabledMdbSources: Set<String>,
): Set<String> {
    if (!useBasicInfo || privateViewingEnabled || !openMetadataEnabled || !showOverallRatings) {
        return emptySet()
    }
    val knownSources = MdbListMetadataService.PROVIDER_PRIORITY_ORDER.toSet()
    return if (showMdbListRatings) knownSources.intersect(enabledMdbSources) else knownSources
}

/** Use the same source-aware merge as Details; Home keeps its raw IMDb when MDBList is empty. */
internal fun resolveHomeHeroRatings(
    item: MetaPreview,
    showImdbRating: Boolean,
    showMdbListRatings: Boolean,
    ratingOrder: List<String>,
): DetailOverallRatingPresentation {
    val actualMdbRatings = if (showMdbListRatings) item.externalRatings else emptyList()
    // No new addon presentation: preserve the old Home input/order exactly.
    if (!showImdbRating || item.homeHeroAddonRatings.isEmpty()) {
        return DetailOverallRatingPresentation(
            nativeImdb = detailImdbRatingText(item.imdbRating, showImdbRating && actualMdbRatings.isEmpty()),
            ratings = actualMdbRatings,
        )
    }
    val knownSources = MdbListMetadataService.PROVIDER_PRIORITY_ORDER.toSet()
    val resolved = resolveDetailOverallRatings(
        rawImdb = item.imdbRating,
        addonRatings = item.homeHeroAddonRatings,
        externalRatings = actualMdbRatings,
        showOverallRatings = showImdbRating,
        allowAddonRatings = item.homeHeroAddonRatings.isNotEmpty(),
        isMdbListActive = actualMdbRatings.isNotEmpty(),
        enabledMdbSources = knownSources,
        order = ratingOrder,
    )
    // Keep the exact existing visible MDBList cohort, before admitting any
    // extra addon source. A higher-priority addon must not displace a
    // previously visible actual score. The standalone IMDb fact uses one
    // of the same three slots, so added sources cannot crowd the hero.
    val actualCohort = orderRatingsForDisplay(actualMdbRatings, ratingOrder, HOME_HERO_RATING_LIMIT)
        .filter { it.source in knownSources && it.value.isFinite() }
    val actualSources = actualMdbRatings.filter { it.source in knownSources && it.value.isFinite() }
        .mapTo(mutableSetOf()) { it.source }
    val remaining = (HOME_HERO_RATING_LIMIT - actualCohort.size -
        if (resolved.nativeImdb != null) 1 else 0).coerceAtLeast(0)
    val addonCohort = resolved.ratings.filter { it.source !in actualSources }.take(remaining)
    return resolved.copy(ratings = orderRatingsForDisplay(actualCohort + addonCohort, ratingOrder))
}

// Only the fully matched zero-duration formats are placeholders. The shared display parser
// deliberately accepts partial h/m tokens; don't interpret unparsed provider prose as zero.
private val explicitZeroHeroRuntime = Regex(
    """(?i)(?:0+|0+\s*:\s*0{1,2}|0+\s*m(?:in(?:ute)?s?)?|0+\s*h(?:ours?)?(?:\s*0+\s*m(?:in(?:ute)?s?)?)?)""",
)

private fun isExplicitZeroHeroRuntime(raw: String): Boolean =
    explicitZeroHeroRuntime.matches(raw.trim()) && parseRuntimeMinutes(raw) == 0

// Match the supported IMDb scale and the hero's existing positive-score display rule.
// Provider sentinel strings must not hide an already available catalogue score.
internal fun String?.heroImdbScoreValue(): Double? =
    this?.trim()?.toDoubleOrNull()?.takeIf { it > 0.0 && it <= 10.0 }

private fun String?.validHeroImdbScore(): String? =
    this?.takeIf { it.heroImdbScoreValue() != null }

/** Match the bounded Home carousel and keep its first item highest priority. */
internal fun homeHeroMetadataItems(items: List<MetaPreview>): List<MetaPreview> =
    items.distinctBy(MetaPreview::stableKey).take(HOME_HERO_METADATA_LIMIT)

@Composable
internal fun HomeHeroMetaLoadEffect(items: List<MetaPreview>) {
    val mdbListSettings by remember {
        MdbListSettingsRepository.ensureLoaded()
        MdbListSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val ratingSettings = mdbListSettings.takeIf { it.isActive && it.showOnHero }
    val metadataRevision by MetaDetailsRepository.metadataRevision.collectAsStateWithLifecycle()
    val ownerAvailability by MetaDetailsRepository.ownerAvailability.collectAsStateWithLifecycle()
    val plannedItems = homeHeroMetadataItems(items)
    val itemKeys = plannedItems.map(MetaPreview::stableKey)
    val latestItems = rememberUpdatedState(plannedItems)

    // The full bounded carousel identity is stable across page transitions and
    // metadata presentation updates. Explicit cache invalidation still reloads it.
    LaunchedEffect(itemKeys, ratingSettings, metadataRevision, ownerAvailability) {
        if (!ownerAvailability.ready) return@LaunchedEffect
        delay(LOAD_DEBOUNCE_MS)
        HomeHeroMetaRepository.load(
            items = latestItems.value,
            ratingSettings = ratingSettings,
            metadataRevision = metadataRevision,
        )
    }
}

@Composable
internal fun rememberHomeHeroState(items: List<MetaPreview>): HomeHeroState {
    val mdbListSettings by remember {
        MdbListSettingsRepository.ensureLoaded()
        MdbListSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val metaScreenSettings by remember {
        MetaScreenSettingsRepository.ensureLoaded()
        MetaScreenSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val tmdbSettings by remember {
        TmdbSettingsRepository.ensureLoaded()
        TmdbSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val playerSettings by remember {
        PlayerSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val snapshot by HomeHeroMetaRepository.metas.collectAsStateWithLifecycle()
    val metadataRevision by MetaDetailsRepository.metadataRevision.collectAsStateWithLifecycle()
    val ownerAvailability by MetaDetailsRepository.ownerAvailability.collectAsStateWithLifecycle()
    val ownerReady = ownerAvailability.ready && MetaDetailsRepository.isCurrentMetadataOwner(metadataRevision)
    val metas = if (ownerReady) snapshot.metasFor(metadataRevision) else emptyMap()
    val showMdbListRatings = mdbListSettings.isActive && mdbListSettings.showOnHero
    val useOriginalTitle = tmdbSettings.enabled &&
        tmdbSettings.titleLanguage == TmdbTitleLanguage.ORIGINAL

    val allowedAddonSources = allowedHomeHeroAddonRatingSources(
        useBasicInfo = tmdbSettings.useBasicInfo,
        privateViewingEnabled = playerSettings.privateViewingEnabled,
        openMetadataEnabled = OpenMetadata.enabled(tmdbSettings),
        showOverallRatings = metaScreenSettings.showOverallRatings,
        showMdbListRatings = showMdbListRatings,
        enabledMdbSources = mdbListSettings.enabledProvidersInPriorityOrder().toSet(),
    )
    val heroItems = remember(items, metas, useOriginalTitle, allowedAddonSources) {
        items.map { item ->
            metas[item.stableKey()]?.let { meta -> item.withHeroMeta(meta, useOriginalTitle, allowedAddonSources) }
                ?: if (item.homeHeroAddonRatings.isEmpty()) item else item.copy(homeHeroAddonRatings = emptyList())
        }
    }
    return HomeHeroState(
        items = heroItems,
        showImdbRating = metaScreenSettings.showOverallRatings,
        showMdbListRatings = showMdbListRatings,
        ratingOrder = mdbListSettings.ratingOrder,
        selectionSessionEpoch = ownerAvailability.epoch.takeIf { ownerReady },
    )
}

internal const val HOME_HERO_RATING_LIMIT = 3
private const val HOME_HERO_METADATA_LIMIT = 8
private const val DETAILS_FETCH_CONCURRENCY = 4
private const val RATINGS_TIMEOUT_MS = 5_000L
private const val LOAD_DEBOUNCE_MS = 400L
