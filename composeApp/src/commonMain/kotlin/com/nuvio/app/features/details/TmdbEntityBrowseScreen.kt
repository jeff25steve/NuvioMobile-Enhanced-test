package com.nuvio.app.features.details

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.core.ui.landscapePosterHeightForWidth
import com.nuvio.app.core.ui.landscapePosterWidth
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.features.home.components.HomeSkeletonRow
import com.nuvio.app.core.ui.skeleton
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.details.components.DetailPosterRailSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.TmdbEntityBrowseData
import com.nuvio.app.features.tmdb.TmdbEntityKind
import com.nuvio.app.features.tmdb.TmdbEntityMediaType
import com.nuvio.app.features.tmdb.TmdbEntityRailType
import com.nuvio.app.features.tmdb.TmdbEntityRail
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.navigation.LocalUseNativeNavigation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal sealed interface EntityBrowseUiState {
    data object Loading : EntityBrowseUiState
    data class Error(val message: String) : EntityBrowseUiState
    data class Success(val data: TmdbEntityBrowseData, val publicCatalogue: PublicEntityCatalogue? = null) : EntityBrowseUiState
}

private val ENTITY_BROWSE_WIDE_LAYOUT_MIN_WIDTH = 900.dp
private val ENTITY_BROWSE_WIDE_SIDEBAR_WIDTH = 392.dp

