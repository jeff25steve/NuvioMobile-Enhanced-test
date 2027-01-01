package com.nuvio.app.features.library

import com.nuvio.app.features.cloud.CloudMetadataRepository
import com.nuvio.app.features.cloud.CloudLibraryViewSettings
import com.nuvio.app.features.cloud.CloudTitleMeta
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.runtime.setValue

import androidx.compose.runtime.getValue

import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.rounded.Add
import com.nuvio.app.core.memory.PlaybackActivity
import com.nuvio.app.features.downloads.DownloadsQueueDialog
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.DownloadsSettingsRepository
import com.nuvio.app.features.downloads.DeviceStorageBar
import com.nuvio.app.features.downloads.DownloadDeleteConfirmation
import com.nuvio.app.features.downloads.OpenDownloadsFolderButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.glass.LiquidGlassSettings
import com.nuvio.app.core.ui.glass.liquidGlassSurfaceRecipe
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassTextContrastScope
import com.nuvio.app.core.ui.glass.ambientLiquidGlass
import com.nuvio.app.core.ui.glass.LocalLiquidGlassBackdrop
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfacePreferenceEnabled
import com.nuvio.app.core.ui.glass.liquidGlassForSurface
import com.nuvio.app.core.ui.glass.liquidGlassShape
import com.nuvio.app.core.ui.glass.liquidGlassIconTint
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import com.nuvio.app.core.format.resolveReleaseInfoForDisplay
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.ui.DisintegrationRequest
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioNetworkOfflineCard
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.NuvioTypeScale
import com.nuvio.app.core.ui.nuvioTypeScale
import androidx.compose.ui.text.TextStyle
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.LocalDynamicArtworkBackgroundActive
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.nuvioConsumePointerEvents
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.cloud.effectiveCloudLibraryProviderId
import com.nuvio.app.features.cloud.reconcileCloudLibrarySelectedItemKey
import com.nuvio.app.features.cloud.TorboxCloudConnectDialog
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.features.settings.isLocalBackgroundImageUri
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.metadataOwnershipChanges
import com.nuvio.app.features.watched.watchedItemKeys
import com.nuvio.app.features.watchprogress.ContinueWatchingEnrichmentCache
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import com.nuvio.app.features.servers.ServerRepository
import com.nuvio.app.features.home.components.HomeSkeletonRow
import com.nuvio.app.features.home.components.rememberPosterGridColumnCount
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tracking.TrackingRefreshIntent
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watching.application.WatchingState
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.map
import com.nuvio.app.core.poster.CustomPosterScreen
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** The Library page title uses the larger Nuvio heading scale, not the compact toolbar title. */
internal fun libraryHeaderTitleStyle(typeScale: NuvioTypeScale): TextStyle = typeScale.titleLg

/** Only the Saved title header needs an opaque backing beneath its fading scrim. */
internal fun libraryTitleHeaderNeedsOpaqueBackground(sourceMode: LibraryViewMode): Boolean =
    sourceMode == LibraryViewMode.Saved

/** Pinned Saved controls sample the scrolling Library layer, not the static screen canvas. */
internal fun libraryPinnedChromeUsesContentBackdrop(
    sourceMode: LibraryViewMode,
    glassEnabled: Boolean,
): Boolean = sourceMode == LibraryViewMode.Saved && glassEnabled

/**
 * The source-switch glass modifier is resolved before its local overlay provider is entered.
 * Its parent provider must expose the scrolling poster source whenever any pinned Saved glass
 * surface needs it, including the Library pill by itself.
 */
internal fun libraryRootPinnedChromeUsesContentBackdrop(
    sourceMode: LibraryViewMode,
    librarySurfaceGlassEnabled: Boolean,
    savedTypeGlassEnabled: Boolean,
    savedSortGlassEnabled: Boolean,
): Boolean = sourceMode == LibraryViewMode.Saved &&
    (librarySurfaceGlassEnabled || savedTypeGlassEnabled || savedSortGlassEnabled)

internal fun libraryHeaderUsesArtworkBackdrop(
    sourceMode: LibraryViewMode,
    artworkBackgroundActive: Boolean,
): Boolean = sourceMode == LibraryViewMode.Cloud && artworkBackgroundActive

/** Match the Cloud header's artwork dimming in the live screen and Studio preview. */
internal fun libraryCloudHeaderScrimColorStops(): List<Pair<Float, Color>> = listOf(
    0f to Color.Black.copy(alpha = 0.38f),
    0.58f to Color.Black.copy(alpha = 0.18f),
    1f to Color.Transparent,
)

/**
 * The Studio Cloud preview keeps its header fixed while the list scrolls below it.
 * Give the LazyColumn its own viewport inset so sticky headers pin below that header,
 * matching the live Library where the list viewport starts after the fixed screen chrome.
 */
internal fun libraryCloudPreviewViewportTopInset(
    sourceMode: LibraryViewMode,
    headerHeight: Dp,
): Dp = if (sourceMode == LibraryViewMode.Cloud) headerHeight else 0.dp

/** Match the pinned Cloud toolbar to its dedicated black/artwork screen backdrop. */
internal fun libraryCloudToolbarBackgroundColor(artworkBackgroundActive: Boolean): Color =
    if (artworkBackgroundActive) Color.Transparent else Color.Black

internal fun librarySavedHeaderUsesGlassScrim(
    sourceMode: LibraryViewMode,
    librarySurfaceGlassEnabled: Boolean,
    savedTypeGlassEnabled: Boolean,
    savedSortGlassEnabled: Boolean,
): Boolean = sourceMode == LibraryViewMode.Saved &&
    (librarySurfaceGlassEnabled || savedTypeGlassEnabled || savedSortGlassEnabled)

/** Consistent, accessible height for the Library destination selector on every platform. */
internal fun librarySourceSwitchMinimumHeight(): Dp = 48.dp

/** Keep the Saved scrim clear of the title header's bottom spacing. */
internal fun librarySavedHeaderScrimBottomInset(scrimEnabled: Boolean): Dp =
    if (scrimEnabled) NuvioTokens.Space.s4 else 0.dp

/**
 * Capture only for glass that can be visible in the active Library mode. The shared source switch
 * is present in every mode; Saved controls, Cloud controls and the calendar are conditional.
 */
internal fun libraryBackdropCaptureRequired(
    masterEnabled: Boolean,
    platformSupported: Boolean,
    sourceMode: LibraryViewMode,
    hasSavedControls: Boolean,
    showReleaseCalendar: Boolean,
    isSurfacePreferenceEnabled: (LiquidGlassSurface) -> Boolean,
): Boolean {
    if (!masterEnabled || !platformSupported) return false
    if (isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY)) return true
    if (showReleaseCalendar && isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_CALENDAR)) {
        return true
    }

    return when (sourceMode) {
        LibraryViewMode.Saved -> hasSavedControls && (
            isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_SAVED_TYPE_FILTER) ||
                isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER)
            )
        LibraryViewMode.Downloaded -> false
        LibraryViewMode.Cloud -> (
            isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS) ||
                isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_CLOUD_SEARCH)
            )
        LibraryViewMode.Servers -> false
    }
}

/**
 * Capture the static screen backdrop only for surfaces that actually sample it.
 * Saved filters and the release calendar use the dedicated scrolling-content source instead.
 */
internal fun libraryStaticBackdropCaptureRequired(
    masterEnabled: Boolean,
    platformSupported: Boolean,
    sourceMode: LibraryViewMode,
    isSurfacePreferenceEnabled: (LiquidGlassSurface) -> Boolean,
): Boolean {
    if (!masterEnabled || !platformSupported || sourceMode == LibraryViewMode.Saved) return false
    if (isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY)) return true

    return sourceMode == LibraryViewMode.Cloud && (
        isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS) ||
            isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_CLOUD_SEARCH)
        )
}

/** Capture scrolling content only for visible Saved controls or an open glass calendar. */
internal fun libraryContentBackdropCaptureRequired(
    masterEnabled: Boolean,
    platformSupported: Boolean,
    sourceMode: LibraryViewMode,
    hasSavedControls: Boolean,
    showReleaseCalendar: Boolean,
    isSurfacePreferenceEnabled: (LiquidGlassSurface) -> Boolean,
): Boolean {
    if (!masterEnabled || !platformSupported || sourceMode != LibraryViewMode.Saved) return false

    val sourceSwitchNeedsBackdrop =
        isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY)
    val savedControlsNeedBackdrop = hasSavedControls && (
        isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_SAVED_TYPE_FILTER) ||
            isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER)
        )
    val calendarNeedsBackdrop = showReleaseCalendar &&
        isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_CALENDAR)
    return sourceSwitchNeedsBackdrop || savedControlsNeedBackdrop || calendarNeedsBackdrop
}

/** The live calendar samples Library content only in Saved mode and while its glass is enabled. */
internal fun shouldUseLibraryContentBackdropForCalendar(
    sourceMode: LibraryViewMode,
    calendarGlassEnabled: Boolean,
): Boolean = sourceMode == LibraryViewMode.Saved && calendarGlassEnabled

/** Avoid translucent inner calendar surfaces while the outer material must use its solid fallback. */
internal fun shouldRenderLibraryCalendarGlass(
    surfaceEnabled: Boolean,
    backdropReady: Boolean,
): Boolean = surfaceEnabled && backdropReady

