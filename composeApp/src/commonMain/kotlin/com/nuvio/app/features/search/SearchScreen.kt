package com.nuvio.app.features.search

import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import com.nuvio.app.features.voice.VoiceSearchCoordinator
import com.nuvio.app.features.settings.VoiceSearchSettingsRepository
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.mutableIntStateOf
import com.nuvio.app.core.ui.NuvioIconActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioNativeLiquidGlassSearchField
import com.nuvio.app.core.ui.isNativeLiquidGlassControlsAvailable
import com.nuvio.app.core.ui.shouldDrawNuvioInputFieldOutline
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioNetworkOfflineCard
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.DuplicateSafeLazyKeysCache
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.features.details.metadataOwnershipChanges
import com.nuvio.app.features.details.captureMetadataAccessOwner
import com.nuvio.app.core.ui.glass.LiquidGlassSettings
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LocalLiquidGlassBackdrop
import com.nuvio.app.core.ui.glass.isLiquidGlassBackdropReady
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfacePreferenceEnabled
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfaceEffectivelyEnabled
import com.nuvio.app.core.ui.glass.liquidGlassForSurface
import com.nuvio.app.core.ui.glass.LiquidGlassTextContrastScope
import com.nuvio.app.core.ui.glass.liquidGlassShape
import com.nuvio.app.core.ui.glass.liquidGlassIconTint
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.voiceSearchProviderKey
import com.nuvio.app.withCatalogDetailsProviderKey
import com.nuvio.app.features.addons.firstEnabledManifestError
import com.nuvio.app.features.addons.hasPendingEnabledManifests
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.buildAddonCatalogRefreshSignature
import com.nuvio.app.features.home.components.HomeCatalogRowSection
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import com.nuvio.app.features.home.components.homeSectionHorizontalPaddingForWidth
import com.nuvio.app.features.home.components.HomeSkeletonRow
import com.nuvio.app.features.home.components.rememberPosterGridColumnCount
import com.nuvio.app.features.servers.ServerRepository
import com.nuvio.app.features.watched.WatchedRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_retry
import nuvio.composeapp.generated.resources.compose_nav_search
import nuvio.composeapp.generated.resources.home_empty_no_sources_title
import nuvio.composeapp.generated.resources.media_movie
import nuvio.composeapp.generated.resources.media_series
import nuvio.composeapp.generated.resources.search_empty_no_sources_message
import nuvio.composeapp.generated.resources.compose_search_clear
import nuvio.composeapp.generated.resources.compose_search_discover_title
import nuvio.composeapp.generated.resources.compose_search_empty_failed_message
import nuvio.composeapp.generated.resources.compose_search_empty_failed_title
import nuvio.composeapp.generated.resources.compose_search_empty_no_results_message
import nuvio.composeapp.generated.resources.compose_search_empty_no_results_title
import nuvio.composeapp.generated.resources.compose_search_empty_no_search_catalogs_message
import nuvio.composeapp.generated.resources.compose_search_empty_no_search_catalogs_title
import nuvio.composeapp.generated.resources.compose_search_placeholder
import nuvio.composeapp.generated.resources.compose_search_recent_searches
import nuvio.composeapp.generated.resources.compose_search_remove_recent_search
import nuvio.composeapp.generated.resources.voice_search_launch
import org.jetbrains.compose.resources.stringResource

private const val SEARCH_SKELETON_CONTENT_TYPE = "search_skeleton"
private const val SEARCH_EMPTY_CONTENT_TYPE = "search_empty"
private const val SEARCH_CATALOG_SECTION_CONTENT_TYPE = "search_catalog_section"

private val OrdinarySearchTextSaver = Saver<String, String>(
    save = { saveableSearchText(it) },
    restore = { saveableSearchText(it) },
)
private val OrdinaryRequestedSearchSaver = Saver<String?, String>(
    save = { it?.let(::saveableSearchText).orEmpty() },
    restore = { saveableSearchText(it).takeIf(String::isNotBlank) },
)