@Composable
fun TmdbEntityBrowseScreen(
    entityKind: TmdbEntityKind,
    entityId: Int,
    entityName: String,
    sourceType: String,
    onBack: () -> Unit,
    onOpenMeta: (MetaPreview) -> Unit,
    modifier: Modifier = Modifier,
    creditSource: CreditSource? = null,
    routeIsCurrent: () -> Boolean = { true },
) {
    var retry by remember { mutableStateOf(0) }
    val latestRouteIsCurrent by rememberUpdatedState(routeIsCurrent)
    val ownerAccess = rememberCreditPageOwner(listOf(entityKind, entityId, entityName, sourceType, creditSource), retry)
    val owner = ownerAccess.owner
    var uiState by remember(entityKind, entityId, entityName, sourceType, creditSource, owner?.key) {
        mutableStateOf<EntityBrowseUiState>(EntityBrowseUiState.Loading)
    }
    val watchedUiState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    val fullyWatchedSeriesKeys by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    val loadFailedMessage = stringResource(Res.string.details_browse_load_failed, entityName)

    LaunchedEffect(entityKind, entityId, entityName, sourceType, creditSource, owner?.key, retry) {
        val requestOwner = owner ?: return@LaunchedEffect
        if (!requestOwner.isCurrent()) return@LaunchedEffect
        uiState = EntityBrowseUiState.Loading
        var publicCatalogue: PublicEntityCatalogue? = null
        val data = resolveCreditPage(
            preferProvider = entityId > 0 && TmdbSettingsRepository.hasEffectiveApiCredential(),
            loadPreferred = {
                TmdbMetadataService.fetchEntityBrowse(
                    entityKind = entityKind, entityId = entityId, sourceType = sourceType, fallbackName = entityName,
                )
            },
            loadPublic = {
                if (creditSource == null && entityId <= 0) null
                else {
                    val kind = if (entityKind == TmdbEntityKind.COMPANY) CreditKind.COMPANY else CreditKind.NETWORK
                    val source = OpenMetadata.resolveCreditSource(
                        creditSource ?: CreditSource(), kind, entityId.takeIf { it > 0 }, entityName, requestOwner,
                    )
                    val canPage = source.wikiId != null && OpenMetadata.canLoadPublicEntityCredits(kind, requestOwner)
                    var credits = OpenMetadata.credits(
                        source, kind, requestOwner,
                        initialPage = if (canPage) PublicCreditPageRequest(300) else null,
                    )
                    if (canPage && requestOwner.isCurrent() && OpenMetadata.canLoadPublicEntityCredits(kind, requestOwner)) {
                        val info = credits.wikiPage
                        val windows = PublicCreditMedia.entries.associateWith { PublicEntityWindow.initial(info) }.toMutableMap()
                        val preferredMedia = if (sourceType.trim().equals("movie", ignoreCase = true)) {
                            listOf(PublicCreditMedia.MOVIE, PublicCreditMedia.SERIES)
                        } else listOf(PublicCreditMedia.SERIES, PublicCreditMedia.MOVIE)
                        val missing = preferredMedia.firstOrNull { media -> credits.titles.none { it.type == media.type } }
                        // One visible missing-bucket supplement only when the mixed
                        // provider page actually saturated. Never crawl all pages.
                        if (missing != null && info?.nextCursor != null && latestRouteIsCurrent()) {
                            val supplement = OpenMetadata.publicCreditPage(
                                source, kind, requestOwner, PublicCreditPageRequest(100, missing, info.nextCursor),
                                isCurrentRoute = { latestRouteIsCurrent() },
                            )
                            if (supplement != null && OpenMetadata.canLoadPublicEntityCredits(kind, requestOwner)) {
                                credits = mergeInitialPublicEntitySupplement(credits, supplement.credits)
                                windows[missing] = PublicEntityWindow.initial(PublicCreditPageInfo(supplement.nextCursor))
                            }
                        }
                        if (OpenMetadata.canLoadPublicEntityCredits(kind, requestOwner)) {
                            publicCatalogue = PublicEntityCatalogue(source, kind, windows)
                        }
                    }
                    val fallback = credits.company(source, entityName, entityKind)
                    val featured = publicCatalogue?.featuredData(fallback) ?: fallback
                    featured.takeIf {
                        creditSource != null || it.rails.any { rail -> rail.items.isNotEmpty() || rail.hasMore } ||
                            !it.header.description.isNullOrBlank() || !it.header.originCountry.isNullOrBlank()
                    }
                }
            },
            hasTitles = { it.rails.any { rail -> rail.items.isNotEmpty() } },
            mergePreferredHeader = ::mergePreferredEntityCreditHeader,
            ownerIsCurrent = requestOwner::isCurrent,
        )
        if (!requestOwner.isCurrent()) return@LaunchedEffect
        val nextState = if (data != null) {
            val pattern = com.nuvio.app.core.poster.CustomPosterUrlRepository.let { repo ->
                repo.ensureLoaded()
                repo.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.DETAILS)
            }
            EntityBrowseUiState.Success(data.withCustomPosterUrls(pattern), publicCatalogue.takeIf { data.header.id == 0 })
        } else {
            EntityBrowseUiState.Error(loadFailedMessage)
        }
        requestOwner.readIfCurrent { uiState = nextState }
    }

    val currentOwner = owner?.takeIf { it.isCurrent() }
    val visibleState = currentOwner?.readIfCurrent { uiState }
        ?: if (!ownerAccess.admitted) EntityBrowseUiState.Error(loadFailedMessage)
        else EntityBrowseUiState.Loading

    // Observe the existing settings while this route is visible; no new
    // metadata requests are introduced by the local expanded grid.
    val tmdbSettings by remember {
        TmdbSettingsRepository.ensureLoaded()
        TmdbSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val playerSettings by remember {
        PlayerSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val visibleData = (visibleState as? EntityBrowseUiState.Success)?.data
    val gridConsentObserved = visibleData?.let { data ->
        entityCreditGridConsent(
            data.header.kind, data.header.id,
            tmdbSettings.enabled, tmdbSettings.useProductions, tmdbSettings.useNetworks,
            playerSettings.privateViewingEnabled, TmdbSettingsRepository.hasEffectiveApiCredential(),
        )
    } == true

    fun consentNow(data: TmdbEntityBrowseData): Boolean {
        val settings = TmdbSettingsRepository.snapshot()
        return entityCreditGridConsent(
            data.header.kind, data.header.id, settings.enabled, settings.useProductions, settings.useNetworks,
            PlayerSettingsRepository.uiState.value.privateViewingEnabled, TmdbSettingsRepository.hasEffectiveApiCredential(),
        )
    }

    // Retire remote page windows immediately when consent changes; existing
    // local featured rails keep their prior presentation policy.
    LaunchedEffect(gridConsentObserved, currentOwner?.key) {
        if (!gridConsentObserved) {
            val current = uiState as? EntityBrowseUiState.Success ?: return@LaunchedEffect
            if (current.publicCatalogue != null) {
                uiState = current.copy(
                    data = current.data.copy(rails = current.data.rails.filter { it.items.isNotEmpty() }
                        .map { it.copy(hasMore = false) }),
                    publicCatalogue = null,
                )
            }
        }
    }

    suspend fun pageAction(
        rail: TmdbEntityRail,
        renderedWindow: PublicEntityWindow,
        action: PublicEntityPageAction,
        isCurrentSelection: () -> Boolean,
    ) {
        val requestOwner = owner ?: return
        val current = requestOwner.readIfCurrent { uiState as? EntityBrowseUiState.Success } ?: return
        val catalogue = current.publicCatalogue ?: return
        if (!isCurrentSelection() || catalogue.windows[rail.mediaType.publicCreditMedia()] !== renderedWindow ||
            rail.railType != TmdbEntityRailType.RECENT || current.data.rails.none { it === rail } ||
            !consentNow(current.data) || !OpenMetadata.canLoadPublicEntityCredits(catalogue.kind, requestOwner)
        ) return
        val admission = catalogue.begin(rail.mediaType.publicCreditMedia(), action) ?: return
        val admitted = requestOwner.readIfCurrent {
            if (uiState !== current || !isCurrentSelection() || !consentNow(current.data)) false else {
                uiState = current.copy(publicCatalogue = admission.catalogue)
                true
            }
        } == true
        if (!admitted) return
        val request = admission.request ?: return
        try {
            val page = OpenMetadata.publicCreditPage(
                catalogue.source, catalogue.kind, requestOwner, request.page,
                isCurrentRoute = {
                    isCurrentSelection() && (uiState as? EntityBrowseUiState.Success)?.publicCatalogue?.inFlight === request
                },
            )
            currentCoroutineContext().ensureActive()
            val decorated = page?.let { result ->
                val pattern = com.nuvio.app.core.poster.CustomPosterUrlRepository.let { repo ->
                    repo.ensureLoaded()
                    repo.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.DETAILS)
                }
                result.copy(credits = result.credits.copy(titles = result.credits.titles.withCustomPosterUrls(pattern)))
            }
            currentCoroutineContext().ensureActive()
            requestOwner.readIfCurrent {
                val latest = uiState as? EntityBrowseUiState.Success
                val paging = latest?.publicCatalogue
                if (latest != null && paging?.inFlight === request) {
                    val updated = if (isCurrentSelection() && consentNow(latest.data)) paging.finish(request, decorated)
                        else paging.cancel(request)
                    uiState = latest.copy(publicCatalogue = updated)
                }
            }
        } catch (error: CancellationException) {
            requestOwner.readIfCurrent {
                val latest = uiState as? EntityBrowseUiState.Success
                val paging = latest?.publicCatalogue
                if (latest != null && paging?.inFlight === request) {
                    uiState = latest.copy(publicCatalogue = paging.cancel(request))
                }
            }
            throw error
        } catch (_: Exception) {
            requestOwner.readIfCurrent {
                val latest = uiState as? EntityBrowseUiState.Success
                val paging = latest?.publicCatalogue
                if (latest != null && paging?.inFlight === request) {
                    val updated = if (isCurrentSelection() && consentNow(latest.data)) paging.finish(request, null)
                        else paging.cancel(request)
                    uiState = latest.copy(publicCatalogue = updated)
                }
            }
        }
    }

    EntityBrowseSurface(
        visibleState = visibleState,
        sourceType = sourceType,
        routeIdentity = listOf(entityKind, entityId, entityName, sourceType, creditSource),
        ownerKey = currentOwner?.key,
        ownerAdmitted = ownerAccess.admitted,
        watchedKeys = watchedUiState.watchedKeys,
        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
        gridConsentObserved = gridConsentObserved,
        ownerIsCurrent = { owner?.isCurrent() == true },
        routeIsCurrent = { latestRouteIsCurrent() },
        gridConsentIsCurrent = { data ->
            val settings = TmdbSettingsRepository.snapshot()
            entityCreditGridConsent(
                data.header.kind, data.header.id,
                settings.enabled, settings.useProductions, settings.useNetworks,
                PlayerSettingsRepository.uiState.value.privateViewingEnabled,
                TmdbSettingsRepository.hasEffectiveApiCredential(),
            )
        },
        onBack = onBack,
        onOpenMeta = onOpenMeta,
        onRetry = { retry++ },
        modifier = modifier,
        onPublicPageAction = ::pageAction,
    )
}