@Composable
fun LibraryScreen(
    modifier: Modifier = Modifier,
    scrollToTopRequests: Flow<Unit> = emptyFlow(),
    onPosterClick: ((LibraryItem) -> Unit)? = null,
    onCalendarEpisodeClick: ((LibraryItem, Int?, Int?) -> Unit)? = null,
    onOpenEpisodeCalendar: (() -> Unit)? = null,
    onPosterLongClick: ((LibraryItem, LibrarySection) -> Unit)? = null,
    onSectionViewAllClick: ((LibrarySection, LibrarySortOption) -> Unit)? = null,
    onCloudFilePlay: ((CloudLibraryItem, CloudLibraryFile) -> Unit)? = null,
    onConnectCloudClick: (() -> Unit)? = null,
    disintegrationRequest: DisintegrationRequest<String>? = null,
    onCatalogClick: ((HomeCatalogSection) -> Unit)? = null,
    onPreviewClick: ((MetaPreview) -> Unit)? = null,
    onPreviewLongClick: ((MetaPreview) -> Unit)? = null,
    onDownloadsClick: (() -> Unit)? = null,
    onOpenDownload: ((DownloadItem) -> Unit)? = null,
) {
    val uiState by LibraryRepository.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        LibraryRepository.ensureLoadedAsync()
    }
    val profileState by ProfileRepository.state.collectAsStateWithLifecycle()
    val libraryPosterPattern by remember {
        CustomPosterUrlRepository.ensureLoaded()
        CustomPosterUrlRepository.pattern
    }.collectAsStateWithLifecycle()
    val libraryPosterScreens by CustomPosterUrlRepository.enabledScreens.collectAsStateWithLifecycle()
    val effectivePosterPattern = remember(libraryPosterPattern, libraryPosterScreens) {
        if (CustomPosterScreen.LIBRARY in libraryPosterScreens) libraryPosterPattern else ""
    }
    val cloudUiState by CloudLibraryRepository.uiState.collectAsStateWithLifecycle()
    val cloudTitleMetas by CloudMetadataRepository.metas.collectAsStateWithLifecycle()
    val cloudPosterMode by CloudLibraryViewSettings.posterMode.collectAsStateWithLifecycle()
    val cloudSettings by remember {
        DebridSettingsRepository.ensureLoaded()
        DebridSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchedUiState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    val fullyWatchedSeriesKeys by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    val watchProgressUiState by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    val continueWatchingPreferences by remember {
        ContinueWatchingPreferencesRepository.ensureLoaded()
        ContinueWatchingPreferencesRepository.uiState
    }.collectAsStateWithLifecycle()
    val continueWatchingCacheGeneration by ContinueWatchingEnrichmentCache.generation.collectAsStateWithLifecycle()
    val continueWatchingCacheSavedVersion by ContinueWatchingEnrichmentCache.savedVersion.collectAsStateWithLifecycle()
    val displaySettings by remember {
        LibraryDisplaySettingsRepository.ensureLoaded()
        LibraryDisplaySettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val downloadsUiState by remember {
        DownloadsRepository.ensureLoaded()
        DownloadsRepository.uiState
    }.collectAsStateWithLifecycle()
    val downloadLocationUri by remember {
        DownloadsSettingsRepository.ensureLoaded()
        DownloadsSettingsRepository.downloadLocationUri
    }.collectAsStateWithLifecycle()
    var downloadPendingDeletionIds by remember { mutableStateOf<List<String>?>(null) }
    var showActiveQueuedDialog by rememberSaveable { mutableStateOf(false) }
    val networkStatusUiState by NetworkStatusRepository.uiState.collectAsStateWithLifecycle()
    val unknownReleaseLabel = stringResource(Res.string.generic_unknown)
    var observedOfflineState by remember { mutableStateOf(false) }
    var hydratedReleaseInfo by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val serversUiState by remember {
        ServerRepository.ensureLoaded()
        ServerRepository.uiState
    }.collectAsStateWithLifecycle()
    val hasServers = serversUiState.connections.any { it.enabled }
    val sourceMode = displaySettings.viewMode
        .takeUnless { it == LibraryViewMode.Servers && !hasServers }
        ?: LibraryViewMode.Saved
    var showReleaseCalendar by rememberSaveable { mutableStateOf(false) }
    var showLibraryActionsMenu by remember { mutableStateOf(false) }
    var libraryPickMenuBatch by remember { mutableStateOf<LibraryPickBatch?>(null) }
    var libraryPickDialogBatch by remember { mutableStateOf<LibraryPickBatch?>(null) }
    var showDisplayOptionsSheet by rememberSaveable { mutableStateOf(false) }
    val releaseCalendarCacheState by LibraryReleaseCalendarCache.state.collectAsStateWithLifecycle()
    val calendarLibraryItems = uiState.items
    val releaseCalendarCacheKey by produceState<String?>(
        initialValue = null,
        calendarLibraryItems,
        watchProgressUiState.entries,
        watchProgressUiState.hiddenContentIds,
        watchProgressUiState.source,
        watchedUiState.items,
        watchedUiState.watchedKeys,
        continueWatchingCacheGeneration,
        continueWatchingCacheSavedVersion,
        profileState,
    ) {
        // A restarted producer otherwise retains the previous key while the new calculation runs.
        // Clear it first so stale cached releases cannot masquerade as current data.
        value = null
        // Alias expansion and history ordering can touch thousands of records. Keep it off
        // the UI dispatcher while preserving the cache's existing deterministic key.
        value = withContext(Dispatchers.Default) {
            LibraryReleaseCalendarCache.cacheKeyFor(calendarLibraryItems)
        }
    }
    val fallbackCalendarEvents = remember(calendarLibraryItems) {
        buildLibraryReleaseCalendarFallbackEvents(calendarLibraryItems)
    }
    val releaseCalendarEvents = if (releaseCalendarCacheState.cacheKey == releaseCalendarCacheKey) {
        releaseCalendarCacheState.events
    } else {
        fallbackCalendarEvents
    }
    val releaseCalendarLoading =
        releaseCalendarCacheState.cacheKey == releaseCalendarCacheKey && releaseCalendarCacheState.isWarming
    val releaseCalendarFailedSeriesCount =
        if (releaseCalendarCacheState.cacheKey == releaseCalendarCacheKey) {
            releaseCalendarCacheState.failedSeriesKeys.size
        } else {
            0
        }
    var serverShelves by remember { mutableStateOf<List<LibraryServerShelf>?>(null) }
    val serverShelfRetryJobs = remember { mutableMapOf<String, Job>() }
    DisposableEffect(sourceMode, serversUiState.revision) {
        onDispose {
            serverShelfRetryJobs.values.toList().forEach { it.cancel() }
            serverShelfRetryJobs.clear()
        }
    }
    var selectedProviderId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(cloudUiState.isLoaded, cloudUiState.isRefreshing, cloudUiState.providers, selectedProviderId) {
        if (cloudUiState.isLoaded && !cloudUiState.isRefreshing) {
            val effectiveProviderId = effectiveCloudLibraryProviderId(selectedProviderId, cloudUiState.providers)
            if (effectiveProviderId != selectedProviderId) selectedProviderId = effectiveProviderId
        }
    }
    var selectedTypeName by rememberSaveable { mutableStateOf<String?>(null) }
    var cloudSearchQuery by rememberSaveable { mutableStateOf("") }
    var cloudSearchVisible by rememberSaveable { mutableStateOf(false) }
    val selectedType = remember(selectedTypeName) {
        selectedTypeName?.let { runCatching { CloudLibraryItemType.valueOf(it) }.getOrNull() }
    }
    var selectedCloudItemKey by rememberSaveable { mutableStateOf<String?>(null) }
    var cloudResultsReturnIndex by remember { mutableStateOf(0) }
    var cloudResultsReturnOffset by remember { mutableStateOf(0) }
    var restoreCloudResultsPosition by remember { mutableStateOf(false) }
    val effectiveSelectedCloudItemKey = reconcileCloudLibrarySelectedItemKey(
        selectedItemKey = selectedCloudItemKey,
        uiState = cloudUiState,
    )
    LaunchedEffect(effectiveSelectedCloudItemKey, selectedCloudItemKey) {
        if (effectiveSelectedCloudItemKey != selectedCloudItemKey) {
            selectedCloudItemKey = effectiveSelectedCloudItemKey
        }
    }
    var showTorboxConnectDialog by rememberSaveable { mutableStateOf(false) }
    val torboxConnected = cloudSettings.apiKeyFor(DebridProviders.TORBOX_ID).isNotBlank()
    var libraryGenre by rememberSaveable { mutableStateOf<String?>(null) }
    var libraryYear by rememberSaveable { mutableStateOf<String?>(null) }
    var savedSearchQuery by rememberSaveable { mutableStateOf("") }
    var savedSearchExpanded by rememberSaveable { mutableStateOf(false) }
    var savedControlsMeasuredHeightPx by remember { mutableStateOf(0) }
    var libraryWatchedFilterName by rememberSaveable { mutableStateOf(LibraryWatchedFilter.ALL.name) }
    val libraryWatchedFilter = remember(libraryWatchedFilterName) {
        runCatching { LibraryWatchedFilter.valueOf(libraryWatchedFilterName) }.getOrDefault(LibraryWatchedFilter.ALL)
    }
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val scrollStates = rememberLibraryModeScrollStates()
    val activeScrollState = scrollStates.forMode(sourceMode, displaySettings.layoutMode)
    val horizontalShelfStates = remember { mutableStateMapOf<String, LazyListState>() }
    val onHorizontalShelfStateChanged: (String, LazyListState?) -> Unit = remember(horizontalShelfStates) {
        { sectionType, state ->
            if (state == null) {
                horizontalShelfStates.remove(sectionType)
            } else if (horizontalShelfStates[sectionType] !== state) {
                horizontalShelfStates[sectionType] = state
            }
        }
    }
    var libraryGridColumns by remember { mutableStateOf(1) }
    val preserveSavedControlsScrollAnchor: (Dp, Dp, () -> Unit) -> Unit = { previousFallback, nextFallback, update ->
        val savedListState = scrollStates.forMode(sourceMode, displaySettings.layoutMode)
        val anchorIndex = savedListState.firstVisibleItemIndex
        val anchorOffset = savedListState.firstVisibleItemScrollOffset
        val previousInsetPx = savedControlsMeasuredHeightPx.takeIf { it > 0 }
            ?: with(density) { previousFallback.roundToPx() }
        update()
        coroutineScope.launch {
            val measuredNextInsetPx = withTimeoutOrNull(1_000) {
                snapshotFlow { savedControlsMeasuredHeightPx }
                    .first { measuredHeightPx -> measuredHeightPx > 0 && measuredHeightPx != previousInsetPx }
            }
            val nextInsetPx = measuredNextInsetPx ?: with(density) { nextFallback.roundToPx() }
            val insetDeltaPx = nextInsetPx - previousInsetPx
            if (insetDeltaPx != 0) {
                savedListState.scrollToItem(
                    anchorIndex,
                    librarySavedControlsScrollOffset(anchorOffset, insetDeltaPx),
                )
            }
        }
    }
    val updateSavedSearchExpanded: (Boolean) -> Unit = { expanded ->
        if (expanded != savedSearchExpanded) {
            val wasVisible = librarySavedSearchFieldVisible(savedSearchExpanded, savedSearchQuery)
            val willBeVisible = librarySavedSearchFieldVisible(expanded, savedSearchQuery)
            preserveSavedControlsScrollAnchor(
                librarySavedControlsInset(false, displaySettings.layoutMode, wasVisible),
                librarySavedControlsInset(false, displaySettings.layoutMode, willBeVisible),
            ) { savedSearchExpanded = expanded }
        }
    }

    val cancelSavedSearch: () -> Unit = {
        val wasVisible = librarySavedSearchFieldVisible(savedSearchExpanded, savedSearchQuery)
        preserveSavedControlsScrollAnchor(
            librarySavedControlsInset(false, displaySettings.layoutMode, wasVisible),
            librarySavedControlsInset(false, displaySettings.layoutMode, false),
        ) {
            savedSearchQuery = ""
            savedSearchExpanded = false
        }
    }
    ScreenActivityEffect(scrollStates) { screenActive ->
        if (!screenActive) scrollStates.all().forEach { state -> state.stopScroll() }
    }
    LaunchedEffect(sourceMode, effectiveSelectedCloudItemKey, restoreCloudResultsPosition, activeScrollState) {
        if (sourceMode == LibraryViewMode.Cloud) {
            when {
                effectiveSelectedCloudItemKey != null -> activeScrollState.scrollToItem(0)
                restoreCloudResultsPosition -> {
                    activeScrollState.scrollToItem(
                        index = cloudResultsReturnIndex,
                        scrollOffset = cloudResultsReturnOffset,
                    )
                    restoreCloudResultsPosition = false
                }
            }
        }
    }
    val isRemoteSource = uiState.sourceMode != LibrarySourceMode.LOCAL
    val effectiveSortOption = effectiveLibrarySortOption(
        selected = displaySettings.sortOption,
        sourceMode = uiState.sourceMode,
    )
    val downloadedProjectionCache = remember { DownloadedLibraryProjectionCache() }
    val downloadedSectionRevision = remember(downloadsUiState.items) {
        downloadedProjectionCache.updateDownloads(downloadsUiState.items)
    }
    val currentModeSections = remember(
        sourceMode,
        uiState.sections,
        uiState.items,
        downloadedSectionRevision.takeIf { sourceMode == LibraryViewMode.Downloaded },
    ) {
        if (sourceMode == LibraryViewMode.Downloaded) {
            downloadedProjectionCache.sectionsFor(
                savedSections = uiState.sections,
                savedItems = uiState.items,
                revision = downloadedSectionRevision,
                offlineMetadataFor = DownloadsRepository::getOfflineMetadata,
            )
        } else {
            uiState.sections
        }
    }
    val downloadsForProjection = downloadsUiState.items.takeIf { sourceMode == LibraryViewMode.Downloaded }
    val downloadedProjection = remember(sourceMode, currentModeSections, downloadsForProjection) {
        if (sourceMode == LibraryViewMode.Downloaded) {
            downloadedProjectionCache.project(currentModeSections)
        } else {
            DownloadedLibraryProjection(emptyList(), currentModeSections)
        }
    }
    val displayedModeSections = if (sourceMode == LibraryViewMode.Downloaded) {
        downloadedProjection.completedSections
    } else {
        currentModeSections
    }
    val orderListKeys = remember(
        displayedModeSections,
        sourceMode,
        displaySettings.layoutMode,
        displaySettings.selectedSectionKey,
    ) {
        libraryProviderOrderListKeys(
            sections = displayedModeSections,
            sourceMode = sourceMode,
            layoutMode = displaySettings.layoutMode,
            selectedSectionKey = displaySettings.selectedSectionKey,
        )
    }
    val providerOrders = rememberLibraryProviderOrders(uiState.sourceMode, orderListKeys, effectiveSortOption)
    val visibleSortOption = if (providerOrders.failed) LibrarySortOption.DEFAULT else effectiveSortOption
    val sortedSections = remember(displayedModeSections, displaySettings, uiState.sourceMode, sourceMode, providerOrders) {
        if (sourceMode.showsLibrarySections && displaySettings.layoutMode == LibraryLayoutMode.HORIZONTAL) {
            sortLibrarySections(
                sections = displayedModeSections,
                selected = visibleSortOption,
                sourceMode = uiState.sourceMode,
                providerOrders = providerOrders.ranks,
            )
        } else {
            emptyList()
        }
    }
    val activeSavedSearchQuery = savedSearchQuery.takeIf { sourceMode == LibraryViewMode.Saved }.orEmpty()
    val projectionSource = uiState.sourceMode
    val projectionSectionKey = displaySettings.selectedSectionKey
    val projectionType = displaySettings.selectedType
    val projectionGenre = libraryGenre
    val projectionYear = libraryYear
    val projectionRanks = providerOrders.ranks
    val usesFacetedProjection = sourceMode.showsLibrarySections && libraryLayoutUsesFacetedControls(displaySettings.layoutMode)
    // Reuse a complete ordered projection once naturally requested, without
    // sorting extra titles if a selective query is the first view of changed facets.
    val verticalProjectionReuse = remember(
        displayedModeSections,
        projectionSource,
        projectionGenre,
        projectionYear,
        projectionSectionKey,
        projectionType,
        visibleSortOption,
        sourceMode,
        usesFacetedProjection,
        projectionRanks,
    ) {
        LibraryVerticalProjectionReuse { query, watchedFilter, isWatched ->
            if (usesFacetedProjection) {
                buildLibraryVerticalProjection(
                    sections = displayedModeSections,
                    sourceMode = projectionSource,
                    selectedSectionKey = projectionSectionKey,
                    selectedType = projectionType,
                    sortOption = visibleSortOption,
                    providerOrders = projectionRanks,
                    selectedGenre = projectionGenre,
                    selectedYear = projectionYear,
                    watchedFilter = watchedFilter,
                    searchQuery = query,
                    isWatched = isWatched,
                )
            } else {
                LibraryVerticalProjection(
                    availableSections = emptyList(),
                    selectedSectionKey = null,
                    availableTypes = emptyList(),
                    selectedType = null,
                    entries = emptyList(),
                )
            }
        }
    }
    val usesWatchedFilter = libraryWatchedFilter != LibraryWatchedFilter.ALL
    val projectionWatchedKeys = if (usesWatchedFilter) watchedUiState.watchedKeys else emptySet()
    val projectionWatchedSeriesKeys = if (usesWatchedFilter) fullyWatchedSeriesKeys else emptySet()
    val verticalProjection = remember(
        verticalProjectionReuse,
        activeSavedSearchQuery,
        libraryWatchedFilter,
        projectionWatchedKeys,
        projectionWatchedSeriesKeys,
    ) {
        verticalProjectionReuse.project(activeSavedSearchQuery, libraryWatchedFilter) { item ->
            WatchingState.isPosterWatched(
                watchedKeys = projectionWatchedKeys,
                item = item.toMetaPreview(),
                fullyWatchedSeriesKeys = projectionWatchedSeriesKeys,
            )
        }
    }
    val verticalProjectionEntryIndexes = remember(verticalProjection.entries) {
        libraryProjectionEntryIndexByLazyKey(verticalProjection)
    }
    val releaseInfoFor = remember(hydratedReleaseInfo, unknownReleaseLabel) {
        { item: LibraryItem ->
            resolveReleaseInfoForDisplay(
                stored = item.releaseInfo,
                hydrated = hydratedReleaseInfo[item.libraryReleaseInfoKey()],
                fallback = unknownReleaseLabel,
            )
        }
    }
    val effectivePosterClick: ((LibraryItem) -> Unit)? = when {
        sourceMode != LibraryViewMode.Downloaded -> onPosterClick
        onPosterClick == null && onOpenDownload == null -> null
        else -> { item ->
            val completedMovie = if (!item.isSeries) {
                downloadsUiState.items.firstOrNull { download ->
                    !download.isEpisode &&
                        downloadedLibraryContentKey(download) == downloadedLibraryContentKey(item) &&
                        download.status == DownloadStatus.Completed
                }
            } else {
                null
            }
            if (completedMovie != null && onOpenDownload != null) {
                onOpenDownload(completedMovie)
            } else {
                onPosterClick?.invoke(item)
            }
        }
    }
    val effectivePosterLongClick = onPosterLongClick
    val activeDownloadItemFor: (LibraryItem) -> ActiveDownloadCard? = { item ->
        if (sourceMode == LibraryViewMode.Downloaded) null
        else activeDownloadShelfItem(
            item = item,
            allDownloads = downloadedProjectionCache.downloadsForContentKey(downloadedLibraryContentKey(item)),
            downloadsAreForItem = true,
        )
    }
    val onActiveDownloadTogglePause: (ActiveDownloadCard) -> Unit = { activeCard ->
        val downloadIds = activeCard.movieDownload?.let { listOf(it.id) }
            ?: downloadsUiState.items
                .filter { download ->
                    download.isEpisode &&
                        downloadedLibraryContentKey(download) ==
                            downloadedLibraryContentKey(activeCard.contentId, activeCard.contentType) &&
                        download.status != DownloadStatus.Completed &&
                        download.status != DownloadStatus.Failed
                }
                .map { it.id }
        if (activeCard.status == DownloadStatus.Paused) {
            DownloadsRepository.resumeDownloads(downloadIds)
        } else {
            DownloadsRepository.pauseDownloads(downloadIds)
        }
    }
    val onActiveDownloadRetry: (ActiveDownloadCard) -> Unit = { activeCard ->
        val downloadIds = activeCard.movieDownload?.let { listOf(it.id) }
            ?: failedSeriesDownloadIds(
                seriesId = activeCard.contentId,
                downloads = downloadsUiState.items,
                seriesType = activeCard.contentType,
            )
        DownloadsRepository.resumeDownloads(downloadIds)
    }
    val retryLibraryLoad: () -> Unit = {
        if (uiState.storedDataCorrupted) {
            LibraryRepository.retryLocalStorageLoad()
        } else {
            NetworkStatusRepository.requestRefresh(force = true)
            coroutineScope.launch {
                LibraryRepository.pullFromServer(
                    profileId = ProfileRepository.activeProfileId,
                    refreshIntent = TrackingRefreshIntent.USER_INITIATED,
                )
            }
        }
    }

    ScreenActivityEffect(networkStatusUiState.condition, isRemoteSource) { screenActive ->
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
                if (isRemoteSource) {
                    coroutineScope.launch {
                        LibraryRepository.pullFromServer(ProfileRepository.activeProfileId)
                    }
                }
            }

            NetworkCondition.Unknown,
            NetworkCondition.Checking,
            -> Unit
        }
    }

    ScreenActivityEffect(sourceMode, displaySettings.layoutMode, scrollToTopRequests) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        scrollToTopRequests.collect {
            scrollStates.forMode(sourceMode, displaySettings.layoutMode).animateScrollToItem(0)
        }
    }

    LaunchedEffect(sourceMode, serversUiState.revision) {
        if (sourceMode == LibraryViewMode.Servers) serverShelves = loadServerShelves()
    }

    val cloudAuthState by AuthRepository.state.collectAsStateWithLifecycle()
    val cloudProfileRevision by ProfileRepository.profileSettingsRevocations.collectAsStateWithLifecycle()
    ScreenActivityEffect(sourceMode, cloudSettings.cloudLibraryEnabled, cloudSettings.providerApiKeys,
        profileState.activeProfile?.profileIndex, cloudAuthState, cloudProfileRevision) { screenActive ->
        if (screenActive && sourceMode == LibraryViewMode.Cloud) {
            selectedCloudItemKey = null
            combine(
                AuthRepository.openSessionOwnershipChanges,
                ProfileRepository.profileSettingsAvailability,
            ) { _, _ -> Unit }.collect {
                CloudLibraryRepository.ensureLoaded()
            }
        }
    }

    ScreenActivityEffect(
        uiState.items,
        profileState,
        watchProgressUiState.entries,
        watchProgressUiState.hiddenContentIds,
        watchProgressUiState.source,
        watchedUiState.items,
        watchedUiState.watchedKeys,
        continueWatchingCacheGeneration,
        continueWatchingCacheSavedVersion,
    ) { screenActive ->
        if (screenActive) LibraryReleaseCalendarCache.warm(uiState.items)
    }

    val horizontalSectionsForDisplay = remember(sortedSections, savedSearchQuery, sourceMode) {
        if (sourceMode == LibraryViewMode.Saved) filterLibrarySectionsByQuery(sortedSections, savedSearchQuery)
        else sortedSections
    }

    LaunchedEffect(profileState) {
        hydratedReleaseInfo = emptyMap()
    }

    val isLibraryScreenActive = LocalScreenActive.current
    LaunchedEffect(
        isLibraryScreenActive,
        sourceMode,
        displaySettings.layoutMode,
        activeScrollState,
        profileState,
        horizontalSectionsForDisplay,
        verticalProjection,
        verticalProjectionEntryIndexes,
        libraryGridColumns,
        networkStatusUiState.condition,
    ) {
        if (!isLibraryScreenActive || !sourceMode.showsLibrarySections) return@LaunchedEffect
        val visibleMetadataItems = snapshotFlow {
            val visibleSectionKeys = activeScrollState.layoutInfo.visibleItemsInfo
                .mapNotNull { info -> info.key as? String }
                .toSet()
            val visibleHorizontalItemKeys = if (displaySettings.layoutMode == LibraryLayoutMode.HORIZONTAL) {
                horizontalShelfStates.mapValues { (_, shelfState) ->
                    shelfState.layoutInfo.visibleItemsInfo
                        .mapNotNull { info -> info.key as? String }
                        .toSet()
                }
            } else {
                emptyMap()
            }
            libraryVisibleMetadataItems(
                layoutMode = displaySettings.layoutMode,
                visibleItemKeys = visibleSectionKeys,
                columns = libraryGridColumns,
                sections = horizontalSectionsForDisplay,
                projection = verticalProjection,
                projectionEntryIndexes = verticalProjectionEntryIndexes,
                horizontalVisibleItemKeys = visibleHorizontalItemKeys,
                previewLimit = LIBRARY_SECTION_PREVIEW_LIMIT,
            ).filter { item ->
                item.releaseInfo.isNullOrBlank() && item.libraryReleaseInfoKey() !in hydratedReleaseInfo
            }
        }
        libraryMetadataResults(
            items = visibleMetadataItems,
            keyOf = LibraryItem::libraryReleaseInfoKey,
        ) { item ->
            val peeked = MetaDetailsRepository.peek(item.type, item.id)
                ?.releaseInfo?.trim()?.takeIf(String::isNotBlank)
            if (peeked != null) {
                peeked
            } else try {
                // Keep metadata lookups out of active playback while preserving requests
                // for posters that remain visible as the viewport changes.
                PlaybackActivity.awaitIdle()
                MetaDetailsRepository.fetch(item.type, item.id)
                    ?.releaseInfo?.trim()?.takeIf(String::isNotBlank)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                null
            }
        }.collect { (key, releaseInfo) ->
            hydratedReleaseInfo = hydratedReleaseInfo + (key to releaseInfo)
        }
    }

    val savedHasOtherActiveFilters =
        libraryLayoutUsesFacetedControls(displaySettings.layoutMode) &&
            libraryHasActiveSavedFilters(
                selectedSectionKey = displaySettings.selectedSectionKey,
                selectedType = displaySettings.selectedType,
                selectedGenre = libraryGenre,
                selectedYear = libraryYear,
                watchedFilter = libraryWatchedFilter,
            )
    val savedHasNoMatchingResults = when {
        sourceMode != LibraryViewMode.Saved || !uiState.isLoaded || uiState.sections.isEmpty() -> false
        displaySettings.layoutMode == LibraryLayoutMode.HORIZONTAL ->
            savedSearchQuery.isNotBlank() && horizontalSectionsForDisplay.isEmpty()
        else -> (savedHasOtherActiveFilters || savedSearchQuery.isNotBlank()) && verticalProjection.entries.isEmpty()
    }
    val clearSavedFilters: () -> Unit = {
        LibraryDisplaySettingsRepository.clearFilters()
        libraryGenre = null
        libraryYear = null
        libraryWatchedFilterName = LibraryWatchedFilter.ALL.name
        savedSearchQuery = ""
    }
    val clearSavedSearchOnly = savedSearchQuery.isNotBlank() && !savedHasOtherActiveFilters

    val disintegration = remember { LibraryDisintegrationHolder() }
    val librarySectionsDisplay = if (
        sourceMode.showsLibrarySections &&
        displaySettings.layoutMode == LibraryLayoutMode.HORIZONTAL &&
        (uiState.isLoaded || sourceMode == LibraryViewMode.Downloaded) &&
        horizontalSectionsForDisplay.isNotEmpty()
    ) {
        disintegration.sync(
            sourceMode = uiState.sourceMode,
            sections = horizontalSectionsForDisplay,
            previewLimit = LIBRARY_SECTION_PREVIEW_LIMIT,
            request = disintegrationRequest,
        )
    } else {
        disintegration.reset()
        emptyList()
    }

    // The optional picker scans only the current UI projection when Saved's existing
    // overflow is opened. No new pinned chrome, persisted state, or provider work.
    val libraryPickProjectionKey = listOf(
        sourceMode, displaySettings, savedSearchQuery, libraryGenre, libraryYear,
        libraryWatchedFilter, visibleSortOption, isLibraryScreenActive, onPosterClick != null,
        if (displaySettings.layoutMode == LibraryLayoutMode.HORIZONTAL) librarySectionsDisplay else verticalProjection.entries,
    )
    val currentLibraryPickProjectionKey by rememberUpdatedState(libraryPickProjectionKey)
    val currentLibraryPickPosterClick by rememberUpdatedState(onPosterClick)
    ScreenActivityEffect(Unit) { active ->
        if (!active) {
            libraryPickMenuBatch = null
            libraryPickDialogBatch = null
            return@ScreenActivityEffect
        }
        metadataOwnershipChanges().collect {
            libraryPickMenuBatch = null
            libraryPickDialogBatch = null
        }
    }
    LaunchedEffect(
        showLibraryActionsMenu, libraryPickProjectionKey, uiState, watchedUiState,
        watchProgressUiState, fullyWatchedSeriesKeys,
    ) {
        libraryPickMenuBatch = null
        if (!showLibraryActionsMenu || sourceMode != LibraryViewMode.Saved ||
            !isLibraryScreenActive || onPosterClick == null || uiState.sourceMode != LibrarySourceMode.LOCAL
        ) return@LaunchedEffect
        val visibleItems = if (displaySettings.layoutMode == LibraryLayoutMode.HORIZONTAL) {
            librarySectionsDisplay.flatMap { section ->
                section.previewEntries.filterNot(LibraryDisplayEntry::exiting).map(LibraryDisplayEntry::item)
            }
        } else {
            // The immutable projection is already built; do not copy all rows.
            val entries = verticalProjection.entries
            object : AbstractList<LibraryItem>() {
                override val size: Int get() = entries.size
                override fun get(index: Int): LibraryItem = entries[index].item
            }
        }
        val input = captureLibraryPickInput(uiState, visibleItems) {
            currentLibraryPickProjectionKey == libraryPickProjectionKey
        } ?: return@LaunchedEffect
        libraryPickMenuBatch = prepareLibraryPickBatch(input)
    }
    LaunchedEffect(
        libraryPickProjectionKey, uiState, watchedUiState, watchProgressUiState, fullyWatchedSeriesKeys,
    ) {
        if (libraryPickDialogBatch?.isCurrent() == false) libraryPickDialogBatch = null
    }

    val cloudBackgroundImageUri by remember {
        ThemeSettingsRepository.ensureLoaded()
        ThemeSettingsRepository.customLibraryCloudBackgroundImageUri
    }.collectAsStateWithLifecycle()
    val cloudBackgroundImageRevision by remember {
        ThemeSettingsRepository.customLibraryCloudBackgroundImageRevision
    }.collectAsStateWithLifecycle()
    val cloudImageContext = LocalPlatformContext.current
    val cloudBackgroundImageRequest = remember(
        cloudBackgroundImageUri,
        cloudBackgroundImageRevision,
        cloudImageContext,
    ) {
        cloudBackgroundImageUri?.takeIf { isLocalBackgroundImageUri(it) }?.let { imageUri ->
            ImageRequest.Builder(cloudImageContext)
                .data(imageUri)
                .memoryCacheKey("$imageUri#library-cloud-background-$cloudBackgroundImageRevision")
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.DISABLED)
                .build()
        }
    }
    val libraryGlassEnabled = LiquidGlassSettings.enabled &&
        isLiquidGlassSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY)
    val savedTypeGlassEnabled = LiquidGlassSettings.enabled &&
        isLiquidGlassSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_SAVED_TYPE_FILTER)
    val savedSortGlassEnabled = LiquidGlassSettings.enabled &&
        isLiquidGlassSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER)
    val savedSearchGlassRecipe = remember(LiquidGlassSettings.surfaceOverrides) {
        liquidGlassSurfaceRecipe(
            LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER,
            LiquidGlassSettings.surfaceOverrides.forSurface(LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER),
        )
    }
    val cloudFiltersGlassEnabled = LiquidGlassSettings.enabled &&
        isLiquidGlassSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS)
    val cloudSearchGlassEnabled = LiquidGlassSettings.enabled &&
        isLiquidGlassSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_CLOUD_SEARCH)
    val calendarGlassEnabled = LiquidGlassSettings.enabled &&
        isLiquidGlassSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_CALENDAR)
    val hasSavedControls = sourceMode == LibraryViewMode.Saved &&
        uiState.isLoaded && uiState.sections.isNotEmpty()
    val anyLibraryGlassEnabled = libraryBackdropCaptureAllowed(
        screenActive = LocalScreenActive.current,
        captureRequired = libraryBackdropCaptureRequired(
            masterEnabled = LiquidGlassSettings.enabled,
            platformSupported = isLiquidGlassAvailable(),
            sourceMode = sourceMode,
            hasSavedControls = hasSavedControls,
            showReleaseCalendar = showReleaseCalendar,
            isSurfacePreferenceEnabled = ::isLiquidGlassSurfacePreferenceEnabled,
        ),
    )
    val shouldCaptureLibraryContentBackdrop = libraryBackdropCaptureAllowed(
        screenActive = LocalScreenActive.current,
        captureRequired = libraryContentBackdropCaptureRequired(
            masterEnabled = LiquidGlassSettings.enabled,
            platformSupported = isLiquidGlassAvailable(),
            sourceMode = sourceMode,
            hasSavedControls = hasSavedControls,
            showReleaseCalendar = showReleaseCalendar,
            isSurfacePreferenceEnabled = ::isLiquidGlassSurfacePreferenceEnabled,
        ),
    )
    val shouldCaptureLibraryBackdrop = libraryBackdropCaptureAllowed(
        screenActive = LocalScreenActive.current,
        captureRequired = libraryStaticBackdropCaptureRequired(
            masterEnabled = LiquidGlassSettings.enabled,
            platformSupported = isLiquidGlassAvailable(),
            sourceMode = sourceMode,
            isSurfacePreferenceEnabled = ::isLiquidGlassSurfacePreferenceEnabled,
        ),
    )

    // Each backdrop owns a GraphicsLayer. Only allocate it while the active Library mode has a
    // visible glass consumer; inactive screens and glass-disabled modes should hold no capture layer.
    val libraryBackdrop = if (shouldCaptureLibraryBackdrop) rememberNuvioBackdrop() else null
    val libraryContentBackdrop = if (shouldCaptureLibraryContentBackdrop) rememberNuvioBackdrop() else null
    val cloudBackgroundActive = libraryHeaderUsesArtworkBackdrop(
        sourceMode = sourceMode,
        artworkBackgroundActive = cloudBackgroundImageRequest != null,
    )
    val cloudHeaderBackdropActive = libraryHeaderUsesArtworkBackdrop(
        sourceMode = sourceMode,
        artworkBackgroundActive = cloudBackgroundActive || LocalDynamicArtworkBackgroundActive.current,
    )
    val cloudHeaderBackgroundBrush = remember(cloudHeaderBackdropActive) {
        if (cloudHeaderBackdropActive) {
            Brush.verticalGradient(
                colorStops = libraryCloudHeaderScrimColorStops().toTypedArray(),
            )
        } else {
            null
        }
    }
    val savedHeaderScrimEnabled = librarySavedHeaderUsesGlassScrim(
        sourceMode = sourceMode,
        librarySurfaceGlassEnabled = libraryGlassEnabled,
        savedTypeGlassEnabled = savedTypeGlassEnabled,
        savedSortGlassEnabled = savedSortGlassEnabled,
    )
    val savedHeaderBackground = MaterialTheme.colorScheme.background
    val savedHeaderScrimBrush = remember(
        savedHeaderScrimEnabled,
        savedHeaderBackground,
    ) {
        Brush.verticalGradient(
            colors = if (savedHeaderScrimEnabled) {
                listOf(
                    savedHeaderBackground.copy(alpha = 0.28f),
                    savedHeaderBackground.copy(alpha = 0.12f),
                    Color.Transparent,
                )
            } else {
                listOf(Color.Transparent, Color.Transparent)
            },
        )
    }

    CloudFixMatch.entry?.let { entry ->
        CloudFixMatchSheet(entry = entry, onDismiss = { CloudFixMatch.entry = null })
    }
    // FloatingNavigationBar owns the glass capsule and moving Jelly lens. Avoid
    // wrapping it in a second glass effect so the poster backdrop is sampled only once.
    val sourceSwitchGlassModifier = Modifier
    LaunchedEffect(sourceMode) {
        showLibraryActionsMenu = false
    }
    libraryPickDialogBatch?.takeIf(LibraryPickBatch::isCurrent)?.let { batch ->
        LibraryPickDialog(
            batch = batch,
            onOpen = { item -> if (batch.isCurrent()) currentLibraryPickPosterClick?.invoke(item) },
            onDismiss = { libraryPickDialogBatch = null },
        )
    }
    val sourceSwitchTrailingActions: @Composable RowScope.() -> Unit = {
        if (sourceMode == LibraryViewMode.Saved) {
            LibrarySavedSearchToggle(
                isExpanded = savedSearchExpanded,
                query = savedSearchQuery,
                onExpandedChange = updateSavedSearchExpanded,
                onCancelSearch = cancelSavedSearch,
            )
            LibraryListManagementButton { onCreate ->
                Box {
                    IconButton(
                        onClick = { showLibraryActionsMenu = true },
                        modifier = Modifier.size(48.dp).testTag("library_saved_more_actions"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(Res.string.compose_player_more_actions),
                            tint = liquidGlassIconTint(
                                LiquidGlassSurface.LIBRARY,
                                MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                    DropdownMenu(
                        expanded = showLibraryActionsMenu,
                        onDismissRequest = { showLibraryActionsMenu = false },
                        modifier = if (libraryGlassEnabled) {
                            Modifier.ambientLiquidGlass(
                                shape = RoundedCornerShape(18.dp),
                                tint = MaterialTheme.nuvio.colors.surface.copy(alpha = 0.38f),
                                fallback = MaterialTheme.nuvio.colors.surface.copy(alpha = 0.88f),
                                blurRadius = 20.dp,
                                refractionHeight = 0.dp,
                                refractionAmount = 0.dp,
                                withVibrancy = true,
                                withHighlight = true,
                                withShadow = true,
                            )
                        } else {
                            Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(MaterialTheme.nuvio.colors.surface)
                        },
                        shape = RoundedCornerShape(18.dp),
                        containerColor = Color.Transparent,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        if (onOpenEpisodeCalendar != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.calendar_episode_menu)) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.CalendarMonth, contentDescription = null)
                                },
                                onClick = {
                                    showLibraryActionsMenu = false
                                    onOpenEpisodeCalendar()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (onOpenEpisodeCalendar != null) Res.string.calendar_release_menu
                                        else Res.string.library_calendar_open,
                                    ),
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Rounded.CalendarMonth, contentDescription = null)
                            },
                            onClick = {
                                showLibraryActionsMenu = false
                                showReleaseCalendar = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.library_layout_display)) },
                            leadingIcon = {
                                Icon(Icons.Rounded.GridView, contentDescription = null)
                            },
                            onClick = {
                                showLibraryActionsMenu = false
                                showDisplayOptionsSheet = true
                            },
                        )
                        if (onCreate != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.library_create_list)) },
                                leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                                onClick = {
                                    showLibraryActionsMenu = false
                                    onCreate()
                                },
                            )
                        }
                        libraryPickMenuBatch?.takeIf(LibraryPickBatch::isCurrent)?.let { batch ->
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.library_pick_heading)) },
                                leadingIcon = { Icon(Icons.Default.Shuffle, contentDescription = null) },
                                onClick = {
                                    if (batch.isCurrent()) libraryPickDialogBatch = batch
                                    showLibraryActionsMenu = false
                                },
                                modifier = Modifier.testTag("library_pick_action"),
                            )
                        }
                    }
                }
            }
        }

        if (sourceMode == LibraryViewMode.Downloaded) {
            OpenDownloadsFolderButton()
            Box {
                IconButton(
                    onClick = { showLibraryActionsMenu = true },
                    modifier = Modifier.size(48.dp).testTag("library_downloaded_more_actions"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(Res.string.compose_player_more_actions),
                        tint = liquidGlassIconTint(
                            LiquidGlassSurface.LIBRARY,
                            MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
                DropdownMenu(
                    expanded = showLibraryActionsMenu,
                    onDismissRequest = { showLibraryActionsMenu = false },
                    modifier = if (libraryGlassEnabled) {
                        Modifier.ambientLiquidGlass(
                            shape = RoundedCornerShape(18.dp),
                            tint = MaterialTheme.nuvio.colors.surface.copy(alpha = 0.38f),
                            fallback = MaterialTheme.nuvio.colors.surface.copy(alpha = 0.88f),
                            blurRadius = 20.dp,
                            refractionHeight = 0.dp,
                            refractionAmount = 0.dp,
                            withVibrancy = true,
                            withHighlight = true,
                            withShadow = true,
                        )
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.nuvio.colors.surface)
                    },
                    shape = RoundedCornerShape(18.dp),
                    containerColor = Color.Transparent,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.library_layout_display)) },
                        leadingIcon = { Icon(Icons.Rounded.GridView, contentDescription = null) },
                        onClick = {
                            showLibraryActionsMenu = false
                            showDisplayOptionsSheet = true
                        },
                    )
                    if (downloadsUiState.activeItems.isNotEmpty()) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.downloads_show_active_queued)) },
                            leadingIcon = { Icon(Icons.Rounded.Schedule, contentDescription = null) },
                            onClick = {
                                showLibraryActionsMenu = false
                                showActiveQueuedDialog = true
                            },
                        )
                    }
                }
            }
        }

        if (sourceMode == LibraryViewMode.Cloud) {
            val cloudSearchLabel = stringResource(Res.string.cloud_library_search_label)
            val cancelSearchLabel = stringResource(Res.string.action_cancel)
            val focusManager = LocalFocusManager.current
            val searchActionLabel = libraryCloudSearchActionLabel(
                searchVisible = cloudSearchVisible,
                searchLabel = cloudSearchLabel,
                cancelLabel = cancelSearchLabel,
            )
            IconButton(
                onClick = {
                    if (cloudSearchVisible) {
                        cloudSearchQuery = ""
                        focusManager.clearFocus(force = true)
                    }
                    cloudSearchVisible = !cloudSearchVisible
                },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("library_cloud_search_toggle")
                    .semantics { contentDescription = searchActionLabel },
            ) {
                Icon(
                    imageVector = if (cloudSearchVisible) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (onDownloadsClick != null) {
            LibraryDownloadsButton(onClick = onDownloadsClick)
        }
    }
    Box(modifier = modifier.fillMaxSize()) {
        // Cloud has a dedicated black default backdrop, matching Studio; a custom local image
        // is drawn above it when present. Draw it even with Liquid Glass disabled.
        if (anyLibraryGlassEnabled || sourceMode == LibraryViewMode.Cloud) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        if (sourceMode == LibraryViewMode.Cloud) Color.Black
                        else MaterialTheme.colorScheme.background,
                    )
                    .then(libraryBackdrop?.let { Modifier.nuvioBackdropSource(it) } ?: Modifier),
            ) {
                if (cloudBackgroundActive) {
                    cloudBackgroundImageRequest?.let { request ->
                        AsyncImage(
                            model = request,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }
            }
        }
        CompositionLocalProvider(
            // Saved pinned glass controls sample the scrolling content beneath them; other modes
            // retain the static screen backdrop. The release calendar uses its own scoped capture.
            LocalLiquidGlassBackdrop provides if (
                libraryRootPinnedChromeUsesContentBackdrop(
                    sourceMode = sourceMode,
                    librarySurfaceGlassEnabled = libraryGlassEnabled,
                    savedTypeGlassEnabled = savedTypeGlassEnabled,
                    savedSortGlassEnabled = savedSortGlassEnabled,
                )
            ) libraryContentBackdrop else if (shouldCaptureLibraryBackdrop) libraryBackdrop else null,
            LocalDynamicArtworkBackgroundActive provides (
                LocalDynamicArtworkBackgroundActive.current || cloudBackgroundActive
            ),
        ) {
    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxWidth()) {
            androidx.compose.foundation.layout.Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(LocalVerticalBarPadding.current),
            ) {
                NuvioScreenHeader(
                    title = when (sourceMode) {
                        LibraryViewMode.Saved -> when (uiState.sourceMode) {
                            LibrarySourceMode.LOCAL -> stringResource(Res.string.library_title)
                            LibrarySourceMode.TRAKT -> "Trakt"
                            LibrarySourceMode.SIMKL -> "Simkl"
                            LibrarySourceMode.MDBLIST -> "MDBList"
                            LibrarySourceMode.ANILIST -> "AniList"
                            LibrarySourceMode.WETRAKR -> "WeTrakr"
                            LibrarySourceMode.PUBLICMETADB -> "PublicMetaDB"
                        }
                        LibraryViewMode.Downloaded -> stringResource(Res.string.compose_settings_root_downloads_title)
                        else -> stringResource(Res.string.library_title)
                    },
                    // Keep artwork edge-to-edge, but constrain the Saved fade to the title
                    // header itself so it cannot paint over the Saved/Cloud source-switch pill.
                    modifier = if (
                        savedHeaderScrimEnabled && libraryTitleHeaderNeedsOpaqueBackground(sourceMode)
                    ) {
                        Modifier.background(MaterialTheme.colorScheme.background)
                    } else {
                        Modifier
                    },
                    backgroundBrushOverride = when {
                        cloudHeaderBackdropActive -> cloudHeaderBackgroundBrush
                        savedHeaderScrimEnabled -> savedHeaderScrimBrush
                        else -> null
                    },
                    backgroundBrushBottomInset = librarySavedHeaderScrimBottomInset(savedHeaderScrimEnabled),
                    contentHorizontalPadding = 16.dp,
                    bottomContentPadding = if (sourceMode == LibraryViewMode.Saved) 0.dp else NuvioTokens.Space.s4,
                    titleStyle = libraryHeaderTitleStyle(MaterialTheme.nuvioTypeScale),
                    actions = sourceSwitchTrailingActions,
                )
                if (librarySourceSwitchSlot(sourceMode) == LibrarySourceSwitchSlot.STANDARD_HEADER) {
                    Spacer(modifier = Modifier.height(4.dp))
                    CompositionLocalProvider(
                        LocalLiquidGlassBackdrop provides if (shouldCaptureLibraryBackdrop) libraryBackdrop else null,
                    ) {
                        LibrarySourceSwitch(
                            selectedMode = sourceMode,
                            showServers = hasServers,
                            onModeSelected = LibraryDisplaySettingsRepository::setViewMode,
                            modifier = sourceSwitchGlassModifier,
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }

        LibraryPinnedChromeViewport(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            chrome = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (librarySourceSwitchSlot(sourceMode) == LibrarySourceSwitchSlot.SAVED_PINNED_OVERLAY) {
                        CompositionLocalProvider(
                            LocalLiquidGlassBackdrop provides if (
                                libraryPinnedChromeUsesContentBackdrop(
                                    sourceMode = sourceMode,
                                    glassEnabled = libraryGlassEnabled,
                                )
                            ) libraryContentBackdrop else libraryBackdrop,
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .zIndex(1f),
                            ) {
                                LibrarySourceSwitch(
                                    selectedMode = sourceMode,
                                    showServers = hasServers,
                                    onModeSelected = LibraryDisplaySettingsRepository::setViewMode,
                                    modifier = Modifier.padding(top = 4.dp).then(sourceSwitchGlassModifier),
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                            }
                        }
                    }
                    if (hasSavedControls) {
                        Spacer(modifier = Modifier.height(8.dp))
                        val savedControlsGlassTextEnabled = savedTypeGlassEnabled || savedSortGlassEnabled
                        CompositionLocalProvider(
                            LocalLiquidGlassBackdrop provides if (
                                libraryPinnedChromeUsesContentBackdrop(
                                    sourceMode = sourceMode,
                                    glassEnabled = savedTypeGlassEnabled || savedSortGlassEnabled,
                                )
                            ) libraryContentBackdrop else libraryBackdrop,
                        ) {
                            LiquidGlassTextContrastScope(enabled = savedControlsGlassTextEnabled) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .zIndex(2f),
                                ) {
                                    // Keep the overlay hit target without painting a full-width black bar.
                                    Box(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .nuvioConsumePointerEvents(),
                                    )
                                    LibrarySavedControls(
                                        layoutMode = displaySettings.layoutMode,
                                        sourceMode = uiState.sourceMode,
                                        sortOption = effectiveSortOption,
                                        verticalProjection = verticalProjection,
                                        searchQuery = savedSearchQuery,
                                        onSearchQueryChange = { savedSearchQuery = it },
                                        searchExpanded = savedSearchExpanded,
                                        onSectionSelected = { sectionKey ->
                                            LibraryDisplaySettingsRepository.setSelectedSection(sectionKey)
                                        },
                                        onTypeSelected = LibraryDisplaySettingsRepository::setSelectedType,
                                        onSortSelected = LibraryDisplaySettingsRepository::setSortOption,
                                        watchedFilter = libraryWatchedFilter,
                                        onGenreSelected = { libraryGenre = it },
                                        onYearSelected = { libraryYear = it },
                                        onWatchedFilterSelected = { libraryWatchedFilterName = it.name },
                                        showClearFilters = savedHasOtherActiveFilters,
                                        onClearFilters = clearSavedFilters,
                                        typeGlassSurface = LiquidGlassSurface.LIBRARY_SAVED_TYPE_FILTER,
                                        sortGlassSurface = LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER,
                                        searchGlassRecipe = savedSearchGlassRecipe,
                                        searchGlassEnabled = savedSortGlassEnabled,
                                        modifier = Modifier
                                            .onSizeChanged { size -> savedControlsMeasuredHeightPx = size.height }
                                            .padding(horizontal = 16.dp)
                                            .padding(top = 8.dp, bottom = 14.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            },
            content = { chromeTopInset, viewportWidth ->
                val gridColumns = rememberPosterGridColumnCount(
                    availableWidth = viewportWidth.coerceAtMost(LIBRARY_POSTER_GRID_MAX_CONTENT_WIDTH),
                    fontScale = density.fontScale,
                    dense = displaySettings.gridDensity == LibraryGridDensity.DENSE,
                )
                SideEffect { libraryGridColumns = gridColumns }
                Box(Modifier.fillMaxSize()) {
                NuvioScreen(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(end = 0.dp)
                        .then(
                            libraryContentBackdrop?.let { Modifier.nuvioBackdropSource(it) } ?: Modifier,
                        ),
                    horizontalPadding = 0.dp,
                    // The pinned chrome is measured in the same layout pass as this viewport.
                    topPadding = if (sourceMode == LibraryViewMode.Saved) chromeTopInset else 0.dp,
                    transparentBackground = sourceMode == LibraryViewMode.Saved && anyLibraryGlassEnabled,
                    listState = activeScrollState,
                    autoHidesNativeTabBar = true,
                ) {
    
                if (sourceMode == LibraryViewMode.Cloud) {
                    cloudLibraryContent(
                        uiState = cloudUiState,
                        artworkBackgroundActive = cloudBackgroundActive,
                        cloudFiltersGlassEnabled = cloudFiltersGlassEnabled,
                        cloudSearchGlassEnabled = cloudSearchGlassEnabled,
                        selectedProviderId = selectedProviderId,
                        selectedType = selectedType,
                        selectedCloudItemKey = effectiveSelectedCloudItemKey,
                        searchQuery = cloudSearchQuery,
                        searchVisible = cloudSearchVisible,
                        onSearchQueryChange = {
                            restoreCloudResultsPosition = false
                            cloudSearchQuery = it
                            selectedCloudItemKey = null
                        },
                        onProviderSelected = {
                            restoreCloudResultsPosition = false
                            selectedProviderId = it
                            selectedTypeName = null
                            selectedCloudItemKey = null
                        },
                        onTypeSelected = {
                            restoreCloudResultsPosition = false
                            selectedTypeName = it?.name
                            selectedCloudItemKey = null
                        },
                        onItemSelected = { item ->
                            val playableFiles = item.playableFiles
                            when {
                                playableFiles.size == 1 -> onCloudFilePlay?.invoke(item, playableFiles.first())
                                playableFiles.size > 1 -> {
                                    cloudResultsReturnIndex = activeScrollState.firstVisibleItemIndex
                                    cloudResultsReturnOffset = activeScrollState.firstVisibleItemScrollOffset
                                    restoreCloudResultsPosition = false
                                    selectedCloudItemKey = item.stableKey
                                }
                            }
                        },
                        onFileSelected = { item, file -> onCloudFilePlay?.invoke(item, file) },
                        onBackToItems = {
                            restoreCloudResultsPosition = true
                            selectedCloudItemKey = null
                        },
                        onRefresh = { CloudLibraryRepository.refresh() },
                        onConnectCloudClick = onConnectCloudClick,
                        onConnectTorboxApiKeyClick = if (torboxConnected) null else {
                            { showTorboxConnectDialog = true }
                        },
                    )
                } else if (sourceMode == LibraryViewMode.Servers) {
                    serverLibraryContent(
                        shelves = serverShelves,
                        watchedKeys = watchedUiState.watchedKeys,
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                        onCatalogClick = onCatalogClick,
                        onPosterClick = onPreviewClick,
                        onPosterLongClick = onPreviewLongClick,
                        onRetry = { retryRef ->
                            val currentShelves = serverShelves.orEmpty()
                            val targetShelf = currentShelves.firstOrNull { shelf ->
                                shelf.ref.connection.id == retryRef.connection.id &&
                                    shelf.ref.library.id == retryRef.library.id
                            }
                            val retryKey = libraryServerShelfKey(retryRef, "retry")
                            if (
                                targetShelf != null &&
                                !targetShelf.isLoading &&
                                serverShelfRetryJobs[retryKey]?.isActive != true
                            ) {
                                serverShelves = markServerShelfLoading(currentShelves, retryRef)
                                val revisionAtStart = serversUiState.revision
                                val retryJob = coroutineScope.launch(start = CoroutineStart.LAZY) {
                                    try {
                                        val updatedShelf = loadServerShelf(retryRef)
                                        if (ServerRepository.uiState.value.revision == revisionAtStart) {
                                            serverShelves = serverShelves?.let { shelves ->
                                                replaceServerShelf(shelves, updatedShelf)
                                            }
                                        }
                                    } finally {
                                        val completedJob = currentCoroutineContext()[Job]
                                        if (serverShelfRetryJobs[retryKey] === completedJob) {
                                            serverShelfRetryJobs.remove(retryKey)
                                        }
                                    }
                                }
                                serverShelfRetryJobs[retryKey] = retryJob
                                retryJob.start()
                            }
                        },
                    )
                } else {
                    if (
                        sourceMode == LibraryViewMode.Downloaded &&
                        (downloadedProjection.activeEntries.isNotEmpty() || displayedModeSections.isNotEmpty())
                    ) {
                        item(key = "library-downloads-summary", contentType = "library_download_summary") {
                            LibraryDownloadedSummary(
                                completedTitleCount = displayedModeSections.sumOf { section -> section.items.size },
                                unfinishedTitleCount = downloadedProjection.activeEntries.size,
                                customLocationSelected = !downloadLocationUri.isNullOrBlank(),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        item(key = "library-downloads-storage-usage", contentType = "library_download_storage") {
                            DeviceStorageBar(
                                appDownloadsBytes = downloadedLibraryStorageBytes(downloadsUiState.items),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }
                    }
                    if (sourceMode == LibraryViewMode.Downloaded && downloadedProjection.activeEntries.isNotEmpty()) {
                        item(key = "library-downloads-active-heading", contentType = "library_section_header") {
                            Text(
                                text = stringResource(Res.string.downloads_section_active),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        item(key = "library-downloads-active-shelf", contentType = "library_download_shelf") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                downloadedProjection.activeEntries.forEach { entry ->
                                    ActiveDownloadPosterCard(
                                        item = entry.activeCard,
                                        posterPattern = effectivePosterPattern,
                                        onClick = { effectivePosterClick?.invoke(entry.libraryItem) },
                                        onTogglePause = { onActiveDownloadTogglePause(entry.activeCard) },
                                        onRetry = { onActiveDownloadRetry(entry.activeCard) },
                                    )
                                }
                            }
                        }
                    }
                    if (sourceMode == LibraryViewMode.Downloaded && displayedModeSections.isNotEmpty()) {
                        item(key = "library-downloads-completed-heading", contentType = "library_section_header") {
                            Text(
                                text = stringResource(Res.string.downloads_section_downloaded),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    when {
                        sourceMode == LibraryViewMode.Saved && (!uiState.isLoaded || (uiState.isLoading && uiState.sections.isEmpty())) -> {
                            when (displaySettings.layoutMode) {
                                LibraryLayoutMode.VERTICAL -> libraryVerticalSkeletonItems(gridColumns)
                                LibraryLayoutMode.LIST -> libraryListSkeletonItems(displaySettings.listDensity)
                                LibraryLayoutMode.HORIZONTAL -> {
                                    items(count = 3, key = { "library-horizontal-skeleton:$it" }, contentType = { "library_skeleton_row" }) {
                                        HomeSkeletonRow(modifier = Modifier.padding(horizontal = 16.dp))
                                    }
                                }
                            }
                        }
    
                        sourceMode == LibraryViewMode.Saved &&
                            (!uiState.errorMessage.isNullOrBlank() || uiState.storedDataCorrupted) &&
                            uiState.sections.isEmpty() -> {
                            item(key = "library-load-error", contentType = "library_empty_state") {
                                if (networkStatusUiState.isOfflineLike && !uiState.storedDataCorrupted) {
                                    NuvioNetworkOfflineCard(
                                        condition = networkStatusUiState.condition,
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        onRetry = retryLibraryLoad,
                                    )
                                } else {
                                    HomeEmptyStateCard(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        title = when (uiState.sourceMode) {
                                            LibrarySourceMode.LOCAL -> stringResource(Res.string.library_load_failed)
                                            LibrarySourceMode.TRAKT -> stringResource(Res.string.library_trakt_load_failed)
                                            LibrarySourceMode.SIMKL -> stringResource(Res.string.library_simkl_load_failed)
                                            LibrarySourceMode.MDBLIST -> stringResource(Res.string.library_mdblist_load_failed)
                                            LibrarySourceMode.ANILIST -> stringResource(Res.string.library_anilist_load_failed)
                                            LibrarySourceMode.WETRAKR -> stringResource(Res.string.library_wetrakr_load_failed)
                                            LibrarySourceMode.PUBLICMETADB -> stringResource(Res.string.library_publicmetadb_load_failed)
                                        },
                                        message = if (uiState.storedDataCorrupted) {
                                            stringResource(Res.string.library_storage_corrupted_message)
                                        } else {
                                            uiState.errorMessage.orEmpty()
                                        },
                                        actionLabel = stringResource(Res.string.action_retry),
                                        onActionClick = retryLibraryLoad,
                                    )
                                }
                            }
                        }
    
                        sourceMode == LibraryViewMode.Downloaded && displayedModeSections.isEmpty() &&
                            downloadedProjection.activeEntries.isNotEmpty() -> Unit
    
                        sourceMode == LibraryViewMode.Saved && savedHasNoMatchingResults -> {
                            item(key = "library-saved-no-matches", contentType = "library_empty_state") {
                                HomeEmptyStateCard(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    title = stringResource(Res.string.library_saved_no_results_title),
                                    message = if (savedSearchQuery.isNotBlank()) {
                                        stringResource(Res.string.library_saved_no_results_search_message, savedSearchQuery.trim())
                                    } else {
                                        stringResource(Res.string.library_saved_no_results_filters_message)
                                    },
                                    actionLabel = stringResource(
                                        if (clearSavedSearchOnly) Res.string.library_saved_clear_search
                                        else Res.string.library_saved_clear_filters,
                                    ),
                                    onActionClick = if (clearSavedSearchOnly) {
                                        { savedSearchQuery = "" }
                                    } else {
                                        clearSavedFilters
                                    },
                                )
                            }
                        }

                        displayedModeSections.isEmpty() -> {
                            item(key = "library-empty", contentType = "library_empty_state") {
                                HomeEmptyStateCard(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    title = if (sourceMode == LibraryViewMode.Downloaded) {
                                        stringResource(Res.string.downloads_empty_library_title)
                                    } else {
                                        libraryEmptyTitle(uiState.sourceMode)
                                    },
                                    message = if (sourceMode == LibraryViewMode.Downloaded) {
                                        stringResource(Res.string.downloads_empty_library_message)
                                    } else {
                                        libraryEmptyMessage(uiState.sourceMode)
                                    },
                                )
                            }
                        }
    
                        else -> {
                            when (displaySettings.layoutMode) {
                                LibraryLayoutMode.HORIZONTAL -> librarySections(
                                    displaySections = librarySectionsDisplay,
                                    releaseInfoFor = releaseInfoFor,
                                    watchedKeys = watchedUiState.watchedKeys,
                                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                                    sortOption = effectiveSortOption,
                                    posterPattern = effectivePosterPattern,
                                    onPosterClick = effectivePosterClick,
                                    onSectionViewAllClick = if (sourceMode == LibraryViewMode.Downloaded) null else onSectionViewAllClick,
                                    onPosterLongClick = effectivePosterLongClick,
                                    onDisintegrated = disintegration::onExited,
                                    activeDownloadItemFor = activeDownloadItemFor,
                                    onActiveDownloadTogglePause = onActiveDownloadTogglePause,
                                    onActiveDownloadRetry = onActiveDownloadRetry,
                                    onShelfStateChanged = onHorizontalShelfStateChanged,
                                )
                                LibraryLayoutMode.VERTICAL -> libraryVerticalContent(
                                    projection = verticalProjection,
                                    columns = gridColumns,
                                    releaseInfoFor = releaseInfoFor,
                                    watchedKeys = watchedUiState.watchedKeys,
                                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                                    posterPattern = effectivePosterPattern,
                                    onPosterClick = effectivePosterClick,
                                    onPosterLongClick = effectivePosterLongClick,
                                    activeDownloadItemFor = activeDownloadItemFor,
                                    onActiveDownloadTogglePause = onActiveDownloadTogglePause,
                                    onActiveDownloadRetry = onActiveDownloadRetry,
                                )
                                LibraryLayoutMode.LIST -> libraryListContent(
                                    projection = verticalProjection,
                                    releaseInfoFor = releaseInfoFor,
                                    watchedKeys = watchedUiState.watchedKeys,
                                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                                    posterPattern = effectivePosterPattern,
                                    onPosterClick = effectivePosterClick,
                                    onPosterLongClick = effectivePosterLongClick,
                                    activeDownloadItemFor = activeDownloadItemFor,
                                    onActiveDownloadTogglePause = onActiveDownloadTogglePause,
                                    onActiveDownloadRetry = onActiveDownloadRetry,
                                    density = displaySettings.listDensity,
                                )
                            }
                        }
                    }
                }
            }
                }
            },
        )
    }
        }
    if (showReleaseCalendar) {
        // Calendar data warming stays eager; artwork decoration belongs to the dialog
        // that actually consumes it. Build the completion index only when artwork
        // can be blurred; with blur disabled (the default), it cannot affect the result.
        val useEpisodeThumbnailsInCalendar = continueWatchingPreferences.useEpisodeThumbnails
        val blurCalendarArtwork = continueWatchingPreferences.blurNextUp
        val canBlurCalendarArtwork = blurCalendarArtwork && remember(
            releaseCalendarEvents,
            useEpisodeThumbnailsInCalendar,
        ) {
            releaseCalendarEvents.any { event ->
                shouldBlurLibraryCalendarArtwork(
                    event = event,
                    blurUnwatchedEpisodes = true,
                    useEpisodeThumbnails = useEpisodeThumbnailsInCalendar,
                    isWatched = false,
                )
            }
        }
        val calendarWatchedKeys = if (canBlurCalendarArtwork) watchedUiState.watchedKeys else emptySet()
        val completedCalendarEpisodeKeys = if (canBlurCalendarArtwork) {
            remember(watchProgressUiState.entries) {
                completedLibraryCalendarEpisodeKeys(watchProgressUiState.entries)
            }
        } else {
            emptySet()
        }
        val releaseCalendarDisplayEvents = remember(
            releaseCalendarEvents,
            useEpisodeThumbnailsInCalendar,
            blurCalendarArtwork,
            calendarWatchedKeys,
            completedCalendarEpisodeKeys,
        ) {
            projectLibraryCalendarDisplayEvents(
                events = releaseCalendarEvents,
                useEpisodeThumbnails = useEpisodeThumbnailsInCalendar,
                blurUnwatchedEpisodes = blurCalendarArtwork,
                watchedKeys = calendarWatchedKeys,
                completedEpisodeKeys = lazyOf(completedCalendarEpisodeKeys),
            )
        }
        // Dialog is outside the main Library provider. Supply captured content explicitly so
        // runtime glass samples the Library beneath it instead of falling back to a solid tint.
        CompositionLocalProvider(
            LocalLiquidGlassBackdrop provides if (
                shouldUseLibraryContentBackdropForCalendar(sourceMode, calendarGlassEnabled)
            ) {
                libraryContentBackdrop
            } else {
                null
            },
        ) {
            LibraryReleaseCalendarPanel(
                events = releaseCalendarDisplayEvents,
                isLoading = releaseCalendarLoading,
                onDismiss = { showReleaseCalendar = false },
                onPosterClick = onPosterClick,
                onCalendarEpisodeClick = onCalendarEpisodeClick,
                onMonthRequested = { month ->
                    coroutineScope.launch {
                        LibraryReleaseCalendarCache.ensureMonth(uiState.items, month.key)
                    }
                },
                failedSeriesCount = releaseCalendarFailedSeriesCount,
                onRefresh = {
                    coroutineScope.launch {
                        LibraryReleaseCalendarCache.forceRefresh(uiState.items)
                    }
                },
                onRetryFailed = {
                    coroutineScope.launch {
                        LibraryReleaseCalendarCache.retryFailed(uiState.items)
                    }
                },
            )
        }
    }

    if (showTorboxConnectDialog) {
        TorboxCloudConnectDialog(
            onDismiss = { showTorboxConnectDialog = false },
            onConnected = { selectedCloudItemKey = null },
        )
    }

    if (showActiveQueuedDialog) {
        DownloadsQueueDialog(
            onDismissRequest = { showActiveQueuedDialog = false },
            onOpenDownload = onOpenDownload,
        )
    }

    if (showDisplayOptionsSheet) {
        LibraryDisplayOptionsSheet(
            layoutMode = displaySettings.layoutMode,
            onLayoutModeSelected = LibraryDisplaySettingsRepository::setLayoutMode,
            listDensity = displaySettings.listDensity,
            onListDensitySelected = LibraryDisplaySettingsRepository::setListDensity,
            gridDensity = displaySettings.gridDensity,
            onGridDensitySelected = LibraryDisplaySettingsRepository::setGridDensity,
            onDismiss = { showDisplayOptionsSheet = false },
        )
    }

    val pendingDeletionIds = downloadPendingDeletionIds
    if (!pendingDeletionIds.isNullOrEmpty()) {
        DownloadDeleteConfirmation(
            count = pendingDeletionIds.size,
            onConfirm = {
                DownloadsRepository.cancelDownloads(pendingDeletionIds)
                downloadPendingDeletionIds = null
            },
            onDismiss = { downloadPendingDeletionIds = null },
        )
    }
}

}