@Composable
fun SearchScreen(
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    onPosterClick: ((MetaPreview) -> Unit)? = null,
    onPosterLongClick: ((MetaPreview) -> Unit)? = null,
    searchFocusRequestCount: Int = 0,
    scrollToTopRequests: Flow<Unit> = emptyFlow(),
) {
    val focusRequester = remember { FocusRequester() }
    val searchGlassEnabled = LiquidGlassSettings.enabled &&
        isLiquidGlassSurfacePreferenceEnabled(LiquidGlassSurface.SEARCH)
    val nativeSearchEnabled = isNativeLiquidGlassControlsAvailable() &&
        isLiquidGlassSurfaceEffectivelyEnabled(LiquidGlassSurface.SEARCH, platformSupported = true)
    val searchBackdrop = if (searchGlassEnabled && !nativeSearchEnabled && isLiquidGlassAvailable()) {
        rememberNuvioBackdrop()
    } else {
        null
    }
    var searchHeaderHeight by remember { mutableStateOf(152.dp) }
    val density = LocalDensity.current
    var isSearchFocused by remember { mutableStateOf(false) }
    var isSearchVisible by rememberSaveable { mutableStateOf(false) }
    var searchFocusRequest by remember { mutableIntStateOf(0) }

    ScreenActivityEffect(listState) { screenActive ->
        if (!screenActive) {
            isSearchFocused = false
            listState.stopScroll()
        }
    }

    SearchFocusRequestEffect(searchFocusRequestCount) {
        isSearchVisible = true
        searchFocusRequest++
    }

    LaunchedEffect(Unit) {
        AddonRepository.initialize()
        WatchedRepository.ensureLoaded()
        SearchHistoryRepository.ensureLoaded()
    }

    val addonsUiState by AddonRepository.uiState.collectAsStateWithLifecycle()
    val uiState by SearchRepository.uiState.collectAsStateWithLifecycle()
    val searchSectionKeyCache = remember {
        DuplicateSafeLazyKeysCache<HomeCatalogSection> { section -> section.key }
    }
    val keyedSearchSections = searchSectionKeyCache.getOrCreate(uiState.sections)
    val discoverUiState by SearchRepository.discoverUiState.collectAsStateWithLifecycle()
    val homeCatalogSettingsUiState by remember {
        HomeCatalogSettingsRepository.snapshot()
        HomeCatalogSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val recentSearches by SearchHistoryRepository.uiState.collectAsStateWithLifecycle()
    val watchedUiState by WatchedRepository.uiState.collectAsStateWithLifecycle()
    val fullyWatchedSeriesKeys by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    val networkStatusUiState by NetworkStatusRepository.uiState.collectAsStateWithLifecycle()
    val serverRevisionFlow = remember {
        serverConfigurationRevisionFlow(ServerRepository.uiState)
    }
    val serverConfigurationRevision by serverRevisionFlow.collectAsStateWithLifecycle(
        initialValue = ServerRepository.uiState.value.revision,
    )
    var query by rememberSaveable(stateSaver = OrdinarySearchTextSaver) { mutableStateOf("") }
    val inputPlan = remember(query, onPosterClick != null) { planSearchInput(query, onPosterClick != null) }
    val recentCatalogSession = remember { RecentCatalogSearchSession() }
    var recentCatalogResult by remember { mutableStateOf<RecentCatalogMatchResult?>(null) }
    var recentCatalogOwnerGeneration by remember { mutableIntStateOf(0) }
    val screenActive = LocalScreenActive.current
    val currentScreenActive by rememberUpdatedState(screenActive)
    val currentRecentPosterClick by rememberUpdatedState(onPosterClick)
    val typedLinkOwner = remember(inputPlan.mediaLink, recentCatalogOwnerGeneration, screenActive) {
        inputPlan.mediaLink?.takeIf { screenActive }?.let { captureMetadataAccessOwner() }
    }
    DisposableEffect(recentCatalogSession) {
        onDispose { recentCatalogSession.clear() }
    }
    ScreenActivityEffect(recentCatalogSession) { active ->
        if (!active) {
            recentCatalogSession.clear()
            recentCatalogResult = null
            return@ScreenActivityEffect
        }
        merge(metadataOwnershipChanges(), HomeRepository.recentCatalogSourceChanges()).collect {
            recentCatalogSession.clear()
            recentCatalogResult = null
            recentCatalogOwnerGeneration++
        }
    }
    val debounce = remember { SearchDebounce() }
    val focusManager = LocalFocusManager.current
    val editQuery: (String) -> Unit = { value ->
        debounce.edited()
        query = value
    }
    val submitQuery: () -> Unit = {
        debounce.submit(query)
        focusManager.clearFocus()
        isSearchFocused = false
    }
    var lastRequestedQuery by rememberSaveable(stateSaver = OrdinaryRequestedSearchSaver) { mutableStateOf<String?>(null) }
    var observedOfflineState by remember { mutableStateOf(false) }
    val discoverInFocus by remember(query, listState) {
        derivedStateOf {
            query.isBlank() && listState.firstVisibleItemIndex > 0
        }
    }

    ScreenActivityEffect(scrollToTopRequests) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        scrollToTopRequests.collect {
            listState.animateScrollToItem(0)
        }
    }

    val addonRefreshKey = remember(addonsUiState.addons) {
        buildAddonCatalogRefreshSignature(addonsUiState.addons)
    }
    val addonManifestsLoading = addonsUiState.addons.hasPendingEnabledManifests()

    ScreenActivityEffect(
        query,
        addonRefreshKey,
        homeCatalogSettingsUiState.hideUnreleasedContent,
        recentCatalogOwnerGeneration,
        homeCatalogSettingsUiState.items,
        onPosterClick != null,
    ) { active ->
        recentCatalogResult = null
        if (!active || onPosterClick == null || inputPlan.providerQuery == null) {
            recentCatalogSession.clear()
            return@ScreenActivityEffect
        }
        recentCatalogResult = recentCatalogSession.find(query, homeCatalogSettingsUiState.hideUnreleasedContent)
    }

    ScreenActivityEffect(
        addonRefreshKey,
        homeCatalogSettingsUiState.hideUnreleasedContent,
        serverConfigurationRevision,
    ) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        SearchRepository.refreshDiscover(addonsUiState.addons)
    }

    ScreenActivityEffect(
        inputPlan,
        addonRefreshKey,
        homeCatalogSettingsUiState.hideUnreleasedContent,
        serverConfigurationRevision,
    ) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        val normalizedQuery = inputPlan.providerQuery
        if (normalizedQuery == null) {
            // Recognized and rejected URI-like pastes never become provider text.
            lastRequestedQuery = null
            SearchRepository.clear()
        } else {
            SearchRepository.cancelPendingSearch()
            debounce.awaitQuery(normalizedQuery)
            if (!currentScreenActive ||
                planSearchInput(query, currentRecentPosterClick != null).providerQuery != normalizedQuery
            ) return@ScreenActivityEffect
            lastRequestedQuery = normalizedQuery
            SearchRepository.search(
                query = normalizedQuery,
                addons = addonsUiState.addons,
            )
        }
    }

    ScreenActivityEffect(listState, query, discoverUiState.canLoadMore, discoverUiState.isLoading) { screenActive ->
        if (!screenActive || query.isNotBlank()) return@ScreenActivityEffect

        snapshotFlow { listState.layoutInfo }
            .map { layoutInfo ->
                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                lastVisible >= layoutInfo.totalItemsCount - 4
            }
            .distinctUntilChanged()
            .filter { it && discoverUiState.canLoadMore && !discoverUiState.isLoading }
            .collect {
                SearchRepository.loadMoreDiscover()
            }
    }

    ScreenActivityEffect(inputPlan, lastRequestedQuery, uiState.isLoading, uiState.sections) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        val normalizedQuery = inputPlan.providerQuery ?: return@ScreenActivityEffect
        if (planSearchInput(query, currentRecentPosterClick != null).providerQuery != normalizedQuery) return@ScreenActivityEffect
        if (lastRequestedQuery != normalizedQuery) return@ScreenActivityEffect
        if (uiState.isLoading || uiState.sections.isEmpty()) return@ScreenActivityEffect
        SearchHistoryRepository.recordSearch(normalizedQuery)
    }

    ScreenActivityEffect(networkStatusUiState.condition, inputPlan, addonRefreshKey) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        when (networkStatusUiState.condition) {
            NetworkCondition.NoInternet,
            NetworkCondition.ServersUnreachable,
            -> {
                observedOfflineState = true
            }

            NetworkCondition.Online -> {
                if (!observedOfflineState) return@ScreenActivityEffect
                observedOfflineState = false

                val currentPlan = planSearchInput(query, currentRecentPosterClick != null)
                if (currentPlan.isBlank) {
                    SearchRepository.refreshDiscoverAfterReconnect(addonsUiState.addons)
                } else currentPlan.providerQuery?.let { normalizedQuery ->
                    SearchRepository.search(
                        query = normalizedQuery,
                        addons = addonsUiState.addons,
                        forceRefresh = true,
                    )
                }
            }

            NetworkCondition.Unknown,
            NetworkCondition.Checking,
            -> Unit
        }
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
    ) {
        val discoverColumns = rememberPosterGridColumnCount(maxWidth)
        val homeSectionPadding = remember(maxWidth) {
            homeSectionHorizontalPaddingForWidth(maxWidth.value)
        }
        val searchShown = isSearchVisible || query.isNotBlank()
        val headerTitle = if (searchShown) {
            stringResource(Res.string.compose_nav_search)
        } else {
            stringResource(Res.string.compose_search_discover_title)
        }

        Box(modifier = Modifier.fillMaxSize()) {
            // Capture only the scrolling layer; the glass overlay must not sample itself.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(searchBackdrop?.let { Modifier.nuvioBackdropSource(it) } ?: Modifier),
            ) {
                NuvioScreen(
                    horizontalPadding = 0.dp,
                    topPadding = searchHeaderHeight,
                    listState = listState,
                    autoHidesNativeTabBar = true,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (query.isBlank()) {
                        if (isSearchFocused && recentSearches.isNotEmpty()) {
                            item(key = "recent_searches", contentType = "search_recent_searches") {
                                SearchRecentSection(
                                    recentSearches = recentSearches,
                                    onSearchPress = { recentQuery ->
                                        query = recentQuery
                                        submitQuery()
                                    },
                                    onRemoveSearch = SearchHistoryRepository::removeSearch,
                                )
                            }
                        }
                        val discoverCatalogProviderKey = discoverUiState.selectedCatalog
                            ?.takeIf { it.server == null }
                            ?.manifestUrl
                            ?.takeIf(String::isNotBlank)
                            ?.let(::voiceSearchProviderKey)
                        discoverContent(
                            state = discoverUiState,
                            isSourceLoading = addonManifestsLoading,
                            columns = discoverColumns,
                            networkCondition = networkStatusUiState.condition,
                            onTypeSelected = SearchRepository::selectDiscoverType,
                            onCatalogSelected = SearchRepository::selectDiscoverCatalog,
                            onGenreSelected = SearchRepository::selectDiscoverGenre,
                            onRetry = {
                                NetworkStatusRepository.requestRefresh(force = true)
                                if (discoverUiState.canRetryPagination) {
                                    SearchRepository.retryDiscoverPage(
                                        catalogKey = discoverUiState.selectedCatalogKey,
                                        genre = discoverUiState.selectedGenre,
                                        skip = discoverUiState.nextSkip,
                                    )
                                } else if (addonsUiState.addons.firstEnabledManifestError() != null) {
                                    AddonRepository.refreshAll()
                                } else {
                                    SearchRepository.refreshDiscover(
                                        addons = addonsUiState.addons,
                                        forceRefresh = true,
                                    )
                                }
                            },
                            watchedKeys = watchedUiState.watchedKeys,
                            fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                            onPosterClick = onPosterClick?.let { click ->
                                { item: MetaPreview ->
                                    click(item.withCatalogDetailsProviderKey(
                                        discoverCatalogProviderKey,
                                        overwriteExisting = true,
                                    ))
                                }
                            },
                            onPosterLongClick = onPosterLongClick?.let { longClick ->
                                { item: MetaPreview ->
                                    longClick(item.withCatalogDetailsProviderKey(
                                        discoverCatalogProviderKey,
                                        overwriteExisting = true,
                                    ))
                                }
                            },
                        )
                    } else if (inputPlan.mediaLink != null) {
                        val link = inputPlan.mediaLink
                        val admittedOwner = typedLinkOwner?.takeIf { it.isCurrent() }
                        item(key = "typed_media_link", contentType = "search_media_link") {
                            if (admittedOwner == null) {
                                SearchMediaLinkHint(SearchMediaLinkBlock.OpenUnavailable)
                            } else {
                                val title = stringResource(if (link.type == "movie") Res.string.media_movie else Res.string.media_series)
                                SearchMediaLinkAction(
                                    link = link,
                                    onOpen = { requested ->
                                        if (currentScreenActive) currentRecentPosterClick?.let { click ->
                                            requested.openPreviewIfCurrent(query, title) {
                                                currentScreenActive && admittedOwner.isCurrent()
                                            }?.let { preview ->
                                                focusManager.clearFocus()
                                                isSearchFocused = false
                                                click(preview)
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    } else if (inputPlan.linkBlock != null) {
                        val block = inputPlan.linkBlock
                        item(key = "typed_media_link_hint", contentType = "search_media_link_hint") {
                            SearchMediaLinkHint(block)
                        }
                    } else {
                        val normalizedQuery = query.trim()
                        val isWaitingForSearch = normalizedQuery.isNotBlank() && lastRequestedQuery != normalizedQuery
                        val localResult = recentCatalogResult?.takeIf {
                            screenActive && onPosterClick != null &&
                                it.isCurrent(query, homeCatalogSettingsUiState.hideUnreleasedContent)
                        }
                        val localMatches = localResult?.items.orEmpty().let { matches ->
                            if (!isWaitingForSearch && SearchRepository.isCurrentSearchResult(
                                    query, homeCatalogSettingsUiState.hideUnreleasedContent, uiState,
                                )
                            ) filterRecentCatalogMatchesAlreadyRemote(matches, uiState.sections)
                            else matches
                        }.let(::compactRecentCatalogSuggestions)
                        if (localResult != null && localMatches.isNotEmpty()) {
                            item(key = "recent_catalog_matches", contentType = "search_recent_catalog_matches") {
                                RecentCatalogMatchesSection(
                                    matches = localMatches,
                                    onOpen = { match ->
                                        if (currentScreenActive) currentRecentPosterClick?.let { click ->
                                            localResult.openIfCurrent(
                                                match,
                                                query,
                                                HomeCatalogSettingsRepository.uiState.value.hideUnreleasedContent,
                                                click,
                                            )
                                        }
                                    },
                                )
                            }
                            item(key = "provider_search_heading", contentType = "search_provider_heading") {
                                SearchProviderResultsHeading()
                            }
                        }
                        when {
                            isWaitingForSearch -> {
                                items(2, key = { "search-waiting-skeleton:$it" }, contentType = { SEARCH_SKELETON_CONTENT_TYPE }) {
                                    HomeSkeletonRow(
                                        modifier = Modifier.padding(horizontal = homeSectionPadding),
                                    )
                                }
                            }
    
                            (uiState.isLoading || addonManifestsLoading) && uiState.sections.isEmpty() -> {
                                items(2, key = { "search-loading-skeleton:$it" }, contentType = { SEARCH_SKELETON_CONTENT_TYPE }) {
                                    HomeSkeletonRow(
                                        modifier = Modifier.padding(horizontal = homeSectionPadding),
                                    )
                                }
                            }
    
                            uiState.sections.isEmpty() -> {
                                item(key = "search-empty-state", contentType = SEARCH_EMPTY_CONTENT_TYPE) {
                                    SearchEmptyStateCard(
                                        reason = uiState.emptyStateReason,
                                        errorMessage = uiState.errorMessage,
                                        networkCondition = networkStatusUiState.condition,
                                        onRetry = {
                                            if (normalizedQuery.isNotBlank() && currentScreenActive &&
                                                planSearchInput(query, currentRecentPosterClick != null).providerQuery == normalizedQuery
                                            ) {
                                                NetworkStatusRepository.requestRefresh(force = true)
                                                if (addonsUiState.addons.firstEnabledManifestError() != null) {
                                                    AddonRepository.refreshAll()
                                                } else {
                                                    SearchRepository.search(
                                                        query = normalizedQuery,
                                                        addons = addonsUiState.addons,
                                                        forceRefresh = true,
                                                    )
                                                }
                                            }
                                        },
                                        modifier = Modifier.padding(horizontal = homeSectionPadding),
                                    )
                                }
                            }
    
                            else -> {
                                items(
                                    items = keyedSearchSections,
                                    key = { section -> section.lazyKey },
                                    contentType = { SEARCH_CATALOG_SECTION_CONTENT_TYPE },
                                ) { keyedSection ->
                                    val section = keyedSection.value
                                    HomeCatalogRowSection(
                                        section = section,
                                        modifier = Modifier.padding(bottom = 12.dp),
                                        watchedKeys = watchedUiState.watchedKeys,
                                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                                        onPosterClick = onPosterClick,
                                        onPosterLongClick = onPosterLongClick,
                                    )
                                }
                                if (uiState.isLoading) {
                                    item(key = "search_loading_more", contentType = SEARCH_SKELETON_CONTENT_TYPE) {
                                        HomeSkeletonRow(
                                            modifier = Modifier.padding(horizontal = homeSectionPadding),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (searchGlassEnabled) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(searchHeaderHeight)
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.62f),
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.34f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
            }

            CompositionLocalProvider(LocalLiquidGlassBackdrop provides searchBackdrop) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { size ->
                            val measuredHeight = with(density) { size.height.toDp() }
                            if (measuredHeight != searchHeaderHeight) {
                                searchHeaderHeight = measuredHeight
                            }
                        }
                        .zIndex(1f)
                        .then(
                            if (searchGlassEnabled) Modifier
                            else Modifier.background(MaterialTheme.colorScheme.background),
                        ),
                ) {
                    NuvioScreenHeader(
                        title = headerTitle,
                        modifier = Modifier.fillMaxWidth(),
                        contentHorizontalPadding = 16.dp,
                        actions = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                NuvioIconActionButton(
                                    icon = Icons.Rounded.Mic,
                                    contentDescription = stringResource(Res.string.voice_search_launch),
                                    onClick = {
                                        // Tapping the dedicated mic is an explicit user request
                                        // to enable this profile's on-device voice-search feature.
                                        // Connected-source search remains a separate opt-in.
                                        VoiceSearchSettingsRepository.setEnabled(true)
                                        VoiceSearchCoordinator.start()
                                    },
                                )
                                NuvioIconActionButton(
                                    icon = if (searchShown) Icons.Rounded.Close else Icons.Rounded.Search,
                                    contentDescription = stringResource(Res.string.compose_nav_search),
                                    onClick = {
                                        if (searchShown) {
                                            focusManager.clearFocus()
                                            editQuery("")
                                            isSearchFocused = false
                                            isSearchVisible = false
                                        } else {
                                            isSearchVisible = true
                                            searchFocusRequest++
                                        }
                                    },
                                )
                            }
                        },
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    AnimatedVisibility(
                        visible = searchShown,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Column {
                            LaunchedEffect(searchFocusRequest) {
                                if (searchFocusRequest > 0 && !nativeSearchEnabled) {
                                    runCatching { focusRequester.requestFocus() }
                                }
                            }
                            Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                val defaultSearchFieldShape = RoundedCornerShape(18.dp)
                                val searchFieldShape = if (searchGlassEnabled) {
                                    liquidGlassShape(LiquidGlassSurface.SEARCH, defaultSearchFieldShape)
                                } else {
                                    defaultSearchFieldShape
                                }
                                val leadingContent: @Composable () -> Unit = {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                        tint = if (searchGlassEnabled) {
                                            liquidGlassIconTint(
                                                LiquidGlassSurface.SEARCH,
                                                MaterialTheme.nuvio.colors.textMuted,
                                            )
                                        } else {
                                            MaterialTheme.nuvio.colors.textMuted
                                        },
                                    )
                                }
                                val trailingContent: (@Composable () -> Unit)? = if (query.isNotBlank()) {
                                    {
                                        IconButton(onClick = { editQuery("") }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = stringResource(Res.string.compose_search_clear),
                                                tint = if (searchGlassEnabled) {
                                                    liquidGlassIconTint(
                                                        LiquidGlassSurface.SEARCH,
                                                        MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            )
                                        }
                                    }
                                } else {
                                    null
                                }

                                if (nativeSearchEnabled) {
                                    NuvioNativeLiquidGlassSearchField(
                                        value = query,
                                        placeholder = stringResource(Res.string.compose_search_placeholder),
                                        accessibilityLabel = stringResource(Res.string.compose_nav_search),
                                        focusRequestCount = searchFocusRequest,
                                        shouldBeFocused = isSearchFocused,
                                        onValueChange = editQuery,
                                        onSearch = submitQuery,
                                        onFocusChanged = { isSearchFocused = it },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                } else if (searchGlassEnabled) {
                                    LiquidGlassTextContrastScope(enabled = true) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .liquidGlassForSurface(
                                                    surface = LiquidGlassSurface.SEARCH,
                                                    shape = searchFieldShape,
                                                    tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.22f),
                                                    fallback = MaterialTheme.nuvio.colors.surfaceCard,
                                                    blurRadius = 12.dp,
                                                    refractionHeight = 6.dp,
                                                    refractionAmount = 9.dp,
                                                ),
                                        ) {
                                            NuvioInputField(
                                                onSearch = submitQuery,
                                                value = query,
                                                onValueChange = editQuery,
                                                placeholder = stringResource(Res.string.compose_search_placeholder),
                                                textDirection = TextDirection.Content,
                                                modifier = Modifier
                                                    .focusRequester(focusRequester)
                                                    .onFocusChanged { isSearchFocused = it.isFocused },
                                                leadingContent = leadingContent,
                                                trailingContent = trailingContent,
                                                containerColor = Color.Transparent,
                                                shape = searchFieldShape,
                                                showOutline = shouldDrawNuvioInputFieldOutline(
                                                    glassSurfaceEnabled = searchGlassEnabled,
                                                    glassRimCanRender = isLiquidGlassBackdropReady(searchBackdrop),
                                                ),
                                            )
                                        }
                                    }
                                } else {
                                    NuvioInputField(
                                        onSearch = submitQuery,
                                        value = query,
                                        onValueChange = editQuery,
                                        placeholder = stringResource(Res.string.compose_search_placeholder),
                                        textDirection = TextDirection.Content,
                                        shape = RoundedCornerShape(NuvioTokens.Radius.xl),
                                        modifier = Modifier
                                            .focusRequester(focusRequester)
                                            .onFocusChanged { isSearchFocused = it.isFocused },
                                        leadingContent = leadingContent,
                                        trailingContent = trailingContent,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                        }
                    }
                    if (query.isBlank()) {
                        DiscoverFilterRow(
                            state = discoverUiState,
                            glassSurface = LiquidGlassSurface.SEARCH,
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .padding(top = 8.dp, bottom = 14.dp),
                            onTypeSelected = SearchRepository::selectDiscoverType,
                            onCatalogSelected = SearchRepository::selectDiscoverCatalog,
                            onGenreSelected = SearchRepository::selectDiscoverGenre,
                        )
                    }
                }
            }
        }
    }

}

@Composable
private fun SearchEmptyStateCard(
    reason: SearchEmptyStateReason?,
    errorMessage: String?,
    networkCondition: NetworkCondition,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (
        reason == SearchEmptyStateReason.RequestFailed &&
        (networkCondition == NetworkCondition.NoInternet || networkCondition == NetworkCondition.ServersUnreachable)
    ) {
        NuvioNetworkOfflineCard(
            condition = networkCondition,
            modifier = modifier,
            onRetry = onRetry,
        )
        return
    }

    val title: String
    val message: String

    when (reason) {
        SearchEmptyStateReason.NoActiveAddons -> {
            title = stringResource(Res.string.home_empty_no_sources_title)
            message = stringResource(Res.string.search_empty_no_sources_message)
        }

        SearchEmptyStateReason.NoSearchCatalogs -> {
            title = stringResource(Res.string.compose_search_empty_no_search_catalogs_title)
            message = stringResource(Res.string.compose_search_empty_no_search_catalogs_message)
        }

        SearchEmptyStateReason.RequestFailed -> {
            title = stringResource(Res.string.compose_search_empty_failed_title)
            message = errorMessage ?: stringResource(Res.string.compose_search_empty_failed_message)
        }

        SearchEmptyStateReason.NoResults, null -> {
            title = stringResource(Res.string.compose_search_empty_no_results_title)
            message = stringResource(Res.string.compose_search_empty_no_results_message)
        }
    }

    HomeEmptyStateCard(
        modifier = modifier,
        title = title,
        message = message,
        actionLabel = if (reason == SearchEmptyStateReason.RequestFailed) {
            stringResource(Res.string.action_retry)
        } else {
            null
        },
        onActionClick = if (reason == SearchEmptyStateReason.RequestFailed) onRetry else null,
    )
}

@Composable
private fun SearchRecentSection(
    recentSearches: List<String>,
    onSearchPress: (String) -> Unit,
    onRemoveSearch: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = stringResource(Res.string.compose_search_recent_searches),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(modifier = Modifier.height(4.dp))
        recentSearches.forEach { recentQuery ->
            SearchRecentRow(
                query = recentQuery,
                onSearchPress = { onSearchPress(recentQuery) },
                onRemovePress = { onRemoveSearch(recentQuery) },
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
internal fun SearchRecentRow(
    query: String,
    onSearchPress: () -> Unit,
    onRemovePress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onSearchPress)
            .padding(vertical = 2.dp)
            .background(
                color = MaterialTheme.colorScheme.background,
                shape = RoundedCornerShape(16.dp),
            )
            .padding(start = 2.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = query,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = onRemovePress) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(Res.string.compose_search_remove_recent_search),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
