package com.nuvio.app.features.library

import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import com.nuvio.app.features.downloads.DownloadsQueueDialog
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.DownloadsSettingsRepository
import com.nuvio.app.features.downloads.DeviceStorageBar
import com.nuvio.app.features.downloads.DownloadDeleteConfirmation
import com.nuvio.app.features.downloads.OpenDownloadsFolderButton
import com.nuvio.app.features.downloads.formatDownloadPercent
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.nuvio.app.core.i18n.localizedMonthName
import com.nuvio.app.core.i18n.localizedShortMonthName
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.shouldDrawNuvioInputFieldOutline
import com.nuvio.app.core.ui.glass.LiquidGlassSettings
import com.nuvio.app.core.ui.glass.isLiquidGlassBackdropReady
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceGroup
import com.nuvio.app.core.ui.glass.LiquidGlassTextContrastScope
import com.nuvio.app.core.ui.glass.LocalLiquidGlassBackdrop
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfaceEffectivelyEnabled
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfacePreferenceEnabled
import com.nuvio.app.core.ui.glass.liquidGlassForSurface
import com.nuvio.app.core.ui.glass.liquidGlassShape
import com.nuvio.app.core.ui.glass.liquidGlassIconTint
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import com.nuvio.app.core.i18n.localizedByteUnit
import com.nuvio.app.core.format.resolveReleaseInfoForDisplay
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.ui.DisintegratingContainer
import com.nuvio.app.core.ui.DisintegrationRequest
import com.nuvio.app.core.ui.NuvioDropdownChip
import com.nuvio.app.core.ui.NuvioDropdownOption
import com.nuvio.app.core.ui.NuvioNativeLiquidGlassSegmentedControl
import com.nuvio.app.core.ui.NuvioNativeLiquidGlassSearchField
import com.nuvio.app.core.ui.isNativeLiquidGlassControlsAvailable
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioNetworkOfflineCard
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.LocalNuvioThemeTokens
import com.nuvio.app.core.ui.LocalDynamicArtworkBackgroundActive
import com.nuvio.app.core.ui.shimmer
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.NuvioViewAllPillSize
import com.nuvio.app.core.ui.ScopedDisintegrationTracker
import com.nuvio.app.core.ui.nuvioConsumePointerEvents
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.nuvioHorizontalScrollBleed
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.cloud.CloudLibraryUiState
import com.nuvio.app.features.cloud.cloudLibraryHasActiveFilters
import com.nuvio.app.features.cloud.clearCloudLibraryFilters
import com.nuvio.app.features.cloud.effectiveCloudLibraryProviderId
import com.nuvio.app.features.cloud.findCloudLibraryItemByKey
import com.nuvio.app.features.cloud.projectCloudLibraryItems
import com.nuvio.app.features.cloud.reconcileCloudLibrarySelectedItemKey
import com.nuvio.app.features.cloud.TorboxCloudConnectDialog
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.features.settings.isLocalBackgroundImageUri
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import com.nuvio.app.features.servers.ServerRepository
import com.nuvio.app.features.home.components.HomePosterCard
import com.nuvio.app.features.home.components.HomeSkeletonRow
import com.nuvio.app.features.home.components.rememberPosterGridColumnCount
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tracking.TrackingRefreshIntent
import com.nuvio.app.features.watched.WatchedClock
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.AddonsUiState
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.hasPendingEnabledManifests
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.nuvio.app.core.poster.CustomPosterScreen
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.withCustomPosterUrl
import com.nuvio.app.core.ui.rememberScreenActiveInfiniteFloat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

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

/**
 * Keep the Library source row aligned with Search's field height: the iOS native search field is
 * 48 dp, while the Compose OutlinedTextField uses Material 3's minimum height.
 */