/** Presentation-only surface: the selected key is saveable, the rail itself never is. */
@Composable
internal fun EntityBrowseSurface(
    visibleState: EntityBrowseUiState,
    sourceType: String,
    routeIdentity: Any,
    ownerKey: Any?,
    ownerAdmitted: Boolean,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    gridConsentObserved: Boolean,
    ownerIsCurrent: () -> Boolean,
    gridConsentIsCurrent: (TmdbEntityBrowseData) -> Boolean,
    onBack: () -> Unit,
    onOpenMeta: (MetaPreview) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onGridActionBound: (((MetaPreview) -> Unit) -> Unit)? = null,
    onPublicPageAction: (suspend (TmdbEntityRail, PublicEntityWindow, PublicEntityPageAction, () -> Boolean) -> Unit)? = null,
    routeIsCurrent: () -> Boolean = { true },
    onShelfActionBound: (((MetaPreview) -> Unit) -> Unit)? = null,
    onViewAllActionBound: ((TmdbEntityRail, () -> Unit) -> Unit)? = null,
    onGridBackActionBound: ((() -> Unit) -> Unit)? = null,
) {
    // The complete local selection belongs to this exact route/owner subtree.
    // A replacement owner gets fresh state; same-owner configuration restore
    // uses the ordinary saveable key without storing the owner or any media list.
    key(routeIdentity, ownerKey) {
        var selectedRailKey by rememberSaveable { mutableStateOf<String?>(null) }
        val selectionSession = remember { mutableStateOf(Any(), referentialEqualityPolicy()) }
        fun selectRail(key: String?) {
            // Rotate synchronously, before any subsequent held action can see
            // a closed/reopened equal key in the same composition frame.
            if (selectedRailKey != key) {
                selectionSession.value = Any()
                selectedRailKey = key
            }
        }
        val renderedSession = selectionSession.value
        val routeForeground = routeIsCurrent()
        val visibleData = (visibleState as? EntityBrowseUiState.Success)?.data
        val publicCatalogue = (visibleState as? EntityBrowseUiState.Success)?.publicCatalogue
        val ownerCurrent = ownerIsCurrent()
        val gridAllowed = visibleData != null && gridConsentObserved && gridConsentIsCurrent(visibleData)
        val selectedRail = findAdmittedEntityCreditRail(visibleData, selectedRailKey, ownerCurrent, gridAllowed, publicCatalogue != null)

        // Preserve referential publication equality. Equal-looking replacement
        // data must not accidentally admit a queued click from the old rail.
        val latestData = remember { mutableStateOf<TmdbEntityBrowseData?>(null, referentialEqualityPolicy()) }
        latestData.value = visibleData
        val latestSurfaceState = remember { mutableStateOf<EntityBrowseUiState?>(null, referentialEqualityPolicy()) }
        latestSurfaceState.value = visibleState
        val latestCatalogue = remember { mutableStateOf<PublicEntityCatalogue?>(null, referentialEqualityPolicy()) }
        latestCatalogue.value = publicCatalogue
        val surfaceAlive = remember { mutableStateOf(true) }
        DisposableEffect(Unit) {
            onDispose {
                surfaceAlive.value = false
                latestData.value = null
                latestSurfaceState.value = null
                latestCatalogue.value = null
            }
        }
        val latestOwnerCheck by rememberUpdatedState(ownerIsCurrent)
        val latestRouteCheck by rememberUpdatedState(routeIsCurrent)
        // Do not collapse the saved grid merely because another destination
        // covers it. Only actions and queued requests require foreground authority.
        fun actionOwnerCurrent(): Boolean = latestOwnerCheck() && latestRouteCheck()
        val latestConsentCheck by rememberUpdatedState(gridConsentIsCurrent)
        val latestConsentObserved by rememberUpdatedState(gridConsentObserved)
        val latestOpenMeta by rememberUpdatedState(onOpenMeta)
        val latestPageAction by rememberUpdatedState(onPublicPageAction)
        val selectionEpoch = remember(renderedSession, ownerKey, routeIdentity, ownerCurrent, gridAllowed, routeForeground) { Any() }
        val latestEpoch = remember { mutableStateOf(selectionEpoch, referentialEqualityPolicy()) }
        latestEpoch.value = selectionEpoch
        fun currentActionEpoch(): Boolean =
            surfaceAlive.value && renderedSession === selectionSession.value &&
                latestEpoch.value === selectionEpoch && latestRouteCheck()

        LaunchedEffect(selectedRailKey, visibleData, ownerCurrent, ownerAdmitted, gridAllowed, renderedSession) {
            if (renderedSession === selectionSession.value && latestEpoch.value === selectionEpoch &&
                selectedRailKey != null &&
                ((!ownerCurrent && ownerAdmitted) || (visibleData != null && selectedRail == null))
            ) selectRail(null)
        }
        PlatformBackHandler(enabled = selectedRail != null && routeForeground) {
            if (currentActionEpoch()) selectRail(null)
        }

        fun consentNow(data: TmdbEntityBrowseData?): Boolean =
            surfaceAlive.value && data != null && latestConsentObserved && latestConsentCheck(data)

        Box(modifier = modifier.fillMaxSize()) {
            // Keep the page's ordinary vertical and shelf scroll state while the
            // local grid owns the viewport. The holder is retired with the owner.
            val railPageState = rememberSaveableStateHolder()
            if (selectedRail != null && visibleData != null) {
                val renderedKey = selectedRail.creditRailKey()
                key(renderedKey) {
                    val pageScope = rememberCoroutineScope()
                    val media = selectedRail.mediaType.publicCreditMedia()
                    val window = publicCatalogue?.windows?.get(media).takeIf { selectedRail.railType == TmdbEntityRailType.RECENT }
                    val pageLoading = publicCatalogue?.inFlight != null
                    // The application action is bound to this exact selected publication.
                    // Observing it does not hold a mutable/detached Compose click node.
                    val openGridItem: (MetaPreview) -> Unit = { requested ->
                        if (currentActionEpoch()) {
                            val current = latestData.value
                            val liveWindow = latestCatalogue.value?.windows?.get(media)
                            val admitted = if (window != null && liveWindow !== window) null
                            else if (window?.items != null) {
                                if (findAdmittedEntityCreditRail(
                                        current, selectedRailKey, actionOwnerCurrent(), consentNow(current), latestCatalogue.value != null,
                                    ) === selectedRail
                                ) admitPublicEntityWindowItem(liveWindow, window, requested)
                                else null
                            } else admitEntityCreditRailItem(
                                current, selectedRailKey, selectedRail, requested,
                                ownerCurrent = actionOwnerCurrent(),
                                consentCurrent = consentNow(current),
                                allowPublicPaging = latestCatalogue.value != null,
                            )
                            admitted?.let(latestOpenMeta)
                        }
                    }
                    if (onGridActionBound != null) SideEffect { onGridActionBound(openGridItem) }
                    val closeGrid: () -> Unit = {
                        if (currentActionEpoch() && selectedRailKey == renderedKey) selectRail(null)
                    }
                    if (onGridBackActionBound != null) SideEffect { onGridBackActionBound(closeGrid) }
                    CreditRailGrid(
                        title = entityRailTitle(selectedRail, visibleData.header.id == 0),
                        subtitle = visibleData.header.name,
                        items = window?.items ?: selectedRail.items,
                        watchedKeys = watchedKeys,
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                        onBack = closeGrid,
                        onOpenMeta = openGridItem,
                        pageIdentity = window?.let { Triple(it.items != null, it.currentAfter, it.history.size) },
                        pageCountOnly = window?.items != null,
                        emptyPageMessage = window?.let { stringResource(Res.string.credit_catalogue_empty_page) },
                        pageFooter = if (window != null && latestPageAction != null) {
                            {
                                PublicEntityPaginationFooter(window, pageLoading, selectedRail.items.isEmpty()) { action ->
                                    val current = latestData.value
                                    val live = latestCatalogue.value
                                    if (currentActionEpoch() && live?.inFlight == null &&
                                        live?.windows?.get(media) === window && findAdmittedEntityCreditRail(
                                            current, selectedRailKey, actionOwnerCurrent(), consentNow(current), latestCatalogue.value != null,
                                        ) === selectedRail
                                    ) pageScope.launch {
                                        val stillSelected = {
                                            currentActionEpoch() &&
                                                selectedRailKey == renderedKey && actionOwnerCurrent() &&
                                                consentNow(latestData.value)
                                        }
                                        latestPageAction?.invoke(selectedRail, window, action, stillSelected)
                                    }
                                }
                            }
                        } else null,
                    )
                }
            } else {
                railPageState.SaveableStateProvider("entity-rail-page") {
                    Crossfade(
                        targetState = visibleState,
                        label = "EntityBrowseCrossfade",
                    ) { state ->
                        when (state) {
                            is EntityBrowseUiState.Loading -> EntityBrowseSkeleton()
                            is EntityBrowseUiState.Error -> EntityBrowseError(
                                message = state.message,
                                onRetry = {
                                    if (currentActionEpoch() && selectedRailKey == null && latestSurfaceState.value === state) onRetry()
                                },
                            )
                            is EntityBrowseUiState.Success -> {
                                val openShelfItem: (MetaPreview) -> Unit = { preview ->
                                    val current = latestData.value
                                    if (currentActionEpoch() && actionOwnerCurrent() && selectedRailKey == null &&
                                        current != null && current === state.data &&
                                        current.rails.any { rail -> rail.items.any { it === preview } }
                                    ) latestOpenMeta(preview)
                                }
                                if (onShelfActionBound != null) SideEffect { onShelfActionBound(openShelfItem) }
                                EntityBrowseContent(
                                    data = state.data,
                                    sourceType = sourceType,
                                    watchedKeys = watchedKeys,
                                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                                    onOpenMeta = openShelfItem,
                                    publicPaging = publicCatalogue != null,
                                    onViewAllRail = if (gridAllowed && ownerCurrent && visibleData === state.data) {
                                        { renderedRail ->
                                            val current = latestData.value
                                            val requestedKey = renderedRail.creditRailKey()
                                            if (currentActionEpoch() && selectedRailKey == null && current === state.data &&
                                                findAdmittedEntityCreditRail(
                                                    current, requestedKey, actionOwnerCurrent(), consentNow(current), latestCatalogue.value != null,
                                                ) === renderedRail
                                            ) selectRail(requestedKey)
                                        }
                                    } else null,
                                    onViewAllActionBound = onViewAllActionBound,
                                )
                            }
                        }
                    }

                }

                if (!LocalUseNativeNavigation.current) {
                    IconButton(
                        onClick = { if (surfaceAlive.value) onBack() },
                        modifier = Modifier
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .padding(start = 4.dp, top = 4.dp)
                            .align(Alignment.TopStart),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(Res.string.action_back),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EntityCreditRailSection(
    data: TmdbEntityBrowseData,
    rail: TmdbEntityRail,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    headerPadding: Dp,
    publicPaging: Boolean,
    onOpenMeta: (MetaPreview) -> Unit,
    onViewAllRail: ((TmdbEntityRail) -> Unit)?,
    onViewAllActionBound: ((TmdbEntityRail, () -> Unit) -> Unit)?,
) {
    val open = onViewAllRail?.takeIf {
        findAdmittedEntityCreditRail(data, rail.creditRailKey(), true, true, publicPaging) === rail
    }?.let { action -> { action(rail) } }
    // Bind only the app-owned action actually supplied to the rendered button.
    // A Compose SemanticsActions.OnClick callback belongs to its attached node,
    // and is not a valid retained action across a screen replacement.
    if (open != null && onViewAllActionBound != null && (rail.items.isNotEmpty() || (data.header.id == 0 && rail.hasMore))) {
        SideEffect { onViewAllActionBound(rail, open) }
    }
    if (rail.items.isEmpty()) {
        // Only a genuinely unresolved typed continuation gets a contextual
        // entry point. Empty exhausted categories remain hidden.
        if (open != null && data.header.id == 0 && rail.hasMore) {
            TextButton(
                onClick = open,
                modifier = Modifier.padding(horizontal = headerPadding)
                    .testTag("public_entity_empty_browse:${rail.mediaType.name}"),
            ) {
                Text(stringResource(Res.string.credit_catalogue_browse_type, entityRailTitle(rail, true)))
            }
        }
        return
    }
    DetailPosterRailSection(
        title = entityRailTitle(rail, data.header.id == 0),
        items = rail.items,
        watchedKeys = watchedKeys,
        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
        headerHorizontalPadding = headerPadding,
        onViewAllClick = open,
        onPosterClick = onOpenMeta,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PublicEntityPaginationFooter(
    window: PublicEntityWindow,
    loading: Boolean,
    initialRailEmpty: Boolean,
    onAction: (PublicEntityPageAction) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(
            start = 16.dp, end = 16.dp, top = 8.dp, bottom = nuvioSafeBottomPadding(8.dp),
        ),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val status = when {
            loading -> stringResource(Res.string.credit_catalogue_loading)
            window.failed -> stringResource(Res.string.credit_catalogue_failed)
            window.exhausted -> stringResource(Res.string.credit_catalogue_end)
            window.initialUnknown -> stringResource(Res.string.credit_catalogue_partial)
            else -> null
        }
        status?.let {
            Text(
                text = it, modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (window.canFirst && (window.history.isNotEmpty() || window.historyTruncated)) TextButton(
                onClick = { onAction(PublicEntityPageAction.FIRST) }, enabled = !loading,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("public_entity_first"),
            ) { Text(stringResource(Res.string.credit_catalogue_first)) }
            if (window.canPrevious) TextButton(
                onClick = { onAction(PublicEntityPageAction.PREVIOUS) }, enabled = !loading,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("public_entity_previous"),
            ) { Text(stringResource(Res.string.credit_catalogue_previous)) }
            if (window.failed) Button(
                onClick = { onAction(PublicEntityPageAction.RETRY) }, enabled = !loading,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("public_entity_retry"),
            ) { Text(stringResource(Res.string.credit_catalogue_retry)) }
            else if (window.canNext) Button(
                onClick = { onAction(PublicEntityPageAction.NEXT) }, enabled = !loading,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("public_entity_next"),
            ) {
                Text(stringResource(
                    if (window.initialUnknown || window.items == null && initialRailEmpty) Res.string.credit_catalogue_browse else Res.string.credit_catalogue_next,
                ))
            }
        }
    }
}

@Composable
private fun EntityBrowseContent(
    data: TmdbEntityBrowseData,
    sourceType: String,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    onOpenMeta: (MetaPreview) -> Unit,
    publicPaging: Boolean,
    onViewAllRail: ((TmdbEntityRail) -> Unit)?,
    onViewAllActionBound: ((TmdbEntityRail, () -> Unit) -> Unit)?,
) {
    val backgroundUrl = remember(data.rails, sourceType) {
        val preferredMediaType = if (sourceType.trim().equals("movie", ignoreCase = true)) {
            TmdbEntityMediaType.MOVIE
        } else {
            TmdbEntityMediaType.TV
        }
        data.rails.firstOrNull { it.mediaType == preferredMediaType }
            ?.items?.firstOrNull()?.poster
            ?: data.rails.firstOrNull()?.items?.firstOrNull()?.poster
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (backgroundUrl != null) {
            AsyncImage(
                model = backgroundUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alpha = 0.10f,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to MaterialTheme.colorScheme.background.copy(alpha = 0.7f),
                        0.3f to MaterialTheme.colorScheme.background.copy(alpha = 0.95f),
                        1f to MaterialTheme.colorScheme.background,
                    ),
                ),
        )

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useWideLayout = maxWidth >= ENTITY_BROWSE_WIDE_LAYOUT_MIN_WIDTH
            if (useWideLayout) {
                WideEntityBrowseContent(
                    data = data,
                    watchedKeys = watchedKeys,
                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    onOpenMeta = onOpenMeta,
                    publicPaging = publicPaging,
                    onViewAllRail = onViewAllRail,
                    onViewAllActionBound = onViewAllActionBound,
                )
            } else if (data.rails.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(Res.string.catalog_empty_title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(top = 56.dp),
                ) {
                    EntityHeroSection(
                        header = data.header,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp),
                    )

                    data.rails.forEach { rail ->
                        EntityCreditRailSection(
                            data, rail, watchedKeys, fullyWatchedSeriesKeys, 20.dp, publicPaging, onOpenMeta, onViewAllRail,
                            onViewAllActionBound,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    Spacer(modifier = Modifier.height(32.dp))
                }
            }
        }
    }
}

@Composable
private fun WideEntityBrowseContent(
    data: TmdbEntityBrowseData,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    onOpenMeta: (MetaPreview) -> Unit,
    publicPaging: Boolean,
    onViewAllRail: ((TmdbEntityRail) -> Unit)?,
    onViewAllActionBound: ((TmdbEntityRail, () -> Unit) -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(top = 34.dp),
    ) {
        EntityIdentitySidebar(
            header = data.header,
            catalogueCount = data.rails.sumOf { it.items.size },
            modifier = Modifier
                .width(ENTITY_BROWSE_WIDE_SIDEBAR_WIDTH)
                .fillMaxHeight(),
        )
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.30f)),
        )

        if (data.rails.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(start = 40.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(Res.string.catalog_empty_title),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 40.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(34.dp),
            ) {
                data.rails.forEach { rail ->
                    EntityCreditRailSection(
                        data, rail, watchedKeys, fullyWatchedSeriesKeys, 0.dp, publicPaging, onOpenMeta, onViewAllRail,
                        onViewAllActionBound,
                    )
                }
            }
        }
    }
}

@Composable
private fun EntityIdentitySidebar(
    header: com.nuvio.app.features.tmdb.TmdbEntityHeader,
    catalogueCount: Int,
    modifier: Modifier = Modifier,
) {
    val accentColor = MaterialTheme.colorScheme.primary
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 40.dp, end = 36.dp, top = 40.dp, bottom = 42.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        Text(
            text = when (header.kind) {
                TmdbEntityKind.COMPANY -> stringResource(Res.string.details_browse_kind_company)
                TmdbEntityKind.NETWORK -> stringResource(Res.string.details_browse_kind_network)
            }.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.6.sp,
            ),
            color = accentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (!header.logo.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .width(184.dp)
                    .height(104.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White)
                    .padding(18.dp),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = header.logo,
                    contentDescription = header.name,
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Fit,
                )
            }
        } else {
            Box(
                modifier = Modifier.size(144.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(28.dp))
                        .background(accentColor.copy(alpha = 0.14f)),
                )
                Box(
                    modifier = Modifier
                        .size(120.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.40f),
                            shape = RoundedCornerShape(24.dp),
                        )
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = header.name.initials(),
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(
                text = header.name,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp,
                    lineHeight = 34.sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            val metaLine = listOfNotNull(
                header.secondaryLabel?.takeIf { it.isNotBlank() },
                header.originCountry?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (metaLine.isNotBlank()) {
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
            header.originCountry?.takeIf { it.isNotBlank() }?.let { country ->
                EntitySidebarFact(label = stringResource(Res.string.entity_browse_country), value = country)
            }
            header.secondaryLabel?.takeIf { it.isNotBlank() }?.let { label ->
                EntitySidebarFact(label = stringResource(Res.string.entity_browse_type), value = label)
            }
            if (catalogueCount > 0) {
                EntitySidebarFact(
                    label = stringResource(Res.string.entity_browse_catalogue),
                    value = pluralStringResource(Res.plurals.entity_browse_title_count, catalogueCount, catalogueCount),
                )
            }
        }

        header.description?.takeIf { it.isNotBlank() }?.let { description ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.30f)),
            )
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                EntitySidebarLabel(text = stringResource(Res.string.entity_browse_about))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 12,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun EntitySidebarFact(
    label: String,
    value: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        EntitySidebarLabel(text = label)
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EntitySidebarLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.0.sp,
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.70f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun entityRailTitle(rail: com.nuvio.app.features.tmdb.TmdbEntityRail, publicCredits: Boolean): String {
    val mediaLabel = when (rail.mediaType) {
        TmdbEntityMediaType.MOVIE -> stringResource(Res.string.media_movies)
        TmdbEntityMediaType.TV -> stringResource(Res.string.media_series)
    }
    if (publicCredits && rail.railType == TmdbEntityRailType.RECENT) return mediaLabel
    val railLabel = when (rail.railType) {
        TmdbEntityRailType.POPULAR -> stringResource(Res.string.details_browse_rail_popular)
        TmdbEntityRailType.TOP_RATED -> stringResource(Res.string.details_browse_rail_top_rated)
        TmdbEntityRailType.RECENT -> stringResource(Res.string.details_browse_rail_recent)
    }
    return stringResource(Res.string.details_browse_rail_title, mediaLabel, railLabel)
}

@Composable
private fun EntityHeroSection(
    header: com.nuvio.app.features.tmdb.TmdbEntityHeader,
    modifier: Modifier = Modifier,
) {
    val hasLogo = !header.logo.isNullOrBlank()

    Column(modifier = modifier.padding(horizontal = 20.dp)) {
        Text(
            text = when (header.kind) {
                TmdbEntityKind.COMPANY -> stringResource(Res.string.details_browse_kind_company)
                TmdbEntityKind.NETWORK -> stringResource(Res.string.details_browse_kind_network)
            },
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.4.sp,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (hasLogo) {
            Box(
                modifier = Modifier
                    .height(60.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = header.logo,
                    contentDescription = header.name,
                    modifier = Modifier.height(44.dp),
                    contentScale = ContentScale.Fit,
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
        }

        Text(
            text = header.name,
            style = MaterialTheme.typography.headlineLarge.copy(
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        val metaLine = listOfNotNull(
            header.originCountry?.takeIf { it.isNotBlank() },
            header.secondaryLabel?.takeIf { it.isNotBlank() },
        ).joinToString(" • ")
        if (metaLine.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = metaLine,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        header.description?.takeIf { it.isNotBlank() }?.let { description ->
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EntityBrowseSkeleton() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(top = 56.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp)) {
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .height(14.dp)
                    .skeleton(RoundedCornerShape(4.dp)),
            )
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .width(200.dp)
                    .height(28.dp)
                    .skeleton(RoundedCornerShape(6.dp)),
            )
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .width(140.dp)
                    .height(14.dp)
                    .skeleton(RoundedCornerShape(4.dp)),
            )
        }

        Spacer(modifier = Modifier.height(28.dp))

        repeat(3) {
            HomeSkeletonRow(
                modifier = Modifier.padding(bottom = 20.dp),
                horizontalPadding = 20.dp,
            )
        }
    }
}

@Composable
private fun EntityBrowseError(
    message: String,
    onRetry: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) {
                Text(stringResource(Res.string.action_retry))
            }
        }
    }
}

private fun String.initials(): String {
    val parts = trim()
        .split(" ")
        .filter { it.isNotBlank() }
    return parts
        .take(2)
        .mapNotNull { it.firstOrNull()?.uppercase() }
        .joinToString("")
        .ifBlank { firstOrNull()?.uppercase() ?: "?" }
}