internal fun librarySourceSwitchMinimumHeight(nativeSegmentedControlEnabled: Boolean): Dp =
    if (nativeSegmentedControlEnabled) 48.dp else OutlinedTextFieldDefaults.MinHeight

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
                isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_CLOUD_SEARCH) ||
                isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_CLOUD_CARDS)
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
            isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_CLOUD_SEARCH) ||
            isSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_CLOUD_CARDS)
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
    val cloudSettings by remember {
        DebridSettingsRepository.ensureLoaded()
        DebridSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchedUiState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    val fullyWatchedSeriesKeys by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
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
    val releaseCalendarCacheState by LibraryReleaseCalendarCache.state.collectAsStateWithLifecycle()
    val releaseCalendarCacheKey = remember(uiState.items) {
        LibraryReleaseCalendarCache.cacheKeyFor(uiState.items)
    }
    val fallbackCalendarEvents = remember(uiState.items) {
        buildLibraryReleaseCalendarFallbackEvents(uiState.items)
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
    val currentModeSections = remember(sourceMode, uiState.sections, uiState.items, downloadsUiState.items) {
        if (sourceMode == LibraryViewMode.Downloaded) {
            buildDownloadedSections(
                savedSections = uiState.sections,
                savedItems = uiState.items,
                downloadItems = downloadsUiState.items,
                offlineMetadataFor = DownloadsRepository::getOfflineMetadata,
            )
        } else {
            uiState.sections
        }
    }
    val downloadsByContentKey = remember(sourceMode, downloadsUiState.items) {
        if (sourceMode == LibraryViewMode.Downloaded) {
            emptyMap()
        } else {
            downloadsUiState.items.groupBy(::downloadedLibraryContentKey)
        }
    }
    val downloadedProjection = remember(sourceMode, currentModeSections, downloadsUiState.items) {
        if (sourceMode == LibraryViewMode.Downloaded) {
            projectDownloadedLibrary(currentModeSections, downloadsUiState.items)
        } else {
            DownloadedLibraryProjection(emptyList(), currentModeSections)
        }
    }
    val displayedModeSections = if (sourceMode == LibraryViewMode.Downloaded) {
        downloadedProjection.completedSections
    } else {
        currentModeSections
    }
    val orderListKeys = if (!sourceMode.showsLibrarySections) emptyList() else {
        if (displaySettings.layoutMode == LibraryLayoutMode.HORIZONTAL) displayedModeSections.map { it.type }
        else listOfNotNull(displayedModeSections.firstOrNull { it.type == displaySettings.selectedSectionKey }?.type
            ?: displayedModeSections.firstOrNull()?.type)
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
    val verticalProjection = remember(
        displayedModeSections,
        uiState.sourceMode,
        activeSavedSearchQuery,
        libraryGenre,
        libraryYear,
        libraryWatchedFilter,
        watchedUiState.watchedKeys,
        fullyWatchedSeriesKeys,
        displaySettings,
        sourceMode,
        providerOrders,
    ) {
        if (sourceMode.showsLibrarySections && libraryLayoutUsesFacetedControls(displaySettings.layoutMode)) {
            buildLibraryVerticalProjection(
                sections = displayedModeSections,
                sourceMode = uiState.sourceMode,
                selectedSectionKey = displaySettings.selectedSectionKey,
                selectedType = displaySettings.selectedType,
                sortOption = visibleSortOption,
                providerOrders = providerOrders.ranks,
                selectedGenre = libraryGenre,
                selectedYear = libraryYear,
                watchedFilter = libraryWatchedFilter,
                searchQuery = activeSavedSearchQuery,
                isWatched = { item ->
                    WatchingState.isPosterWatched(
                        watchedKeys = watchedUiState.watchedKeys,
                        item = item.toMetaPreview(),
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    )
                },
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
        else activeDownloadShelfItem(item, downloadsByContentKey[downloadedLibraryContentKey(item)].orEmpty())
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

    ScreenActivityEffect(sourceMode, cloudSettings.cloudLibraryEnabled, cloudSettings.providerApiKeys) { screenActive ->
        if (screenActive && sourceMode == LibraryViewMode.Cloud) {
            CloudLibraryRepository.ensureLoaded()
            selectedCloudItemKey = null
        }
    }

    ScreenActivityEffect(uiState.items, profileState) { screenActive ->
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
        val requestedKeys = mutableSetOf<String>()
        snapshotFlow {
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
            visibleSectionKeys to visibleHorizontalItemKeys
        }.collect { (visibleKeys, visibleHorizontalItemKeys) ->
            val candidates = libraryVisibleMetadataItems(
                layoutMode = displaySettings.layoutMode,
                visibleItemKeys = visibleKeys,
                columns = libraryGridColumns,
                sections = horizontalSectionsForDisplay,
                projection = verticalProjection,
                projectionEntryIndexes = verticalProjectionEntryIndexes,
                horizontalVisibleItemKeys = visibleHorizontalItemKeys,
                previewLimit = LIBRARY_SECTION_PREVIEW_LIMIT,
            )
            retainVisibleMetadataRequestKeys(requestedKeys, candidates)
            val missingItems = candidates.filter { item ->
                val key = item.libraryReleaseInfoKey()
                item.releaseInfo.isNullOrBlank() && key !in hydratedReleaseInfo && requestedKeys.add(key)
            }
            missingItems.chunked(4).forEach { chunk ->
                val resolved = kotlinx.coroutines.coroutineScope {
                    chunk.map { item ->
                        async {
                            val peeked = MetaDetailsRepository.peek(item.type, item.id)
                                ?.releaseInfo?.trim()?.takeIf(String::isNotBlank)
                            val fetched = if (peeked != null) peeked else try {
                                MetaDetailsRepository.fetch(item.type, item.id)
                                    ?.releaseInfo?.trim()?.takeIf(String::isNotBlank)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Throwable) {
                                null
                            }
                            fetched?.let { item.libraryReleaseInfoKey() to it }
                        }
                    }.awaitAll().filterNotNull().toMap()
                }
                if (resolved.isNotEmpty()) hydratedReleaseInfo = hydratedReleaseInfo + resolved
            }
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
    val cloudFiltersGlassEnabled = LiquidGlassSettings.enabled &&
        isLiquidGlassSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS)
    val cloudSearchGlassEnabled = LiquidGlassSettings.enabled &&
        isLiquidGlassSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_CLOUD_SEARCH)
    val cloudCardsGlassEnabled = LiquidGlassSettings.enabled &&
        isLiquidGlassSurfacePreferenceEnabled(LiquidGlassSurface.LIBRARY_CLOUD_CARDS)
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
    val sourceSwitchActionsHeight = 48.dp
    val hasSourceSwitchActions = sourceMode == LibraryViewMode.Saved ||
        sourceMode == LibraryViewMode.Cloud ||
        onDownloadsClick != null
    val sourceSwitchGlassModifier = Modifier
        .padding(horizontal = 16.dp)
        .then(
            if (libraryGlassEnabled) {
                val shape = liquidGlassShape(LiquidGlassSurface.LIBRARY, RoundedCornerShape(50.dp))
                Modifier.liquidGlassForSurface(
                    surface = LiquidGlassSurface.LIBRARY,
                    shape = shape,
                    // Keep the pill translucent so scrolling poster artwork remains visible behind it.
                    tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.22f),
                    fallback = MaterialTheme.nuvio.colors.surfaceCard,
                    blurRadius = 12.dp,
                    refractionHeight = 6.dp,
                    refractionAmount = 9.dp,
                ).border(
                    BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)),
                    shape,
                )
            } else {
                Modifier
            },
        )
    val sourceSwitchTrailingActions: @Composable RowScope.() -> Unit = {
        if (sourceMode == LibraryViewMode.Saved) {
            LibrarySavedSearchToggle(
                isExpanded = savedSearchExpanded,
                query = savedSearchQuery,
                onExpandedChange = updateSavedSearchExpanded,
            )
            LibraryListManagementButton()
            val targetLayout = nextLibraryLayoutMode(displaySettings.layoutMode)
            IconButton(
                onClick = {
                    LibraryDisplaySettingsRepository.setLayoutMode(targetLayout)
                },
            ) {
                Crossfade(
                    targetState = targetLayout,
                    animationSpec = tween(durationMillis = 140),
                    label = "libraryLayoutAction",
                ) { animatedTargetLayout ->
                    Icon(
                        imageVector = when (animatedTargetLayout) {
                            LibraryLayoutMode.HORIZONTAL -> Icons.Rounded.ViewAgenda
                            LibraryLayoutMode.VERTICAL -> Icons.Rounded.GridView
                            LibraryLayoutMode.LIST -> Icons.AutoMirrored.Rounded.ListAlt
                        },
                        contentDescription = stringResource(
                            when (animatedTargetLayout) {
                                LibraryLayoutMode.HORIZONTAL -> Res.string.library_layout_show_horizontal
                                LibraryLayoutMode.VERTICAL -> Res.string.library_layout_show_vertical
                                LibraryLayoutMode.LIST -> Res.string.library_layout_show_list
                            },
                        ),
                        tint = liquidGlassIconTint(LiquidGlassSurface.LIBRARY, MaterialTheme.colorScheme.onSurfaceVariant),
                    )
                }
            }
        }
        if (sourceMode == LibraryViewMode.Saved) {
            val openCalendarLabel = stringResource(Res.string.library_calendar_open)
            IconButton(
                onClick = { showReleaseCalendar = true },
                modifier = Modifier
                    .size(40.dp)
                    .semantics { contentDescription = openCalendarLabel },
            ) {
                Icon(
                    imageVector = Icons.Rounded.CalendarMonth,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = liquidGlassIconTint(LiquidGlassSurface.LIBRARY, MaterialTheme.colorScheme.onSurfaceVariant),
                )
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
                    .size(40.dp)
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
                    modifier = (if (cloudHeaderBackdropActive || savedHeaderScrimEnabled) {
                        Modifier
                    } else {
                        Modifier.padding(horizontal = 16.dp)
                    }).then(
                        if (savedHeaderScrimEnabled && libraryTitleHeaderNeedsOpaqueBackground(sourceMode)) {
                            Modifier.background(MaterialTheme.colorScheme.background)
                        } else {
                            Modifier
                        },
                    ),
                    backgroundBrushOverride = when {
                        cloudHeaderBackdropActive -> cloudHeaderBackgroundBrush
                        savedHeaderScrimEnabled -> savedHeaderScrimBrush
                        else -> null
                    },
                    backgroundBrushBottomInset = librarySavedHeaderScrimBottomInset(savedHeaderScrimEnabled),
                    contentHorizontalPadding = if (cloudHeaderBackdropActive || savedHeaderScrimEnabled) {
                        16.dp
                    } else {
                        0.dp
                    },
                    bottomContentPadding = if (sourceMode == LibraryViewMode.Saved) 0.dp else NuvioTokens.Space.s4,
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
                    if (hasSourceSwitchActions) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .height(sourceSwitchActionsHeight),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                            content = sourceSwitchTrailingActions,
                        )
                    }
                    if (sourceMode == LibraryViewMode.Downloaded) {
                        OpenDownloadsFolderButton()
                        if (downloadsUiState.activeItems.isNotEmpty()) {
                            IconButton(
                                onClick = { showActiveQueuedDialog = true },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = stringResource(Res.string.downloads_show_active_queued),
                                    modifier = Modifier.size(22.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        LibraryDensityControls(
                            layoutMode = displaySettings.layoutMode,
                            listDensity = displaySettings.listDensity,
                            onListDensitySelected = LibraryDisplaySettingsRepository::setListDensity,
                            gridDensity = displaySettings.gridDensity,
                            onGridDensitySelected = LibraryDisplaySettingsRepository::setGridDensity,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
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
                                if (hasSourceSwitchActions) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp)
                                            .height(sourceSwitchActionsHeight),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically,
                                        content = sourceSwitchTrailingActions,
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                }
                            }
                        }
                    }
                    if (hasSavedControls) {
                        Spacer(modifier = Modifier.height(14.dp))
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
                                        listDensity = displaySettings.listDensity,
                                        onListDensitySelected = LibraryDisplaySettingsRepository::setListDensity,
                                        gridDensity = displaySettings.gridDensity,
                                        onGridDensitySelected = LibraryDisplaySettingsRepository::setGridDensity,
                                        watchedFilter = libraryWatchedFilter,
                                        onGenreSelected = { libraryGenre = it },
                                        onYearSelected = { libraryYear = it },
                                        onWatchedFilterSelected = { libraryWatchedFilterName = it.name },
                                        showClearFilters = savedHasOtherActiveFilters || savedSearchQuery.isNotBlank(),
                                        onClearFilters = clearSavedFilters,
                                        typeGlassSurface = LiquidGlassSurface.LIBRARY_SAVED_TYPE_FILTER,
                                        sortGlassSurface = LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER,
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
                        cloudCardsGlassEnabled = cloudCardsGlassEnabled,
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
                        item(key = "library-downloads-summary") {
                            LibraryDownloadedSummary(
                                completedTitleCount = displayedModeSections.sumOf { section -> section.items.size },
                                unfinishedTitleCount = downloadedProjection.activeEntries.size,
                                customLocationSelected = !downloadLocationUri.isNullOrBlank(),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        item(key = "library-downloads-storage-usage") {
                            DeviceStorageBar(
                                appDownloadsBytes = downloadedLibraryStorageBytes(downloadsUiState.items),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }
                    }
                    if (sourceMode == LibraryViewMode.Downloaded && downloadedProjection.activeEntries.isNotEmpty()) {
                        item(key = "library-downloads-active-heading") {
                            Text(
                                text = stringResource(Res.string.downloads_section_active),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        item(key = "library-downloads-active-shelf") {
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
                        item(key = "library-downloads-completed-heading") {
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
                                    items(3) {
                                        HomeSkeletonRow(modifier = Modifier.padding(horizontal = 16.dp))
                                    }
                                }
                            }
                        }
    
                        sourceMode == LibraryViewMode.Saved &&
                            (!uiState.errorMessage.isNullOrBlank() || uiState.storedDataCorrupted) &&
                            uiState.sections.isEmpty() -> {
                            item {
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
                            item(key = "library-saved-no-matches") {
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
                            item {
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
                events = releaseCalendarEvents,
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

@Composable
internal fun LibrarySourceSwitch(
    selectedMode: LibraryViewMode,
    showServers: Boolean,
    onModeSelected: (LibraryViewMode) -> Unit,
    modifier: Modifier = Modifier,
    onPreviewModeSelected: ((LibraryViewMode) -> Unit)? = null,
) {
    val isPreview = onPreviewModeSelected != null
    val sourceSwitchGlassEnabled = isLiquidGlassSurfaceEffectivelyEnabled(
        surface = LiquidGlassSurface.LIBRARY,
        preview = isPreview,
        platformSupported = if (isPreview) isLiquidGlassAvailable() else isLiquidGlassSupported(),
    )
    val nativeSegmentedControlEnabled = isNativeLiquidGlassControlsAvailable() &&
        isLiquidGlassSurfaceEffectivelyEnabled(
            surface = LiquidGlassSurface.LIBRARY,
            preview = isPreview,
            platformSupported = true,
        )
    val sourceModes = buildList {
        add(LibraryViewMode.Saved)
        add(LibraryViewMode.Downloaded)
        add(LibraryViewMode.Cloud)
        if (showServers) add(LibraryViewMode.Servers)
    }
    val sourceLabels = sourceModes.map { mode ->
        when (mode) {
            LibraryViewMode.Saved -> stringResource(Res.string.library_source_saved)
            LibraryViewMode.Downloaded -> stringResource(Res.string.library_source_downloaded)
            LibraryViewMode.Cloud -> stringResource(Res.string.library_source_cloud)
            LibraryViewMode.Servers -> stringResource(Res.string.library_source_servers)
        }
    }
    val sourceSwitchModifier = modifier
        .fillMaxWidth()
        .heightIn(min = librarySourceSwitchMinimumHeight(nativeSegmentedControlEnabled))

    LiquidGlassTextContrastScope(enabled = sourceSwitchGlassEnabled) {
        if (nativeSegmentedControlEnabled) {
            Row(
                modifier = sourceSwitchModifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NuvioNativeLiquidGlassSegmentedControl(
                    items = sourceLabels,
                    selectedIndex = sourceModes.indexOf(selectedMode).coerceAtLeast(0),
                    modifier = Modifier.weight(1f),
                    onSelectionChanged = { index ->
                        sourceModes.getOrNull(index)?.let { mode ->
                            onModeSelected(mode)
                            onPreviewModeSelected?.invoke(mode)
                        }
                    },
                )
            }
        } else {
            // Fixed-weight chips truncate translated labels (notably "Téléchargements") and
            // large text. Keep one row, let each tab take its natural width, and scroll only
            // when the selected destination would otherwise be outside the viewport.
            val sourceSwitchState = rememberLazyListState()
            val selectedIndex = sourceModes.indexOf(selectedMode).coerceAtLeast(0)
            LaunchedEffect(selectedMode, sourceModes.size) {
                val layoutInfo = snapshotFlow { sourceSwitchState.layoutInfo }
                    .first { info -> info.visibleItemsInfo.isNotEmpty() }
                val selectedTab = layoutInfo.visibleItemsInfo.firstOrNull { item ->
                    item.key == selectedMode.name
                }
                val selectedTabIsFullyVisible = selectedTab?.let { item ->
                    librarySourceTabIsFullyVisible(
                        itemStartPx = item.offset,
                        itemEndPx = item.offset + item.size,
                        viewportStartPx = layoutInfo.viewportStartOffset,
                        viewportEndPx = layoutInfo.viewportEndOffset,
                    )
                } == true
                if (!selectedTabIsFullyVisible) {
                    sourceSwitchState.animateScrollToItem(selectedIndex)
                }
            }

            LazyRow(
                state = sourceSwitchState,
                modifier = sourceSwitchModifier
                    .selectableGroup()
                    .testTag("library_source_switch"),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(
                    count = sourceModes.size,
                    key = { index -> sourceModes[index].name },
                ) { index ->
                    val mode = sourceModes[index]
                    LibraryChip(
                        label = sourceLabels[index],
                        selected = selectedMode == mode,
                        glassSelection = sourceSwitchGlassEnabled,
                        compact = true,
                        modifier = Modifier
                            .widthIn(min = 72.dp)
                            .testTag("library_source_tab_${mode.name.lowercase()}"),
                        minimumTouchTargetHeight = 48.dp,
                        onClick = {
                            onModeSelected(mode)
                            onPreviewModeSelected?.invoke(mode)
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun LibraryChip(
    label: String,
    selected: Boolean,
    loading: Boolean = false,
    error: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    glassSelection: Boolean = false,
    compact: Boolean = false,
    minimumTouchTargetHeight: Dp = 0.dp,
) {
    val colorScheme = MaterialTheme.colorScheme
    val chipShape = if (glassSelection) RoundedCornerShape(50.dp) else RoundedCornerShape(18.dp)
    Surface(
        modifier = modifier
            .heightIn(min = minimumTouchTargetHeight)
            .clip(chipShape)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
            ),
        shape = chipShape,
        color = when {
            glassSelection && selected -> colorScheme.onSurface.copy(alpha = 0.15f)
            glassSelection -> Color.Transparent
            selected -> colorScheme.primaryContainer
            else -> colorScheme.surfaceContainerLow
        },
        border = when {
            glassSelection && selected -> BorderStroke(1.dp, colorScheme.onSurface.copy(alpha = 0.22f))
            selected && !glassSelection -> BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.45f))
            else -> null
        },
    ) {
        Row(
            modifier = if (expanded) {
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (compact) 6.dp else 14.dp, vertical = 8.dp)
            } else {
                Modifier.padding(horizontal = if (compact) 6.dp else 14.dp, vertical = 8.dp)
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (expanded) Arrangement.Center else Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = label,
                modifier = Modifier.shimmer(loading),
                style = if (compact) MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp)
                else MaterialTheme.typography.labelMedium,
                color = when {
                    error -> colorScheme.error
                    selected && glassSelection -> colorScheme.onSurface
                    selected -> colorScheme.onPrimaryContainer
                    else -> colorScheme.onSurfaceVariant
                },
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun LazyListScope.librarySections(
    displaySections: List<LibraryDisplaySection>,
    releaseInfoFor: (LibraryItem) -> String,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    sortOption: LibrarySortOption,
    posterPattern: String,
    onPosterClick: ((LibraryItem) -> Unit)?,
    onSectionViewAllClick: ((LibrarySection, LibrarySortOption) -> Unit)?,
    onPosterLongClick: ((LibraryItem, LibrarySection) -> Unit)?,
    onDisintegrated: (String) -> Unit,
    activeDownloadItemFor: ((LibraryItem) -> ActiveDownloadCard?)? = null,
    onActiveDownloadTogglePause: ((ActiveDownloadCard) -> Unit)? = null,
    onActiveDownloadRetry: ((ActiveDownloadCard) -> Unit)? = null,
    onShelfStateChanged: (String, LazyListState?) -> Unit,
) {
    items(
        items = displaySections,
        key = { section -> "library-horizontal:${section.type}" },
    ) { section ->
        val shelfState = rememberLazyListState()
        DisposableEffect(section.type, shelfState) {
            onShelfStateChanged(section.type, shelfState)
            onDispose { onShelfStateChanged(section.type, null) }
        }
        NuvioShelfSection(
            title = localizedLibrarySectionTitle(section.type, section.displayTitle),
            entries = section.previewEntries,
            modifier = libraryContentTransitionModifier(),
            headerHorizontalPadding = 16.dp,
            rowContentPadding = PaddingValues(horizontal = 16.dp),
            onViewAllClick = section.source
                ?.takeIf { it.items.size > LIBRARY_SECTION_PREVIEW_LIMIT }
                ?.let { source -> onSectionViewAllClick?.let { { it(source, sortOption) } } },
            viewAllPillSize = NuvioViewAllPillSize.Compact,
            key = { entry -> entry.globalKey },
            animatePlacement = true,
            state = shelfState,
        ) { entry ->
            val item = entry.item
            val activeDownload = activeDownloadItemFor?.invoke(item)
            val entrySource = entry.section
            DisintegratingContainer(
                disintegrating = entry.exiting,
                onDisintegrated = { onDisintegrated(entry.globalKey) },
            ) {
                if (activeDownload != null) {
                    ActiveDownloadPosterCard(
                        item = activeDownload,
                        posterPattern = posterPattern,
                        onClick = { if (!entry.exiting) onPosterClick?.invoke(item) },
                        onTogglePause = onActiveDownloadTogglePause?.let { callback -> { callback(activeDownload) } },
                        onRetry = onActiveDownloadRetry?.let { callback -> { callback(activeDownload) } },
                    )
                } else {
                    val posterItem = remember(item, posterPattern, releaseInfoFor) {
                        item.toPosterPreview(releaseInfoFor, posterPattern)
                    }
                    HomePosterCard(
                        item = posterItem,
                        isWatched = WatchingState.isPosterWatched(
                            watchedKeys = watchedKeys,
                            item = posterItem,
                            fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                        ),
                        onClick = if (entry.exiting) null else onPosterClick?.let { { it(item) } },
                        onLongClick = if (entry.exiting || entrySource == null) {
                            null
                        } else {
                            onPosterLongClick?.let { { it(item, entrySource) } }
                        },
                    )
                }
            }
        }
    }
}

private const val LIBRARY_SECTION_PREVIEW_LIMIT = 18

private data class LibraryDisplayEntry(
    val globalKey: String,
    val item: LibraryItem,
    val section: LibrarySection?,
    val exiting: Boolean,
)

private data class LibraryDisplaySection(
    val source: LibrarySection?,
    val type: String,
    val displayTitle: String,
    val previewEntries: List<LibraryDisplayEntry>,
)

private class LibraryExitingEntry(
    val item: LibraryItem,
    val sectionType: String,
    val sectionTitle: String,
    val index: Int,
)

private class LibraryDisintegrationHolder {
    private val tracker = ScopedDisintegrationTracker<LibrarySourceMode, String, LibraryExitingEntry> { entry ->
        librarySectionItemKey(entry.sectionType, entry.item)
    }

    fun onExited(globalKey: String) {
        tracker.onDisintegrated(globalKey)
    }

    fun reset() {
        tracker.reset()
    }

    fun sync(
        sourceMode: LibrarySourceMode,
        sections: List<LibrarySection>,
        previewLimit: Int,
        request: DisintegrationRequest<String>?,
    ): List<LibraryDisplaySection> {
        val current = ArrayList<LibraryExitingEntry>()
        sections.forEach { section ->
            section.items.take(previewLimit).forEachIndexed { index, item ->
                current += LibraryExitingEntry(item, section.type, section.displayTitle, index)
            }
        }
        val exitingBySection = tracker.sync(sourceMode, current, request)
            .asSequence()
            .filter { entry -> entry.exiting }
            .map { entry -> entry.item }
            .groupBy { entry -> entry.sectionType }
        val seenTypes = HashSet<String>(sections.size)
        val result = ArrayList<LibraryDisplaySection>(sections.size + 1)

        for (section in sections) {
            seenTypes += section.type
            val entries = ArrayList<LibraryDisplayEntry>(previewLimit + 1)
            section.items.take(previewLimit).forEach { item ->
                entries += LibraryDisplayEntry(
                    globalKey = librarySectionItemKey(section.type, item),
                    item = item,
                    section = section,
                    exiting = false,
                )
            }
            exitingBySection[section.type]?.sortedBy { it.index }?.forEach { ex ->
                val key = librarySectionItemKey(section.type, ex.item)
                if (entries.none { it.globalKey == key }) {
                    entries.add(
                        ex.index.coerceIn(0, entries.size),
                        LibraryDisplayEntry(key, ex.item, section, exiting = true),
                    )
                }
            }
            result += LibraryDisplaySection(section, section.type, section.displayTitle, entries)
        }

        for ((type, list) in exitingBySection) {
            if (type in seenTypes) continue
            val sorted = list.sortedBy { it.index }
            val entries = sorted.map { ex ->
                LibraryDisplayEntry(librarySectionItemKey(type, ex.item), ex.item, section = null, exiting = true)
            }
            result += LibraryDisplaySection(null, type, sorted.first().sectionTitle, entries)
        }

        return result
    }
}

@Composable
private fun libraryEmptyTitle(sourceMode: LibrarySourceMode): String = when (sourceMode) {
    LibrarySourceMode.LOCAL -> stringResource(Res.string.library_empty_title)
    LibrarySourceMode.TRAKT -> stringResource(Res.string.library_trakt_empty_title)
    LibrarySourceMode.SIMKL -> stringResource(Res.string.library_simkl_empty_title)
    LibrarySourceMode.MDBLIST -> stringResource(Res.string.library_mdblist_empty_title)
    LibrarySourceMode.ANILIST -> stringResource(Res.string.library_anilist_empty_title)
    LibrarySourceMode.WETRAKR -> stringResource(Res.string.library_wetrakr_empty_title)
    LibrarySourceMode.PUBLICMETADB -> stringResource(Res.string.library_publicmetadb_empty_title)
}

@Composable
private fun libraryEmptyMessage(sourceMode: LibrarySourceMode): String = when (sourceMode) {
    LibrarySourceMode.LOCAL -> stringResource(Res.string.library_empty_message)
    LibrarySourceMode.TRAKT -> stringResource(Res.string.library_trakt_empty_message)
    LibrarySourceMode.SIMKL -> stringResource(Res.string.library_simkl_empty_message)
    LibrarySourceMode.MDBLIST -> stringResource(Res.string.library_mdblist_empty_message)
    LibrarySourceMode.ANILIST -> stringResource(Res.string.library_anilist_empty_message)
    LibrarySourceMode.WETRAKR -> stringResource(Res.string.library_wetrakr_empty_message)
    LibrarySourceMode.PUBLICMETADB -> stringResource(Res.string.library_publicmetadb_empty_message)
}
