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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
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
    val uiState by remember {
        LibraryRepository.ensureLoaded()
        LibraryRepository.uiState
    }.collectAsStateWithLifecycle()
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
    var savedAdvancedFiltersExpanded by rememberSaveable { mutableStateOf(false) }
    var savedControlsMeasuredHeightPx by remember { mutableStateOf(0) }
    var libraryWatchedFilterName by rememberSaveable { mutableStateOf(LibraryWatchedFilter.ALL.name) }
    val libraryWatchedFilter = remember(libraryWatchedFilterName) {
        runCatching { LibraryWatchedFilter.valueOf(libraryWatchedFilterName) }.getOrDefault(LibraryWatchedFilter.ALL)
    }
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    var mobileLetterRailExpanded by rememberSaveable(sourceMode, displaySettings.layoutMode) {
        mutableStateOf(false)
    }
    val scrollStates = rememberLibraryModeScrollStates()
    val activeScrollState = scrollStates.forMode(sourceMode, displaySettings.layoutMode)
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
                librarySavedControlsInset(savedAdvancedFiltersExpanded, displaySettings.layoutMode, wasVisible),
                librarySavedControlsInset(savedAdvancedFiltersExpanded, displaySettings.layoutMode, willBeVisible),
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
                        download.contentId == item.id &&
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
        else activeDownloadShelfItem(item, downloadsUiState.items)
    }
    val onActiveDownloadTogglePause: (ActiveDownloadCard) -> Unit = { activeCard ->
        val downloadIds = activeCard.movieDownload?.let { listOf(it.id) }
            ?: downloadsUiState.items
                .filter { download ->
                    download.isEpisode &&
                        download.parentMetaId == activeCard.contentId &&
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
            )
        DownloadsRepository.resumeDownloads(downloadIds)
    }
    val retryLibraryLoad: () -> Unit = {
        NetworkStatusRepository.requestRefresh(force = true)
        coroutineScope.launch {
            LibraryRepository.pullFromServer(
                profileId = ProfileRepository.activeProfileId,
                refreshIntent = TrackingRefreshIntent.USER_INITIATED,
            )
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

    val currentModeItems = remember(sourceMode, uiState.items, currentModeSections) {
        libraryItemsForMetadataHydration(
            sourceMode = sourceMode,
            allItems = uiState.items,
            sections = currentModeSections,
        )
    }

    LaunchedEffect(sourceMode, currentModeItems) {
        if (!sourceMode.showsLibrarySections) return@LaunchedEffect
        val missingItems = currentModeItems
            .filter { item -> item.releaseInfo.isNullOrBlank() }
            .distinctBy(LibraryItem::libraryReleaseInfoKey)
        if (missingItems.isEmpty()) {
            hydratedReleaseInfo = emptyMap()
            return@LaunchedEffect
        }

        val resolved = mutableMapOf<String, String>()
        missingItems.chunked(4).forEach { chunk ->
            kotlinx.coroutines.coroutineScope {
                chunk.map { item ->
                    async {
                        val releaseInfo = MetaDetailsRepository.peek(item.type, item.id)
                            ?.releaseInfo
                            ?.trim()
                            ?.takeIf { it.isNotBlank() }
                            ?: runCatching { MetaDetailsRepository.fetch(item.type, item.id) }
                                .getOrNull()
                                ?.releaseInfo
                                ?.trim()
                                ?.takeIf { it.isNotBlank() }
                        releaseInfo?.let { item.libraryReleaseInfoKey() to it }
                    }
                }.awaitAll().filterNotNull().forEach { (key, releaseInfo) ->
                    resolved[key] = releaseInfo
                }
            }
            hydratedReleaseInfo = resolved.toMap()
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

    LaunchedEffect(uiState.items, profileState) {
        LibraryReleaseCalendarCache.warm(uiState.items)
    }

    val horizontalSectionsForDisplay = remember(sortedSections, savedSearchQuery, sourceMode) {
        if (sourceMode == LibraryViewMode.Saved) filterLibrarySectionsByQuery(sortedSections, savedSearchQuery)
        else sortedSections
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
                                        advancedFiltersExpanded = savedAdvancedFiltersExpanded,
                                        onAdvancedFiltersExpandedChange = { expanded ->
                                            if (expanded != savedAdvancedFiltersExpanded) {
                                                val searchFieldVisible = librarySavedSearchFieldVisible(
                                                    savedSearchExpanded,
                                                    savedSearchQuery,
                                                )
                                                preserveSavedControlsScrollAnchor(
                                                    librarySavedControlsInset(
                                                        savedAdvancedFiltersExpanded,
                                                        displaySettings.layoutMode,
                                                        searchFieldVisible,
                                                    ),
                                                    librarySavedControlsInset(
                                                        expanded,
                                                        displaySettings.layoutMode,
                                                        searchFieldVisible,
                                                    ),
                                                ) { savedAdvancedFiltersExpanded = expanded }
                                            }
                                        },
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
                val letterJumps = remember(verticalProjection.entries, visibleSortOption, displaySettings.layoutMode) {
                    if (
                        sourceMode.showsLibrarySections &&
                        displaySettings.layoutMode != LibraryLayoutMode.HORIZONTAL &&
                        shouldShowLibraryLetterRail(verticalProjection.entries, visibleSortOption)
                    ) libraryLetterJumps(verticalProjection.entries) else emptyList()
                }
                val showLetterRail = letterJumps.isNotEmpty() && viewportWidth >= 600.dp
                val showMobileLetterJumpButton = letterJumps.isNotEmpty() && viewportWidth < 600.dp
                val showMobileLetterRail = showMobileLetterJumpButton && mobileLetterRailExpanded
                LaunchedEffect(letterJumps.isNotEmpty(), viewportWidth) {
                    if (letterJumps.isEmpty() || viewportWidth >= 600.dp) mobileLetterRailExpanded = false
                }
                val leadingLibraryItems = if (sourceMode == LibraryViewMode.Downloaded) {
                    (if (downloadedProjection.activeEntries.isNotEmpty() || displayedModeSections.isNotEmpty()) 2 else 0) +
                        (if (downloadedProjection.activeEntries.isNotEmpty()) 2 else 0) +
                        (if (displayedModeSections.isNotEmpty()) 1 else 0)
                } else 0
                val contentViewportWidth = (viewportWidth - if (showLetterRail) 52.dp else 0.dp).coerceAtLeast(0.dp)
                val requestedGridColumns = rememberPosterGridColumnCount(
                    availableWidth = viewportWidth.coerceAtMost(LIBRARY_POSTER_GRID_MAX_CONTENT_WIDTH),
                    fontScale = density.fontScale,
                    dense = displaySettings.gridDensity == LibraryGridDensity.DENSE,
                )
                val gridColumns = if (showLetterRail) {
                    val posterContentWidth = contentViewportWidth.coerceAtMost(LIBRARY_POSTER_GRID_MAX_CONTENT_WIDTH)
                    val cellWidthWithRail = (posterContentWidth - 12.dp * (requestedGridColumns - 1)) / requestedGridColumns
                    if (cellWidthWithRail >= 112.dp) requestedGridColumns else (requestedGridColumns - 1).coerceAtLeast(2)
                } else {
                    requestedGridColumns
                }
                Box(Modifier.fillMaxSize()) {
                NuvioScreen(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(end = if (showLetterRail) 52.dp else 0.dp)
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
    
                        sourceMode == LibraryViewMode.Saved && !uiState.errorMessage.isNullOrBlank() && uiState.sections.isEmpty() -> {
                            item {
                                if (networkStatusUiState.isOfflineLike) {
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
                                        message = uiState.errorMessage.orEmpty(),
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
                if (showMobileLetterRail) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.16f))
                            .clickable { mobileLetterRailExpanded = false },
                    )
                }
                if (showLetterRail || showMobileLetterRail) {
                    val firstVisibleIndex = activeScrollState.layoutInfo.visibleItemsInfo.firstOrNull()?.index
                        ?: activeScrollState.firstVisibleItemIndex
                    val visibleEntryIndex = when (displaySettings.layoutMode) {
                        LibraryLayoutMode.VERTICAL -> (firstVisibleIndex - leadingLibraryItems).coerceAtLeast(0) * gridColumns
                        LibraryLayoutMode.LIST -> (firstVisibleIndex - leadingLibraryItems).coerceAtLeast(0)
                        LibraryLayoutMode.HORIZONTAL -> 0
                    }.coerceIn(0, (verticalProjection.entries.size - 1).coerceAtLeast(0))
                    val selectedLetter = letterJumps.minByOrNull { jump ->
                        kotlin.math.abs(jump.entryIndex - visibleEntryIndex)
                    }?.letter
                    LibraryLetterRail(
                        jumps = letterJumps,
                        selectedLetter = selectedLetter,
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 4.dp),
                        onLetterSelected = { letter ->
                            mobileLetterRailExpanded = false
                            val jump = letterJumps.firstOrNull { it.letter == letter } ?: return@LibraryLetterRail
                            val targetIndex = libraryJumpScrollIndex(
                                entryIndex = jump.entryIndex,
                                layoutMode = displaySettings.layoutMode,
                                columns = gridColumns,
                                leadingItemCount = leadingLibraryItems,
                            )
                            coroutineScope.launch {
                                if (kotlin.math.abs(targetIndex - activeScrollState.firstVisibleItemIndex) > 24) {
                                    activeScrollState.scrollToItem(targetIndex)
                                } else {
                                    activeScrollState.animateScrollToItem(targetIndex)
                                }
                            }
                        },
                    )
                } else if (showMobileLetterJumpButton) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 8.dp)
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { mobileLetterRailExpanded = true }
                            .semantics {
                                contentDescription = stringResource(Res.string.library_jump_index_open)
                                role = Role.Button
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "A–Z",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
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

private fun LazyListScope.cloudLibraryContent(
    uiState: CloudLibraryUiState,
    artworkBackgroundActive: Boolean,
    cloudFiltersGlassEnabled: Boolean,
    cloudSearchGlassEnabled: Boolean,
    cloudCardsGlassEnabled: Boolean,
    selectedProviderId: String?,
    selectedType: CloudLibraryItemType?,
    selectedCloudItemKey: String?,
    searchQuery: String,
    searchVisible: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onProviderSelected: (String?) -> Unit,
    onTypeSelected: (CloudLibraryItemType?) -> Unit,
    onItemSelected: (CloudLibraryItem) -> Unit,
    onFileSelected: (CloudLibraryItem, CloudLibraryFile) -> Unit,
    onBackToItems: () -> Unit,
    onRefresh: () -> Unit,
    onConnectCloudClick: (() -> Unit)?,
    onConnectTorboxApiKeyClick: (() -> Unit)? = null,
) {
    when {
        !uiState.isLoaded -> {
            cloudLibrarySkeletonItems()
        }

        !uiState.isEnabled -> {
            item {
                HomeEmptyStateCard(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    title = stringResource(Res.string.cloud_library_disabled_title),
                    message = stringResource(Res.string.cloud_library_disabled_message),
                    actionLabel = stringResource(Res.string.cloud_library_disabled_action),
                    onActionClick = onConnectCloudClick,
                )
            }
            cloudLibraryTorboxApiKeyConnectItem(onConnectTorboxApiKeyClick)
        }

        !uiState.hasConnectedProvider && uiState.isRefreshing -> {
            cloudLibrarySkeletonItems()
        }

        !uiState.hasConnectedProvider -> {
            item {
                HomeEmptyStateCard(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    title = stringResource(Res.string.cloud_library_connect_title),
                    message = stringResource(Res.string.cloud_library_connect_message),
                    actionLabel = stringResource(Res.string.cloud_library_connect_action),
                    onActionClick = onConnectCloudClick,
                )
            }
            cloudLibraryTorboxApiKeyConnectItem(onConnectTorboxApiKeyClick)
        }

        else -> {
            // Provider credentials can be removed while this screen remains composed. A stale
            // saved selection must not leave the user trapped in an empty filtered view.
            val effectiveSelectedProviderId = effectiveCloudLibraryProviderId(
                selectedProviderId = selectedProviderId,
                providers = uiState.providers,
            )
            val filterProjection = projectCloudLibraryItems(
                providers = uiState.providers,
                selectedProviderId = effectiveSelectedProviderId,
                selectedType = selectedType,
                searchQuery = searchQuery,
            )
            val availableTypes = filterProjection.availableTypes
            val effectiveSelectedType = filterProjection.effectiveSelectedType
            val trimmedQuery = filterProjection.trimmedQuery
            val hasActiveFilter = cloudLibraryHasActiveFilters(
                selectedProviderId = effectiveSelectedProviderId,
                selectedType = effectiveSelectedType,
                searchQuery = trimmedQuery,
            )
            val filteredItems = filterProjection.filteredItems
            val selectedItem = findCloudLibraryItemByKey(filteredItems, selectedCloudItemKey)

            if (selectedItem != null) {
                cloudLibraryFilePickerContent(
                    cloudItem = selectedItem,
                    keyPrefix = "cloud-library-picker-${selectedItem.stableKey}",
                    onBack = onBackToItems,
                    onFileSelected = { file -> onFileSelected(selectedItem, file) },
                    glassEnabled = cloudCardsGlassEnabled,
                )
            } else {
                stickyHeader(key = "cloud-library-search") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(libraryCloudToolbarBackgroundColor(artworkBackgroundActive))
                            .nuvioConsumePointerEvents(),
                    ) {
                        CloudLibraryToolbar(
                            uiState = uiState,
                            selectedProviderId = effectiveSelectedProviderId,
                            selectedType = effectiveSelectedType,
                            availableTypes = availableTypes,
                            onProviderSelected = onProviderSelected,
                            onTypeSelected = onTypeSelected,
                            onRefresh = onRefresh,
                            modifier = Modifier.padding(horizontal = 16.dp),
                            showClearFilters = hasActiveFilter,
                            onClearFilters = {
                                clearCloudLibraryFilters(
                                    onProviderSelected = onProviderSelected,
                                    onTypeSelected = onTypeSelected,
                                    onSearchQueryChange = onSearchQueryChange,
                                )
                            },
                        )
                        AnimatedVisibility(
                            visible = searchVisible,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            val focusRequester = remember { FocusRequester() }
                            val nativeSearchEnabled = isNativeLiquidGlassControlsAvailable() &&
                                cloudSearchGlassEnabled
                            var nativeFocusRequestCount by remember { mutableStateOf(0) }
                            LaunchedEffect(nativeSearchEnabled) {
                                if (nativeSearchEnabled) {
                                    nativeFocusRequestCount += 1
                                } else {
                                    runCatching { focusRequester.requestFocus() }
                                }
                            }
                            val cloudSearchShape = liquidGlassShape(
                                LiquidGlassSurface.LIBRARY_CLOUD_SEARCH,
                                RoundedCornerShape(12.dp),
                            )
                            CloudLibrarySearchField(
                                query = searchQuery,
                                onQueryChange = onSearchQueryChange,
                                nativeGlassEnabled = nativeSearchEnabled,
                                focusRequestCount = nativeFocusRequestCount,
                                transparentContainer = cloudSearchGlassEnabled,
                                shape = cloudSearchShape,
                                showOutline = shouldDrawNuvioInputFieldOutline(
                                    glassSurfaceEnabled = cloudSearchGlassEnabled,
                                    glassRimCanRender = cloudSearchGlassEnabled &&
                                        isLiquidGlassBackdropReady(LocalLiquidGlassBackdrop.current),
                                ),
                                modifier = Modifier
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                                    .then(
                                        if (cloudSearchGlassEnabled && !nativeSearchEnabled) {
                                            Modifier.liquidGlassForSurface(
                                                surface = LiquidGlassSurface.LIBRARY_CLOUD_SEARCH,
                                                shape = cloudSearchShape,
                                                tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.22f),
                                                fallback = MaterialTheme.nuvio.colors.surfaceCard,
                                                blurRadius = 12.dp,
                                                refractionHeight = 6.dp,
                                                refractionAmount = 9.dp,
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .then(
                                        if (nativeSearchEnabled) Modifier
                                        else Modifier.focusRequester(focusRequester),
                                    ),
                            )
                        }
                    }
                }

                val visibleProviderStates = uiState.providers.filter { providerState ->
                    effectiveSelectedProviderId == null || providerState.providerId == effectiveSelectedProviderId
                }
                val failedProviderStates = visibleProviderStates.filter { providerState ->
                    !providerState.errorMessage.isNullOrBlank() && providerState.items.isEmpty()
                }
                failedProviderStates.forEach { providerState ->
                    item(key = "cloud-error-${providerState.providerId}") {
                        HomeEmptyStateCard(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            title = stringResource(Res.string.cloud_library_load_failed, providerState.providerName),
                            message = providerState.errorMessage.orEmpty(),
                            actionLabel = stringResource(Res.string.action_retry),
                            onActionClick = onRefresh,
                        )
                    }
                }

                if (filteredItems.isNotEmpty()) {
                    item(key = "cloud-library-results-count") {
                        CloudLibraryResultsHeader(resultCount = filteredItems.size)
                    }
                }

                if (uiState.isRefreshing && filteredItems.isEmpty()) {
                    cloudLibrarySkeletonItems()
                } else if (filteredItems.isEmpty() && failedProviderStates.isEmpty()) {
                    item {
                        HomeEmptyStateCard(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            title = stringResource(
                                if (hasActiveFilter) {
                                    Res.string.cloud_library_no_matches_title
                                } else {
                                    Res.string.cloud_library_empty_title
                                },
                            ),
                            message = stringResource(
                                if (hasActiveFilter) {
                                    Res.string.cloud_library_no_matches_message
                                } else {
                                    Res.string.cloud_library_empty_message
                                },
                            ),
                            actionLabel = if (hasActiveFilter) {
                                stringResource(Res.string.action_clear)
                            } else {
                                stringResource(Res.string.action_retry)
                            },
                            onActionClick = if (hasActiveFilter) {
                                {
                                    clearCloudLibraryFilters(
                                        onProviderSelected = onProviderSelected,
                                        onTypeSelected = onTypeSelected,
                                        onSearchQueryChange = onSearchQueryChange,
                                    )
                                }
                            } else {
                                onRefresh
                            },
                        )
                    }
                } else {
                    items(
                        items = filteredItems,
                        key = { item -> item.stableKey },
                    ) { item ->
                        LiquidGlassTextContrastScope(enabled = cloudCardsGlassEnabled) {
                            CloudLibraryRow(
                                item = item,
                                onClick = { onItemSelected(item) },
                                glassEnabled = cloudCardsGlassEnabled,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CloudLibraryResultsHeader(
    resultCount: Int,
    modifier: Modifier = Modifier,
) {
    if (resultCount <= 0) return

    val resultLabel = stringResource(
        if (resultCount == 1) Res.string.cloud_library_results_singular
        else Res.string.cloud_library_results_plural,
        resultCount,
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .testTag("cloud-library-result-count"),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = resultLabel,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
internal fun CloudLibrarySearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    nativeGlassEnabled: Boolean = false,
    focusRequestCount: Int = 0,
    transparentContainer: Boolean = false,
    shape: Shape = RoundedCornerShape(12.dp),
    showOutline: Boolean = true,
    onGlassSurfaceInteracted: (() -> Unit)? = null,
) {
    var nativeSearchFocused by remember { mutableStateOf(false) }
    LiquidGlassTextContrastScope(enabled = transparentContainer) {
        if (nativeGlassEnabled) {
            val placeholder = stringResource(Res.string.cloud_library_search_label)
            NuvioNativeLiquidGlassSearchField(
                value = query,
                placeholder = placeholder,
                accessibilityLabel = placeholder,
                focusRequestCount = focusRequestCount,
                shouldBeFocused = nativeSearchFocused,
                onValueChange = onQueryChange,
                onFocusChanged = { focused ->
                    nativeSearchFocused = focused
                    if (focused) onGlassSurfaceInteracted?.invoke()
                },
                modifier = modifier.fillMaxWidth(),
            )
        } else {
            val tokens = MaterialTheme.nuvio
            val inputTextStyle = MaterialTheme.typography.bodyLarge
                .merge(LocalTextStyle.current)
                .copy(color = if (transparentContainer) tokens.colors.textPrimary else MaterialTheme.colorScheme.onSurface)
            val colors = when {
                !transparentContainer -> OutlinedTextFieldDefaults.colors()
                showOutline -> OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                )
                else -> OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    disabledBorderColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                )
            }
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = modifier
                    .fillMaxWidth()
                    .onFocusChanged { state -> if (state.isFocused) onGlassSurfaceInteracted?.invoke() },
                singleLine = true,
                shape = shape,
                textStyle = inputTextStyle,
                placeholder = {
                    Text(
                        text = stringResource(Res.string.cloud_library_search_label),
                        color = if (transparentContainer) tokens.colors.textMuted else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = liquidGlassIconTint(LiquidGlassSurface.LIBRARY_CLOUD_SEARCH, MaterialTheme.colorScheme.onSurfaceVariant),
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(Res.string.compose_search_clear),
                                tint = liquidGlassIconTint(LiquidGlassSurface.LIBRARY_CLOUD_SEARCH, MaterialTheme.colorScheme.onSurfaceVariant),
                            )
                        }
                    }
                },
                colors = colors,
            )
        }
    }
}

private fun LazyListScope.cloudLibraryTorboxApiKeyConnectItem(
    onClick: (() -> Unit)?,
) {
    if (onClick == null) return
    item(key = "cloud-library-connect-torbox-api-key") {
        DialogButton(
            text = stringResource(Res.string.cloud_library_connect_torbox_api_key),
            onClick = onClick,
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, top = 12.dp)
                .fillMaxWidth(),
            style = DialogButtonStyle.Secondary,
        )
    }
}

private fun LazyListScope.cloudLibrarySkeletonItems() {
    item(key = "cloud-library-skeleton-toolbar") {
        CloudLibrarySkeletonToolbar(
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
    items(3) {
        CloudLibrarySkeletonRow()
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
internal fun CloudLibraryToolbar(
    uiState: CloudLibraryUiState,
    selectedProviderId: String?,
    selectedType: CloudLibraryItemType?,
    availableTypes: List<CloudLibraryItemType>,
    onProviderSelected: (String?) -> Unit,
    onTypeSelected: (CloudLibraryItemType?) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    previewGlass: Boolean = false,
    selectedPreviewSurface: LiquidGlassSurface? = null,
    onPreviewSurfaceSelected: ((LiquidGlassSurface) -> Unit)? = null,
    previewProviderOptions: List<NuvioDropdownOption>? = null,
    showClearFilters: Boolean = false,
    onClearFilters: () -> Unit = {},
) {
    val providerOptions = previewProviderOptions ?: buildList {
        add(NuvioDropdownOption(key = "", label = stringResource(Res.string.cloud_library_provider_all)))
        addAll(
            uiState.providers.map { provider ->
                NuvioDropdownOption(
                    key = provider.providerId,
                    label = provider.providerName,
                )
            },
        )
    }
    val typeOptions = buildList {
        add(NuvioDropdownOption(key = "", label = stringResource(Res.string.cloud_library_type_all)))
        addAll(
            availableTypes.map { type ->
                NuvioDropdownOption(
                    key = type.name,
                    label = cloudLibraryTypeLabel(type),
                )
            },
        )
    }
    val selectedProviderName = providerOptions
        .firstOrNull { option -> option.key == selectedProviderId.orEmpty() }
        ?.label
        ?: stringResource(Res.string.cloud_library_provider_all)
    val cloudFiltersGlassEnabled = isLiquidGlassSurfaceEffectivelyEnabled(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
        preview = previewGlass,
        platformSupported = if (previewGlass) isLiquidGlassAvailable() else isLiquidGlassSupported(),
    )
    val selectedTypeLabel = selectedType?.let { type -> cloudLibraryTypeLabel(type) }
        ?: stringResource(Res.string.cloud_library_type_all)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NuvioDropdownChip(
                    title = stringResource(Res.string.cloud_library_select_provider),
                    label = selectedProviderName,
                    selectedKey = selectedProviderId.orEmpty(),
                    options = providerOptions,
                    enabled = providerOptions.size > 1,
                    onSelected = { option ->
                        onProviderSelected(option.key.ifBlank { null })
                    },
                    glassSurface = LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
                    previewGlass = previewGlass,
                    selectedPreviewSurface = selectedPreviewSurface,
                    onGlassSurfaceInteracted = {
                        onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS)
                    },
                )
                NuvioDropdownChip(
                    title = stringResource(Res.string.cloud_library_select_type),
                    label = selectedTypeLabel,
                    selectedKey = selectedType?.name.orEmpty(),
                    options = typeOptions,
                    enabled = typeOptions.size > 1,
                    onSelected = { option ->
                        val type = option.key
                            .takeIf { it.isNotBlank() }
                            ?.let(CloudLibraryItemType::valueOf)
                        onTypeSelected(type)
                    },
                    glassSurface = LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
                    previewGlass = previewGlass,
                    selectedPreviewSurface = selectedPreviewSurface,
                    onGlassSurfaceInteracted = {
                        onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS)
                    },
                )
            }
            val refreshShape = liquidGlassShape(
                surface = LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
                defaultShape = CircleShape,
                preview = previewGlass,
            )
            IconButton(
                enabled = uiState.isEnabled && !uiState.isRefreshing,
                onClick = {
                    onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS)
                    onRefresh()
                },
                modifier = Modifier
                    .size(40.dp)
                    .then(
                        if (selectedPreviewSurface == LiquidGlassSurface.LIBRARY_CLOUD_FILTERS && previewGlass) {
                            Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape).padding(2.dp)
                        } else {
                            Modifier
                        },
                    )
                    .then(
                        if (cloudFiltersGlassEnabled) {
                            Modifier.liquidGlassForSurface(
                                surface = LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
                                shape = refreshShape,
                                tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.25f),
                                fallback = MaterialTheme.colorScheme.surfaceContainerLow,
                                blurRadius = 12.dp,
                                refractionHeight = 6.dp,
                                refractionAmount = 9.dp,
                                preview = previewGlass,
                            )
                        } else {
                            Modifier
                        },
                    ),
            ) {
                if (uiState.isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .size(18.dp)
                            .semantics {
                                contentDescription = stringResource(Res.string.cloud_library_refresh)
                            },
                        strokeWidth = 2.dp,
                        color = liquidGlassIconTint(
                            LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
                            MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(Res.string.cloud_library_refresh),
                        tint = liquidGlassIconTint(
                            LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
                            MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }
        }
        if (showClearFilters) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onClearFilters) {
                    Text(stringResource(Res.string.cloud_library_clear_filters))
                }
            }
        }
    }
}

@Composable
private fun LibraryChip(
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

@Composable
internal fun CloudLibraryRow(
    item: CloudLibraryItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glassEnabled: Boolean = false,
    previewGlass: Boolean = false,
    selectedPreviewSurface: LiquidGlassSurface? = null,
    onPreviewSurfaceSelected: ((LiquidGlassSurface) -> Unit)? = null,
) {
    val playableCount = item.playableFiles.size
    val colorScheme = MaterialTheme.colorScheme
    val tokens = MaterialTheme.nuvio
    val glassShape = liquidGlassShape(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        defaultShape = RoundedCornerShape(20.dp),
        preview = previewGlass,
    )
    val renderGlass = glassEnabled && isLiquidGlassSurfaceEffectivelyEnabled(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        preview = previewGlass,
        platformSupported = if (previewGlass) isLiquidGlassAvailable() else isLiquidGlassSupported(),
    )
    val openItem = {
        onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_CLOUD_CARDS)
        onClick()
    }
    val cloudActionDescription = if (playableCount > 1) {
        stringResource(Res.string.cloud_library_choose_file_for, item.name)
    } else {
        stringResource(Res.string.cloud_library_play_item, item.name)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .then(
                if (renderGlass) {
                    Modifier.liquidGlassForSurface(
                        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
                        shape = glassShape,
                        tint = colorScheme.surface.copy(alpha = 0.18f),
                        fallback = tokens.colors.surfaceCard,
                        blurRadius = 12.dp,
                        refractionHeight = 6.dp,
                        refractionAmount = 9.dp,
                        withShadow = true,
                        preview = previewGlass,
                    )
                } else {
                    Modifier
                },
            )
            .then(
                if (selectedPreviewSurface == LiquidGlassSurface.LIBRARY_CLOUD_CARDS) {
                    Modifier.border(2.dp, colorScheme.primary, glassShape)
                } else {
                    Modifier
                },
            )
            .semantics(mergeDescendants = true) {
                if (playableCount > 0) contentDescription = cloudActionDescription
            }
            .clickable(
                enabled = playableCount > 0,
                role = Role.Button,
                onClick = openItem,
            ),
        shape = glassShape,
        color = if (renderGlass) Color.Transparent else colorScheme.surfaceContainerLow,
        contentColor = if (renderGlass) tokens.colors.textPrimary else colorScheme.onSurface,
        border = if (renderGlass) null else BorderStroke(
            1.dp,
            colorScheme.outlineVariant.copy(alpha = 0.38f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (renderGlass) tokens.colors.textPrimary else colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = cloudLibrarySubtitle(item),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (renderGlass) tokens.colors.textSecondary else colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (playableCount > 0) {
                    Surface(
                        modifier = Modifier.size(48.dp),
                        shape = CircleShape,
                        color = colorScheme.primaryContainer,
                        contentColor = colorScheme.onPrimaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (playableCount > 1) {
                                    Icons.AutoMirrored.Rounded.KeyboardArrowRight
                                } else {
                                    Icons.Rounded.PlayArrow
                                },
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CloudLibraryMetadataPill(label = item.providerName)
                CloudLibraryMetadataPill(label = cloudLibraryTypeLabel(item.type))
            }

            Text(
                text = cloudLibraryStatusLine(item),
                style = MaterialTheme.typography.labelMedium,
                color = if (renderGlass) tokens.colors.textMuted else colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            item.progressFraction?.takeIf { it in 0f..0.999f }?.let { progress ->
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = colorScheme.primary,
                    trackColor = colorScheme.surfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CloudLibraryMetadataPill(label: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Emits a Cloud file picker into the Library's existing LazyColumn. The header and file rows
 * are separate stable items, so a large remote archive never creates a nested vertical scroller
 * or eagerly composes every playable file.
 */
internal fun LazyListScope.cloudLibraryFilePickerContent(
    cloudItem: CloudLibraryItem,
    keyPrefix: String,
    onBack: () -> Unit,
    onFileSelected: (CloudLibraryFile) -> Unit,
    modifier: Modifier = Modifier,
    glassEnabled: Boolean = false,
    previewGlass: Boolean = false,
    selectedPreviewSurface: LiquidGlassSurface? = null,
    onPreviewSurfaceSelected: ((LiquidGlassSurface) -> Unit)? = null,
) {
    item(key = "$keyPrefix-header", contentType = "cloud_file_picker_header") {
        LiquidGlassTextContrastScope(enabled = glassEnabled) {
            CloudLibraryFilePickerHeader(
                item = cloudItem,
                onBack = onBack,
                modifier = modifier,
                glassEnabled = glassEnabled,
                previewGlass = previewGlass,
                selectedPreviewSurface = selectedPreviewSurface,
            )
        }
    }

    val files = cloudItem.playableFiles
    if (files.isEmpty()) {
        item(key = "$keyPrefix-empty", contentType = "cloud_file_picker_empty") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(Res.string.cloud_library_no_files_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(Res.string.cloud_library_no_files_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    } else {
        items(
            items = files,
            key = { file -> "$keyPrefix-file-${file.id.length}-${file.id}" },
            contentType = { "cloud_library_file_row" },
        ) { file ->
            LiquidGlassTextContrastScope(enabled = glassEnabled) {
                CloudLibraryFileRow(
                    file = file,
                    onClick = { onFileSelected(file) },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    glassEnabled = glassEnabled,
                    previewGlass = previewGlass,
                    onPreviewSurfaceSelected = onPreviewSurfaceSelected,
                )
            }
        }
    }
}

@Composable
private fun CloudLibraryFilePickerHeader(
    item: CloudLibraryItem,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    glassEnabled: Boolean = false,
    previewGlass: Boolean = false,
    selectedPreviewSurface: LiquidGlassSurface? = null,
) {
    val tokens = MaterialTheme.nuvio
    val colorScheme = MaterialTheme.colorScheme
    val glassShape = liquidGlassShape(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        defaultShape = MaterialTheme.shapes.medium,
        preview = previewGlass,
    )
    val renderGlass = glassEnabled && isLiquidGlassSurfaceEffectivelyEnabled(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        preview = previewGlass,
        platformSupported = if (previewGlass) isLiquidGlassAvailable() else isLiquidGlassSupported(),
    )
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .then(
                if (renderGlass) {
                    Modifier.liquidGlassForSurface(
                        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
                        shape = glassShape,
                        tint = colorScheme.surface.copy(alpha = 0.18f),
                        fallback = tokens.colors.surfaceCard,
                        blurRadius = 12.dp,
                        refractionHeight = 6.dp,
                        refractionAmount = 9.dp,
                        withShadow = true,
                        preview = previewGlass,
                    )
                } else Modifier,
            )
            .then(
                if (selectedPreviewSurface == LiquidGlassSurface.LIBRARY_CLOUD_CARDS) {
                    Modifier.border(2.dp, colorScheme.primary, glassShape)
                } else Modifier,
            ),
        shape = glassShape,
        color = if (renderGlass) Color.Transparent else colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(Res.string.action_back),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(Res.string.cloud_library_file_picker_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CloudLibraryMetadataPill(label = item.providerName)
                    CloudLibraryMetadataPill(label = cloudLibraryTypeLabel(item.type))
                }
            }
        }
    }
}

@Composable
private fun CloudLibraryFileRow(
    file: CloudLibraryFile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glassEnabled: Boolean = false,
    previewGlass: Boolean = false,
    onPreviewSurfaceSelected: ((LiquidGlassSurface) -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    val colorScheme = MaterialTheme.colorScheme
    val glassShape = liquidGlassShape(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        defaultShape = RoundedCornerShape(16.dp),
        preview = previewGlass,
    )
    val renderGlass = glassEnabled && isLiquidGlassSurfaceEffectivelyEnabled(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        preview = previewGlass,
        platformSupported = if (previewGlass) isLiquidGlassAvailable() else isLiquidGlassSupported(),
    )
    val fileActionDescription = stringResource(Res.string.cloud_library_play_file_named, file.name)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 80.dp)
            .then(
                if (renderGlass) {
                    Modifier.liquidGlassForSurface(
                        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
                        shape = glassShape,
                        tint = colorScheme.surface.copy(alpha = 0.16f),
                        fallback = tokens.colors.surfaceCard,
                        blurRadius = 12.dp,
                        refractionHeight = 6.dp,
                        refractionAmount = 9.dp,
                        withShadow = true,
                        preview = previewGlass,
                    )
                } else {
                    Modifier
                },
            )
            .semantics(mergeDescendants = true) {
                contentDescription = fileActionDescription
            }
            .clickable(
                role = Role.Button,
                onClick = {
                    onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_CLOUD_CARDS)
                    onClick()
                },
            ),
        shape = glassShape,
        color = if (renderGlass) Color.Transparent else colorScheme.surfaceContainerLow,
        border = if (renderGlass) null else BorderStroke(
            1.dp,
            colorScheme.outlineVariant.copy(alpha = 0.32f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(14.dp),
                color = colorScheme.secondaryContainer,
                contentColor = colorScheme.onSecondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (renderGlass) tokens.colors.textPrimary else colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val fileDetail = file.sizeBytes?.let(::formatCloudBytes)
                    ?: file.mimeType?.takeIf(String::isNotBlank)
                if (!fileDetail.isNullOrBlank()) {
                    Text(
                        text = fileDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (renderGlass) tokens.colors.textSecondary else colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                modifier = Modifier.size(48.dp),
                shape = CircleShape,
                color = colorScheme.primaryContainer,
                contentColor = colorScheme.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun cloudLibrarySubtitle(item: CloudLibraryItem): String {
    val fileLine = when (val playableCount = item.playableFiles.size) {
        0 -> stringResource(Res.string.cloud_library_no_playable_files)
        1 -> item.playableFiles.first().name
        else -> stringResource(Res.string.cloud_library_playable_file_count, playableCount)
    }
    return fileLine
}

@Composable
private fun cloudLibraryStatusLine(item: CloudLibraryItem): String {
    val fallback = if (item.playableFiles.isEmpty()) {
        stringResource(Res.string.cloud_library_no_playable_files)
    } else {
        stringResource(Res.string.cloud_library_status_ready)
    }
    return listOfNotNull(
        item.status?.toDisplayStatus(),
        item.sizeBytes?.let(::formatCloudBytes),
        item.progressFraction?.let { formatDownloadPercent(it) },
    ).joinToString(" • ").ifBlank { fallback }
}

@Composable
private fun cloudLibraryTypeLabel(type: CloudLibraryItemType): String =
    when (type) {
        CloudLibraryItemType.Torrent -> stringResource(Res.string.cloud_library_type_torrents)
        CloudLibraryItemType.Usenet -> stringResource(Res.string.cloud_library_type_usenet)
        CloudLibraryItemType.WebDownload -> stringResource(Res.string.cloud_library_type_web)
        CloudLibraryItemType.File -> stringResource(Res.string.cloud_library_type_files)
    }

private fun formatCloudBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 ${localizedByteUnit("B")}"
    val kib = 1024.0
    val mib = kib * 1024.0
    val gib = mib * 1024.0
    val value = bytes.toDouble()
    return when {
        value >= gib -> "${((value / gib) * 10.0).toInt() / 10.0} ${localizedByteUnit("GB")}"
        value >= mib -> "${((value / mib) * 10.0).toInt() / 10.0} ${localizedByteUnit("MB")}"
        value >= kib -> "${((value / kib) * 10.0).toInt() / 10.0} ${localizedByteUnit("KB")}"
        else -> "$bytes ${localizedByteUnit("B")}"
    }
}

private fun String.toDisplayStatus(): String =
    replace('_', ' ')
        .lowercase()
        .replaceFirstChar { it.titlecase() }

@Composable
private fun CloudLibrarySkeletonToolbar(
    modifier: Modifier = Modifier,
) {
    val brush = rememberCloudLibrarySkeletonBrush()
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CloudSkeletonBlock(brush = brush, width = 112.dp, height = 36.dp, cornerRadius = 12.dp)
            CloudSkeletonBlock(brush = brush, width = 92.dp, height = 36.dp, cornerRadius = 12.dp)
        }
    }
}

@Composable
private fun CloudLibrarySkeletonRow(
    modifier: Modifier = Modifier,
) {
    val brush = rememberCloudLibrarySkeletonBrush()
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CloudSkeletonBlock(
                        brush = brush,
                        modifier = Modifier.fillMaxWidth(0.74f),
                        height = 18.dp,
                        cornerRadius = 6.dp,
                    )
                    CloudSkeletonBlock(
                        brush = brush,
                        modifier = Modifier.fillMaxWidth(0.9f),
                        height = 14.dp,
                        cornerRadius = 6.dp,
                    )
                    CloudSkeletonBlock(
                        brush = brush,
                        modifier = Modifier.fillMaxWidth(0.52f),
                        height = 12.dp,
                        cornerRadius = 6.dp,
                    )
                }
                CloudSkeletonBlock(brush = brush, width = 48.dp, height = 48.dp, cornerRadius = 24.dp)
            }
        }
    }
}

@Composable
private fun rememberCloudLibrarySkeletonBrush(): Brush {
    val shimmerColors = listOf(
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f),
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
    )
    val translateAnim by rememberScreenActiveInfiniteFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
    )
    return Brush.linearGradient(
        colors = shimmerColors,
        start = Offset(translateAnim - 200f, 0f),
        end = Offset(translateAnim, 0f),
    )
}

@Composable
private fun CloudSkeletonBlock(
    brush: Brush,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    height: Dp,
    cornerRadius: Dp,
) {
    val sizeModifier = if (width != null) {
        modifier.size(width = width, height = height)
    } else {
        modifier.height(height)
    }
    Box(
        modifier = sizeModifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(brush),
    )
}

/**
 * Shared glass container for the live release-calendar dialog and Studio preview.
 * Keeping geometry, tint, blur, fallback and surface settings in one place prevents the preview
 * from drifting away from the actual popup.
 */
@Composable
internal fun LibraryCalendarGlassSurface(
    modifier: Modifier = Modifier,
    previewGlass: Boolean = false,
    selectedPreview: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable (glassEnabled: Boolean) -> Unit,
) {
    val surface = LiquidGlassSurface.LIBRARY_CALENDAR
    val platformSupported = if (previewGlass) isLiquidGlassAvailable() else isLiquidGlassSupported()
    val surfaceEnabled = isLiquidGlassSurfaceEffectivelyEnabled(
        surface = surface,
        preview = previewGlass,
        platformSupported = platformSupported,
    )
    val glassEnabled = shouldRenderLibraryCalendarGlass(
        surfaceEnabled = surfaceEnabled,
        backdropReady = isLiquidGlassBackdropReady(LocalLiquidGlassBackdrop.current),
    )
    val shape = liquidGlassShape(
        surface = surface,
        defaultShape = RoundedCornerShape(28.dp),
        preview = previewGlass,
    )
    LiquidGlassTextContrastScope(enabled = glassEnabled) {
        Surface(
            modifier = modifier
                .then(
                    if (glassEnabled) {
                    Modifier.liquidGlassForSurface(
                        surface = surface,
                        shape = shape,
                        tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.28f),
                        fallback = MaterialTheme.colorScheme.surface,
                        blurRadius = 20.dp,
                        refractionHeight = 3.dp,
                        refractionAmount = 5.dp,
                        withHighlight = true,
                        withShadow = false,
                        preview = previewGlass,
                    )
                } else {
                    Modifier
                },
            )
            .then(
                if (selectedPreview) {
                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape)
                } else {
                    Modifier
                },
            )
            .then(onClick?.let { click -> Modifier.clickable(onClick = click) } ?: Modifier),
        shape = shape,
        color = if (glassEnabled) Color.Transparent else MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 18.dp,
        content = { content(glassEnabled) },
    )
    }
}

/**
 * Compact preview of the same calendar panel used by the live Library dialog. It intentionally
 * shares the actual popup surface so Studio changes show immediately on the matching live surface.
 */
@Composable
internal fun LibraryCalendarGlassPreview(
    modifier: Modifier = Modifier,
    selectedPreview: Boolean,
    onSelect: () -> Unit,
    onDismissPreview: () -> Unit,
) {
    val today = remember {
        parseLibraryCalendarDate(CurrentDateProvider.todayIsoDate())
            ?: LibraryCalendarDate(1970, 1, 1)
    }
    val initialMonth = remember { initialLibraryCalendarMonth() }
    var visibleMonth by remember(initialMonth) { mutableStateOf(initialMonth) }
    var selectedDateIso by remember(today.iso, initialMonth) {
        mutableStateOf(defaultLibraryCalendarSelection(emptyList(), initialMonth, today.iso).dateIso)
    }
    val selectedDate = parseLibraryCalendarDate(selectedDateIso)
    val noEventsByDate = remember { emptyMap<String, List<LibraryCalendarEvent>>() }
    LibraryCalendarGlassSurface(
        modifier = modifier,
        previewGlass = true,
        selectedPreview = selectedPreview,
        onClick = onSelect,
    ) { glassEnabled ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            LibraryCalendarTopBar(
                title = stringResource(Res.string.library_calendar_title),
                subtitle = stringResource(Res.string.library_calendar_exact_dates_only),
                onDismiss = onDismissPreview,
                onRefresh = onSelect,
                compact = true,
            )
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                item {
                    LibraryCalendarCard(
                        month = visibleMonth,
                        monthEventCount = 0,
                        eventsByDate = noEventsByDate,
                        selectedDateIso = selectedDateIso,
                        todayIso = today.iso,
                        glassEnabled = glassEnabled,
                        onPrevious = {
                            visibleMonth = visibleMonth.previous()
                            selectedDateIso = defaultLibraryCalendarSelection(
                                events = emptyList(),
                                month = visibleMonth,
                                todayIso = today.iso,
                            ).dateIso
                        },
                        onNext = {
                            visibleMonth = visibleMonth.next()
                            selectedDateIso = defaultLibraryCalendarSelection(
                                events = emptyList(),
                                month = visibleMonth,
                                todayIso = today.iso,
                            ).dateIso
                        },
                        onToday = {
                            visibleMonth = LibraryCalendarMonth(today.year, today.month)
                            selectedDateIso = today.iso
                        },
                        onDateSelected = { date ->
                            selectedDateIso = date.iso
                            onSelect()
                        },
                    )
                }
                libraryCalendarAgendaContent(
                    selectedDate = selectedDate,
                    selectedEvents = emptyList(),
                    todayIso = today.iso,
                    isLoading = false,
                    onEventClick = null,
                )
            }
        }
    }
}

@Composable
private fun LibraryReleaseCalendarPanel(
    events: List<LibraryCalendarEvent>,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onPosterClick: ((LibraryItem) -> Unit)?,
    onCalendarEpisodeClick: ((LibraryItem, Int?, Int?) -> Unit)?,
    onMonthRequested: (LibraryCalendarMonth) -> Unit,
    failedSeriesCount: Int = 0,
    onRefresh: (() -> Unit)? = null,
    onRetryFailed: (() -> Unit)? = null,
) {
    val today = remember { parseLibraryCalendarDate(CurrentDateProvider.todayIsoDate()) ?: LibraryCalendarDate(1970, 1, 1) }
    val todayIso = today.iso
    val initialMonth = remember { initialLibraryCalendarMonth() }
    var calendarSelection by remember(initialMonth, todayIso) {
        mutableStateOf(defaultLibraryCalendarSelection(events, initialMonth, todayIso))
    }
    var monthNavigationDirection by remember { mutableStateOf(1) }
    val visibleMonth = calendarSelection.month
    val selectedDateIso = calendarSelection.dateIso
    val monthEvents = remember(events, visibleMonth) {
        events
            .filter { event -> event.date.year == visibleMonth.year && event.date.month == visibleMonth.month }
            .sortedWith(compareBy<LibraryCalendarEvent> { it.date.iso }.thenBy { it.sortTitle.lowercase() })
    }
    val eventsByDate = remember(events) { events.groupBy { event -> event.date.iso } }
    val selectedEvents = eventsByDate[selectedDateIso].orEmpty()
    val handleEventClick: ((LibraryCalendarEvent) -> Unit)? = when {
        onCalendarEpisodeClick != null -> { event ->
            onDismiss()
            onCalendarEpisodeClick(event.item, event.seasonNumber, event.episodeNumber)
        }
        onPosterClick != null -> { event ->
            onDismiss()
            onPosterClick(event.item)
        }
        else -> null
    }
    val selectedDate = parseLibraryCalendarDate(selectedDateIso)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                )
                .padding(start = 16.dp, top = 16.dp, end = 16.dp),
        ) {
            val useHorizontalLayout = maxWidth >= 600.dp || maxWidth > maxHeight
            val panelHeight = if (useHorizontalLayout) {
                minOf(maxHeight, 500.dp)
            } else {
                minOf(maxHeight, 700.dp)
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(onClick = onDismiss),
            )

            LibraryCalendarGlassSurface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .height(panelHeight),
                onClick = {},
            ) { glassEnabled ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                ) {
                    LibraryCalendarTopBar(
                        title = stringResource(Res.string.library_calendar_title),
                        subtitle = stringResource(Res.string.library_calendar_exact_dates_only),
                        onDismiss = onDismiss,
                        isRefreshing = isLoading,
                        onRefresh = onRefresh,
                    )
                    val retryFailed = onRetryFailed ?: onRefresh
                    if (failedSeriesCount > 0 && !isLoading && retryFailed != null) {
                        LibraryCalendarFailureBanner(
                            failedSeriesCount = failedSeriesCount,
                            onRetry = retryFailed,
                        )
                    }

                    when {
                        events.isEmpty() && isLoading -> LibraryCalendarLoadingState()
                        events.isEmpty() -> LibraryCalendarEmptyState()
                        useHorizontalLayout -> {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                LazyColumn(modifier = Modifier.weight(1f)) {
                                    item {
                                        AnimatedContent(
                                            targetState = visibleMonth,
                                            transitionSpec = {
                                                val direction = monthNavigationDirection
                                                (slideInHorizontally { width -> direction * width } togetherWith
                                                    slideOutHorizontally { width -> -direction * width })
                                            },
                                            label = "library-calendar-month",
                                        ) { animatedMonth ->
                                        LibraryCalendarCard(
                                            month = animatedMonth,
                                            monthEventCount = monthEvents.size,
                                            eventsByDate = eventsByDate,
                                            selectedDateIso = selectedDateIso,
                                            todayIso = todayIso,
                                            glassEnabled = glassEnabled,
                                            onPrevious = {
                                                monthNavigationDirection = -1
                                                onMonthRequested(visibleMonth.previous())
                                                calendarSelection = defaultLibraryCalendarSelection(
                                                    events = events,
                                                    month = visibleMonth.previous(),
                                                    todayIso = todayIso,
                                                )
                                            },
                                            onNext = {
                                                monthNavigationDirection = 1
                                                onMonthRequested(visibleMonth.next())
                                                calendarSelection = defaultLibraryCalendarSelection(
                                                    events = events,
                                                    month = visibleMonth.next(),
                                                    todayIso = todayIso,
                                                )
                                            },
                                            onToday = {
                                                calendarSelection = LibraryCalendarSelection(
                                                    month = LibraryCalendarMonth(today.year, today.month),
                                                    dateIso = todayIso,
                                                )
                                            },
                                            onDateSelected = { date ->
                                                calendarSelection = calendarSelection.copy(dateIso = date.iso)
                                            },
                                        )
                                        }
                                    }
                                }
                                LazyColumn(modifier = Modifier.weight(1f)) {
                                    libraryCalendarAgendaContent(
                                        selectedDate = selectedDate,
                                        selectedEvents = selectedEvents,
                                        todayIso = todayIso,
                                        isLoading = isLoading,
                                        onEventClick = handleEventClick,
                                    )
                                }
                            }
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            ) {
                                item {
                                    AnimatedContent(
                                        targetState = visibleMonth,
                                        transitionSpec = {
                                            val direction = monthNavigationDirection
                                            (slideInHorizontally { width -> direction * width } togetherWith
                                                slideOutHorizontally { width -> -direction * width })
                                        },
                                        label = "library-calendar-month",
                                    ) { animatedMonth ->
                                    LibraryCalendarCard(
                                        month = animatedMonth,
                                        monthEventCount = monthEvents.size,
                                        eventsByDate = eventsByDate,
                                        selectedDateIso = selectedDateIso,
                                        todayIso = todayIso,
                                        glassEnabled = glassEnabled,
                                        onPrevious = {
                                            monthNavigationDirection = -1
                                            onMonthRequested(visibleMonth.previous())
                                            calendarSelection = defaultLibraryCalendarSelection(
                                                events = events,
                                                month = visibleMonth.previous(),
                                                todayIso = todayIso,
                                            )
                                        },
                                        onNext = {
                                            monthNavigationDirection = 1
                                            onMonthRequested(visibleMonth.next())
                                            calendarSelection = defaultLibraryCalendarSelection(
                                                events = events,
                                                month = visibleMonth.next(),
                                                todayIso = todayIso,
                                            )
                                        },
                                        onToday = {
                                            calendarSelection = LibraryCalendarSelection(
                                                month = LibraryCalendarMonth(today.year, today.month),
                                                dateIso = todayIso,
                                            )
                                        },
                                        onDateSelected = { date ->
                                            calendarSelection = calendarSelection.copy(dateIso = date.iso)
                                        },
                                    )
                                    }
                                }
                                libraryCalendarAgendaContent(
                                    selectedDate = selectedDate,
                                    selectedEvents = selectedEvents,
                                    todayIso = todayIso,
                                    isLoading = isLoading,
                                    onEventClick = handleEventClick,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.libraryCalendarAgendaContent(
    selectedDate: LibraryCalendarDate?,
    selectedEvents: List<LibraryCalendarEvent>,
    todayIso: String,
    isLoading: Boolean,
    onEventClick: ((LibraryCalendarEvent) -> Unit)?,
) {
    item {
        Spacer(modifier = Modifier.height(4.dp))
        LibraryCalendarAgendaHeader(
            selectedDate = selectedDate,
            eventCount = selectedEvents.size,
        )
        Spacer(modifier = Modifier.height(12.dp))
    }
    if (selectedEvents.isEmpty()) {
        item { LibraryCalendarNoDayEvents() }
    } else {
        items(items = selectedEvents, key = { event -> event.key }) { event ->
            LibraryCalendarEventRow(
                event = event,
                todayIso = todayIso,
                onClick = onEventClick?.let { eventClick -> { eventClick(event) } },
            )
        }
    }
    if (isLoading) {
        item { LibraryCalendarInlineLoading() }
    }
    item { Spacer(modifier = Modifier.height(12.dp)) }
}

@Composable
private fun LibraryCalendarTopBar(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    isRefreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    compact: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = if (compact) 8.dp else 22.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 2.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 5.dp),
        ) {
            Text(
                text = title,
                style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onRefresh != null) {
            IconButton(
                onClick = onRefresh,
                enabled = !isRefreshing,
                modifier = Modifier.size(if (compact) 32.dp else 40.dp),
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(if (compact) 18.dp else 20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(Res.string.library_calendar_refresh),
                        modifier = Modifier.size(if (compact) 18.dp else 22.dp),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(if (compact) 32.dp else 40.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(Res.string.action_close),
                modifier = Modifier.size(if (compact) 18.dp else 22.dp),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun LibraryCalendarFailureBanner(
    failedSeriesCount: Int,
    onRetry: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 6.dp, end = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (failedSeriesCount == 1) {
                    stringResource(Res.string.library_calendar_failed_series_single)
                } else {
                    stringResource(Res.string.library_calendar_failed_series, failedSeriesCount)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRetry) {
                Text(
                    text = stringResource(Res.string.library_calendar_retry),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun LibraryCalendarGlyph(
    modifier: Modifier = Modifier,
    tint: Color,
    cutoutColor: Color,
) {
    Canvas(modifier = modifier) {
        val scale = size.minDimension / 14f
        fun x(value: Float) = value * scale
        fun y(value: Float) = value * scale

        drawRoundRect(
            color = tint,
            topLeft = Offset(x(1.5f), y(2.5f)),
            size = Size(x(11f), y(10f)),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(x(1.1f), y(1.1f)),
        )
        drawRect(
            color = cutoutColor,
            topLeft = Offset(x(2.6f), y(5.1f)),
            size = Size(x(8.8f), y(0.9f)),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(x(3.5f), y(1.3f)),
            size = Size(x(1.5f), y(3.1f)),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(x(0.7f), y(0.7f)),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(x(9f), y(1.3f)),
            size = Size(x(1.5f), y(3.1f)),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(x(0.7f), y(0.7f)),
        )

        val cell = x(1.15f)
        val gap = x(1.05f)
        val startX = x(4.1f)
        val startY = y(7.25f)
        repeat(3) { column ->
            repeat(2) { row ->
                drawRoundRect(
                    color = cutoutColor,
                    topLeft = Offset(startX + column * (cell + gap), startY + row * (cell + gap)),
                    size = Size(cell, cell),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(x(0.22f), y(0.22f)),
                )
            }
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
) {
    items(
        items = displaySections,
        key = { section -> "library-horizontal:${section.type}" },
    ) { section ->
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

internal fun LibraryItem.libraryReleaseInfoKey(): String = "${type.lowercase()}:$id"

@Composable
private fun LibraryCalendarLoadingState() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(28.dp),
            color = MaterialTheme.colorScheme.primary,
            strokeWidth = 2.dp,
        )
        Text(
            text = stringResource(Res.string.library_calendar_loading),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LibraryCalendarInlineLoading() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = MaterialTheme.colorScheme.primary,
            strokeWidth = 2.dp,
        )
    }
}

@Composable
private fun LibraryCalendarEmptyState() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.18f)),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(Res.string.library_calendar_empty_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(Res.string.library_calendar_empty_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LibraryCalendarCard(
    month: LibraryCalendarMonth,
    monthEventCount: Int,
    eventsByDate: Map<String, List<LibraryCalendarEvent>>,
    selectedDateIso: String?,
    todayIso: String,
    glassEnabled: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    onDateSelected: (LibraryCalendarDate) -> Unit,
) {
    val swipeModifier = Modifier.pointerInput(month) {
        var totalDrag = 0f
        detectHorizontalDragGestures(
            onDragStart = { totalDrag = 0f },
            onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount },
            onDragEnd = {
                when {
                    totalDrag <= -48f -> onNext()
                    totalDrag >= 48f -> onPrevious()
                }
            },
            onDragCancel = { totalDrag = 0f },
        )
    }
    Surface(
        modifier = swipeModifier.fillMaxWidth(),
        color = if (glassEnabled) {
            MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.22f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        shape = RoundedCornerShape(28.dp),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(
                alpha = if (glassEnabled) 0.28f else 0.48f,
            ),
        ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onPrevious,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = stringResource(Res.string.library_calendar_previous_month),
                        modifier = Modifier.size(22.dp),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp),
                ) {
                    Text(
                        text = month.displayTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = libraryCalendarReleaseCountText(monthEventCount),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    modifier = Modifier.clickable(role = Role.Button, onClick = onToday),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = RoundedCornerShape(50),
                ) {
                    Text(
                        text = stringResource(Res.string.library_calendar_today),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                IconButton(
                    onClick = onNext,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = stringResource(Res.string.library_calendar_next_month),
                        modifier = Modifier.size(22.dp),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            LibraryCalendarWeekdayHeader()
            LibraryCalendarMonthGrid(
                month = month,
                eventsByDate = eventsByDate,
                selectedDateIso = selectedDateIso,
                todayIso = todayIso,
                onDateSelected = onDateSelected,
            )
        }
    }
}

@Composable
private fun LibraryCalendarWeekdayHeader() {
    val labels = listOf(
        stringResource(Res.string.library_calendar_weekday_mon),
        stringResource(Res.string.library_calendar_weekday_tue),
        stringResource(Res.string.library_calendar_weekday_wed),
        stringResource(Res.string.library_calendar_weekday_thu),
        stringResource(Res.string.library_calendar_weekday_fri),
        stringResource(Res.string.library_calendar_weekday_sat),
        stringResource(Res.string.library_calendar_weekday_sun),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
    ) {
        labels.forEach { label ->
            Text(
                text = label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.68f),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
private fun LibraryCalendarMonthGrid(
    month: LibraryCalendarMonth,
    eventsByDate: Map<String, List<LibraryCalendarEvent>>,
    selectedDateIso: String?,
    todayIso: String,
    onDateSelected: (LibraryCalendarDate) -> Unit,
) {
    val cells = remember(month) { libraryCalendarCells(month) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        cells.chunked(7).forEach { week ->
            Row(
                modifier = Modifier.fillMaxWidth(),
            ) {
                week.forEach { date ->
                    if (date == null) {
                        Spacer(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp),
                        )
                    } else {
                        val dayEvents = eventsByDate[date.iso].orEmpty()
                        val hasEvents = dayEvents.isNotEmpty()
                        val isSelected = selectedDateIso == date.iso
                        val isToday = todayIso == date.iso
                        val dayAccessibilityDescription = libraryCalendarDayAccessibilityDescription(
                            dateLabel = displayLibraryCalendarEventDate(date),
                            todayLabel = if (isToday) stringResource(Res.string.library_calendar_today) else null,
                            releaseCountLabel = if (hasEvents) libraryCalendarReleaseCountText(dayEvents.size) else null,
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clickable(role = Role.Button) { onDateSelected(date) }
                                .semantics {
                                    contentDescription = dayAccessibilityDescription
                                    selected = isSelected
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            val dayColor = when {
                                isSelected -> MaterialTheme.colorScheme.onPrimary
                                hasEvents || isToday -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                    )
                                    .then(
                                        if (!isSelected && isToday) {
                                            Modifier.border(
                                                BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary),
                                                RoundedCornerShape(13.dp),
                                            )
                                        } else {
                                            Modifier
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = date.day.toString(),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = dayColor,
                                    fontWeight = if (hasEvents) FontWeight.Bold else FontWeight.Normal,
                                    modifier = if (hasEvents && isSelected) {
                                        Modifier.padding(bottom = 6.dp)
                                    } else {
                                        Modifier
                                    },
                                )
                                if (hasEvents && !isToday) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = if (isSelected) 5.dp else 2.dp)
                                            .size(4.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isSelected) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.primary
                                                },
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryCalendarAgendaHeader(
    selectedDate: LibraryCalendarDate?,
    eventCount: Int,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = stringResource(Res.string.library_calendar_agenda),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = selectedDate?.let(::displayLibraryCalendarEventDate).orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            shape = RoundedCornerShape(50),
        ) {
            Text(
                text = libraryCalendarReleaseCountText(eventCount),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

internal fun libraryCalendarDayAccessibilityDescription(
    dateLabel: String,
    todayLabel: String?,
    releaseCountLabel: String?,
): String = listOfNotNull(dateLabel, todayLabel, releaseCountLabel)
    .filter { it.isNotBlank() }
    .joinToString(separator = ", ")

@Composable
private fun libraryCalendarReleaseCountText(count: Int): String =
    if (count == 1) {
        stringResource(Res.string.library_calendar_release_count_single)
    } else {
        stringResource(Res.string.library_calendar_release_count, count)
    }

@Composable
private fun LibraryCalendarNoDayEvents() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(42.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = RoundedCornerShape(14.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    LibraryCalendarGlyph(
                        modifier = Modifier.size(19.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        cutoutColor = MaterialTheme.colorScheme.primaryContainer,
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = stringResource(Res.string.library_calendar_no_day_events_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(Res.string.library_calendar_no_day_events_message),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LibraryCalendarEventRow(
    event: LibraryCalendarEvent,
    todayIso: String,
    onClick: (() -> Unit)?,
) {
    val isUpcoming = event.date.iso > todayIso
    val modifier = if (onClick != null) {
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    } else {
        Modifier.fillMaxWidth()
    }
    Surface(
        modifier = modifier.padding(bottom = 10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LibraryCalendarEventArtwork(event = event)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                event.subtitle?.let { subtitle ->
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = stringResource(
                        if (isUpcoming) {
                            Res.string.library_calendar_upcoming
                        } else {
                            Res.string.library_calendar_available
                        },
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (onClick != null) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LibraryCalendarEventArtwork(event: LibraryCalendarEvent) {
    Box(
        modifier = Modifier
            .size(width = 104.dp, height = 62.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (!event.imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = event.imageUrl,
                contentDescription = event.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = RoundedCornerShape(14.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "${event.date.day} ${localizedShortMonthName(event.date.month)}",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

private data class LibraryCalendarEvent(
    val key: String,
    val date: LibraryCalendarDate,
    val rawReleaseInfo: String,
    val item: LibraryItem,
    val title: String,
    val subtitle: String? = null,
    val imageUrl: String? = null,
    val sortTitle: String = title,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
)

private data class LibraryCalendarSelection(
    val month: LibraryCalendarMonth,
    val dateIso: String,
)

private data class LibraryCalendarDate(
    val year: Int,
    val month: Int,
    val day: Int,
) {
    val iso: String = "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
}

private data class LibraryCalendarMonth(
    val year: Int,
    val month: Int,
) {
    val key: String = "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}"
    val displayTitle: String = "${localizedMonthName(month)} $year"

    fun previous(): LibraryCalendarMonth =
        if (month == 1) LibraryCalendarMonth(year - 1, 12) else copy(month = month - 1)

    fun next(): LibraryCalendarMonth =
        if (month == 12) LibraryCalendarMonth(year + 1, 1) else copy(month = month + 1)
}

internal fun shouldClearLibraryCalendarWarmingState(
    currentCacheKey: String?,
    requestedCacheKey: String,
    isWarming: Boolean,
    fullWarmInProgress: Boolean,
): Boolean = currentCacheKey == requestedCacheKey && isWarming && !fullWarmInProgress

internal fun shouldUseLibraryReleaseCalendarSnapshot(
    requestedCacheKey: String,
    snapshotCacheKey: String?,
): Boolean = snapshotCacheKey == requestedCacheKey

internal fun shouldApplyLibraryCalendarWarmResult(
    requestedCacheKey: String,
    currentCacheKey: String,
    requestedGeneration: Long,
    currentGeneration: Long,
): Boolean = requestedCacheKey == currentCacheKey && requestedGeneration == currentGeneration

private data class LibraryReleaseCalendarCacheState(
    val cacheKey: String? = null,
    val events: List<LibraryCalendarEvent> = emptyList(),
    val isWarming: Boolean = false,
    val isReady: Boolean = false,
    val loadedMonthKeys: Set<String> = emptySet(),
    val builtOnIsoDate: String? = null,
    val addonSignature: String? = null,
    val failedSeriesKeys: Set<String> = emptySet(),
)

private object LibraryReleaseCalendarCache {
    private val retryDelaysMs = longArrayOf(60_000L, 5L * 60_000L, 15L * 60_000L)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(LibraryReleaseCalendarCacheState())
    private val persistenceMutex = Mutex()
    val state: StateFlow<LibraryReleaseCalendarCacheState> = _state.asStateFlow()

    private var lastItems: List<LibraryItem> = emptyList()
    private var warmGeneration = 0L
    private var warmJob: Job? = null
    private var warmJobKey: String? = null
    private var monthJob: Job? = null
    private var lastForcedRefreshAtEpochMs = 0L
    private var lastRetryAtEpochMs = 0L
    private val seriesRefetchedAtEpochMs = mutableMapOf<String, Long>()
    private var retryJob: Job? = null
    private var retryAttempt = 0
    private var addonWatcher: Job? = null

    fun cacheKeyFor(items: List<LibraryItem>): String {
        val nearbyMonths = libraryCalendarWarmMonthKeys().joinToString(separator = ",")
        val itemFingerprint = items.joinToString(separator = "|") { item ->
            "${item.type}:${item.id}:${item.releaseInfo.orEmpty()}"
        }
        return "${ProfileRepository.activeProfileId}:$nearbyMonths:$itemFingerprint"
    }

    suspend fun warm(items: List<LibraryItem>) {
        if (items.isEmpty()) {
            lastItems = emptyList()
            warmGeneration += 1
            warmJob?.cancelAndJoin()
            warmJob = null
            warmJobKey = null
            monthJob?.cancelAndJoin()
            monthJob = null
            resetRetry()
            _state.value = LibraryReleaseCalendarCacheState()
            return
        }
        lastItems = items
        ensureAddonWatcher()
        requestWarm(items)?.join()
    }

    suspend fun forceRefresh(items: List<LibraryItem>) {
        if (items.isEmpty()) return
        lastItems = items
        ensureAddonWatcher()
        warmJob?.takeIf { it.isActive }?.let { running ->
            running.join()
            return
        }
        val now = WatchedClock.nowEpochMs()
        if (now - lastForcedRefreshAtEpochMs < LIBRARY_CALENDAR_FORCE_REFRESH_COOLDOWN_MS) return
        lastForcedRefreshAtEpochMs = now
        monthJob?.cancel()
        monthJob = null
        resetRetry()
        val cacheKey = cacheKeyFor(items)
        val generation = ++warmGeneration
        warmJobKey = cacheKey
        val job = scope.launch { runWarm(items, cacheKey, generation, forceFull = true) }
        warmJob = job
        job.join()
    }

    suspend fun clearAndRebuild() {
        warmGeneration += 1
        warmJob?.cancelAndJoin()
        warmJob = null
        warmJobKey = null
        monthJob?.cancelAndJoin()
        monthJob = null
        resetRetry()
        seriesRefetchedAtEpochMs.clear()
        lastForcedRefreshAtEpochMs = 0L
        lastRetryAtEpochMs = 0L
        _state.value = LibraryReleaseCalendarCacheState()
        withContext(Dispatchers.Default) { LibraryReleaseScheduleStorage.savePayload("") }
        lastItems.takeIf { it.isNotEmpty() }?.let { items -> requestWarm(items) }
    }

    suspend fun retryFailed(items: List<LibraryItem>) {
        if (items.isEmpty()) return
        lastItems = items
        val now = WatchedClock.nowEpochMs()
        if (now - lastRetryAtEpochMs < LIBRARY_CALENDAR_RETRY_COOLDOWN_MS) return
        lastRetryAtEpochMs = now
        resetRetry()
        requestWarm(items)?.join()
    }

    private fun shouldBypassMetaCacheOnForce(
        item: LibraryItem,
        failedSeriesKeys: Set<String>,
        seriesWithUpcomingEpisodes: Set<String>,
        now: Long,
    ): Boolean {
        val key = item.librarySeriesKey()
        if (key in failedSeriesKeys || key in seriesWithUpcomingEpisodes) return true
        val refetchedAt = seriesRefetchedAtEpochMs[key] ?: return true
        return now - refetchedAt >= LIBRARY_CALENDAR_FORCE_REUSE_WINDOW_MS
    }

    fun refreshIfStale() {
        val items = lastItems.takeIf { it.isNotEmpty() } ?: return
        requestWarm(items)
    }

    suspend fun ensureMonth(items: List<LibraryItem>, monthKey: String) {
        val cacheKey = cacheKeyFor(items)
        val current = _state.value
        if (current.cacheKey != cacheKey || monthKey in current.loadedMonthKeys) return
        if (warmJob?.isActive == true || monthJob?.isActive == true) return
        val job = scope.launch {
            val initial = _state.value
            if (initial.cacheKey != cacheKey) return@launch
            _state.value = initial.copy(isWarming = true)
            try {
                val result = buildLibraryReleaseCalendarEvents(items, setOf(monthKey))
                val latest = _state.value
                if (latest.cacheKey == cacheKey) {
                    _state.value = latest.copy(
                        events = (latest.events + result.events).sortedLibraryCalendarEvents(),
                        loadedMonthKeys = if (result.failedSeriesKeys.isEmpty()) {
                            latest.loadedMonthKeys + monthKey
                        } else {
                            latest.loadedMonthKeys
                        },
                    )
                    val snapshot = _state.value
                    persist(snapshot) {
                        _state.value == snapshot && cacheKeyFor(items) == cacheKey
                    }
                }
            } finally {
                val latest = _state.value
                if (
                    shouldClearLibraryCalendarWarmingState(
                        currentCacheKey = latest.cacheKey,
                        requestedCacheKey = cacheKey,
                        isWarming = latest.isWarming,
                        fullWarmInProgress = warmJob?.isActive == true,
                    )
                ) {
                    _state.value = latest.copy(isWarming = false)
                }
            }
        }
        monthJob = job
        job.join()
    }

    private fun isFresh(state: LibraryReleaseCalendarCacheState, cacheKey: String, signature: String): Boolean =
        state.cacheKey == cacheKey &&
            state.isReady &&
            state.failedSeriesKeys.isEmpty() &&
            state.builtOnIsoDate == CurrentDateProvider.todayIsoDate() &&
            state.addonSignature == signature

    private fun requestWarm(items: List<LibraryItem>): Job? {
        val cacheKey = cacheKeyFor(items)
        if (isFresh(_state.value, cacheKey, currentLibraryAddonSignature(AddonRepository.uiState.value))) return null
        warmJob?.takeIf { job -> job.isActive && warmJobKey == cacheKey }?.let { return it }
        warmJob?.cancel()
        monthJob?.cancel()
        monthJob = null
        val generation = ++warmGeneration
        warmJobKey = cacheKey
        return scope.launch { runWarm(items, cacheKey, generation) }.also { warmJob = it }
    }

    private suspend fun runWarm(
        items: List<LibraryItem>,
        cacheKey: String,
        generation: Long,
        forceFull: Boolean = false,
    ) {
        val today = CurrentDateProvider.todayIsoDate()
        val targetMonthKeys = libraryCalendarWarmMonthKeys()
        val inMemory = _state.value.takeIf { it.cacheKey == cacheKey }
        _state.value = LibraryReleaseCalendarCacheState(
            cacheKey = cacheKey,
            events = (inMemory?.events.orEmpty().filter { event -> event.key.startsWith("episode:") } +
                buildLibraryReleaseCalendarFallbackEvents(items)).sortedLibraryCalendarEvents(),
            isWarming = true,
            loadedMonthKeys = inMemory?.loadedMonthKeys.orEmpty(),
            builtOnIsoDate = inMemory?.builtOnIsoDate,
            addonSignature = inMemory?.addonSignature,
            failedSeriesKeys = inMemory?.failedSeriesKeys.orEmpty(),
            isReady = inMemory?.isReady == true,
        )

        try {
            val persisted = if (inMemory == null) {
                withContext(Dispatchers.Default) { LibraryReleaseSchedulePersistence.load(items) }
            } else {
                null
            }
            if (!isCurrentWarm(items, cacheKey, generation)) return
            val matchingPersisted = persisted?.takeIf { restored ->
                shouldUseLibraryReleaseCalendarSnapshot(cacheKey, restored.cacheKey)
            }
            val previousEvents = inMemory?.events ?: matchingPersisted?.events
                ?: buildLibraryReleaseCalendarFallbackEvents(items)
            _state.value = _state.value.copy(
                events = (previousEvents.filter { event -> event.key.startsWith("episode:") } +
                    buildLibraryReleaseCalendarFallbackEvents(items)).sortedLibraryCalendarEvents(),
            )

            awaitLibraryAddonsSettled()
            if (!isCurrentWarm(items, cacheKey, generation)) return
            val signature = currentLibraryAddonSignature(AddonRepository.uiState.value)
            val previousBuild = inMemory?.takeIf { it.isReady }
                ?: matchingPersisted?.let { restored ->
                    LibraryReleaseCalendarCacheState(
                        cacheKey = cacheKey,
                        events = restored.events,
                        isReady = true,
                        loadedMonthKeys = restored.loadedMonthKeys,
                        builtOnIsoDate = restored.savedOnIsoDate,
                        addonSignature = restored.addonSignature,
                        failedSeriesKeys = restored.failedSeriesKeys,
                    )
                }

            if (!forceFull && previousBuild != null && isFresh(previousBuild, cacheKey, signature)) {
                _state.value = previousBuild
                resetRetry()
                return
            }

            val sameBuildContext = !forceFull &&
                previousBuild != null &&
                previousBuild.builtOnIsoDate == today &&
                previousBuild.addonSignature == signature &&
                previousBuild.loadedMonthKeys.containsAll(targetMonthKeys)
            val next = if (sameBuildContext && previousBuild != null) {
                val retried = previousBuild.failedSeriesKeys
                val result = buildLibraryReleaseCalendarEvents(items, targetMonthKeys, onlySeriesKeys = retried)
                val recovered = retried - result.failedSeriesKeys
                previousBuild.copy(
                    events = (previousBuild.events.filterNot { event ->
                        event.key.startsWith("episode:") && event.item.librarySeriesKey() in recovered
                    } + result.events).withoutSupersededFallbacks(targetMonthKeys),
                    failedSeriesKeys = result.failedSeriesKeys,
                )
            } else {
                val addonsChanged =
                    previousBuild?.addonSignature != null && previousBuild.addonSignature != signature
                val now = WatchedClock.nowEpochMs()
                val previouslyFailed = previousBuild?.failedSeriesKeys.orEmpty()
                val seriesWithUpcomingEpisodes = previousEvents
                    .filter { event -> event.key.startsWith("episode:") && event.date.iso >= today }
                    .map { event -> event.item.librarySeriesKey() }
                    .toSet()
                val bypassMetaCacheFor: (LibraryItem) -> Boolean = when {
                    addonsChanged -> { _ -> true }
                    forceFull -> { item ->
                        shouldBypassMetaCacheOnForce(item, previouslyFailed, seriesWithUpcomingEpisodes, now)
                    }
                    else -> { _ -> false }
                }
                val result = buildLibraryReleaseCalendarEvents(
                    items = items,
                    targetMonthKeys = targetMonthKeys,
                    bypassMetaCacheFor = bypassMetaCacheFor,
                )
                if (forceFull || addonsChanged) {
                    items.filter { item ->
                        item.isLibrarySeries() &&
                            item.librarySeriesKey() !in result.failedSeriesKeys &&
                            bypassMetaCacheFor(item)
                    }.forEach { item -> seriesRefetchedAtEpochMs[item.librarySeriesKey()] = now }
                }
                val preserved = previousEvents.filter { event ->
                    event.key.startsWith("episode:") &&
                        event.item.librarySeriesKey() in result.failedSeriesKeys &&
                        event.date.iso.take(7) in targetMonthKeys
                }
                LibraryReleaseCalendarCacheState(
                    cacheKey = cacheKey,
                    events = (result.events + preserved).sortedLibraryCalendarEvents(),
                    isReady = true,
                    loadedMonthKeys = targetMonthKeys,
                    builtOnIsoDate = today,
                    addonSignature = signature,
                    failedSeriesKeys = result.failedSeriesKeys,
                )
            }

            if (!isCurrentWarm(items, cacheKey, generation)) return
            _state.value = next
            persist(next) {
                isCurrentWarm(items, cacheKey, generation) && _state.value == next
            }
            if (next.failedSeriesKeys.isEmpty()) resetRetry() else scheduleRetry()
        } finally {
            if (
                isCurrentWarm(items, cacheKey, generation) &&
                _state.value.cacheKey == cacheKey &&
                _state.value.isWarming
            ) {
                _state.value = _state.value.copy(isWarming = false)
            }
        }
    }

    private fun isCurrentWarm(
        items: List<LibraryItem>,
        cacheKey: String,
        generation: Long,
    ): Boolean = shouldApplyLibraryCalendarWarmResult(
        requestedCacheKey = cacheKey,
        currentCacheKey = cacheKeyFor(items),
        requestedGeneration = generation,
        currentGeneration = warmGeneration,
    )

    private suspend fun persist(
        snapshot: LibraryReleaseCalendarCacheState,
        shouldPersist: () -> Boolean = { true },
    ) {
        persistenceMutex.lock()
        try {
            if (!shouldPersist()) return
            withContext(Dispatchers.Default) { LibraryReleaseSchedulePersistence.save(snapshot) }
        } finally {
            persistenceMutex.unlock()
        }
    }

    private fun scheduleRetry() {
        if (retryJob?.isActive == true) return
        val delayMs = retryDelaysMs.getOrNull(retryAttempt) ?: return
        retryAttempt += 1
        retryJob = scope.launch {
            delay(delayMs)
            refreshIfStale()
        }
    }

    private fun resetRetry() {
        retryAttempt = 0
        retryJob?.cancel()
        retryJob = null
    }

    private fun ensureAddonWatcher() {
        if (addonWatcher?.isActive == true) return
        addonWatcher = scope.launch {
            AddonRepository.uiState
                .map { addonState ->
                    if (addonState.addons.hasPendingEnabledManifests()) null else currentLibraryAddonSignature(addonState)
                }
                .distinctUntilChanged()
                .drop(1)
                .collect { signature ->
                    if (signature == null) return@collect
                    if (_state.value.addonSignature != signature) {
                        resetRetry()
                        refreshIfStale()
                    }
                }
        }
    }
}

private fun currentLibraryAddonSignature(state: AddonsUiState): String =
    state.addons
        .enabledAddons()
        .filter { addon -> addon.manifest?.resources?.any { resource -> resource.name == "meta" } == true }
        .map { addon -> addon.manifestUrl }
        .sorted()
        .joinToString(separator = "|")

private suspend fun awaitLibraryAddonsSettled() {
    AddonRepository.initialize()
    withTimeoutOrNull(LIBRARY_CALENDAR_ADDON_SETTLE_TIMEOUT_MS) {
        AddonRepository.uiState.first { state -> !state.addons.hasPendingEnabledManifests() }
    }
}

private const val LIBRARY_CALENDAR_ADDON_SETTLE_TIMEOUT_MS = 15_000L
private const val LIBRARY_CALENDAR_FETCH_CONCURRENCY = 4
private const val LIBRARY_CALENDAR_FORCE_REFRESH_COOLDOWN_MS = 5L * 60_000L
private const val LIBRARY_CALENDAR_RETRY_COOLDOWN_MS = 30_000L
private const val LIBRARY_CALENDAR_FORCE_REUSE_WINDOW_MS = 60L * 60_000L

private fun LibraryItem.librarySeriesKey(): String = "${type.lowercase()}:$id"

private fun List<LibraryCalendarEvent>.sortedLibraryCalendarEvents(): List<LibraryCalendarEvent> =
    distinctBy { it.key }
        .sortedWith(compareBy<LibraryCalendarEvent> { it.date.iso }.thenBy { it.sortTitle.lowercase() })

private fun List<LibraryCalendarEvent>.withoutSupersededFallbacks(
    targetMonthKeys: Set<String>,
): List<LibraryCalendarEvent> {
    val seriesWithEpisodes = filter { it.key.startsWith("episode:") }
        .map { it.item.librarySeriesKey() }
        .toSet()
    return filterNot { event ->
        !event.key.startsWith("episode:") &&
            event.date.iso.take(7) in targetMonthKeys &&
            event.item.isLibrarySeries() &&
            event.item.librarySeriesKey() in seriesWithEpisodes
    }.sortedLibraryCalendarEvents()
}

internal fun refreshLibraryReleaseScheduleIfStale() {
    LibraryReleaseCalendarCache.refreshIfStale()
}

internal suspend fun clearLibraryReleaseScheduleCache() {
    LibraryReleaseCalendarCache.clearAndRebuild()
}

internal suspend fun forceRefreshLibraryReleaseSchedule(items: List<LibraryItem>) {
    LibraryReleaseCalendarCache.forceRefresh(items)
}

private fun libraryCalendarWarmMonthKeys(): Set<String> {
    val currentMonth = initialLibraryCalendarMonth()
    return setOf(
        currentMonth.previous().key,
        currentMonth.key,
        currentMonth.next().key,
    )
}

private class LibraryCalendarBuildResult(
    val events: List<LibraryCalendarEvent>,
    val failedSeriesKeys: Set<String>,
)

private suspend fun buildLibraryReleaseCalendarEvents(
    items: List<LibraryItem>,
    targetMonthKeys: Set<String>,
    onlySeriesKeys: Set<String>? = null,
    bypassMetaCacheFor: (LibraryItem) -> Boolean = { false },
): LibraryCalendarBuildResult {
    val fallbackEvents = if (onlySeriesKeys == null) buildLibraryReleaseCalendarFallbackEvents(items) else emptyList()
    val episodes = buildLibraryEpisodeCalendarEvents(items, targetMonthKeys, onlySeriesKeys, bypassMetaCacheFor)
    return LibraryCalendarBuildResult(
        events = (episodes.events + fallbackEvents).withoutSupersededFallbacks(targetMonthKeys),
        failedSeriesKeys = episodes.failedSeriesKeys,
    )
}

private fun buildLibraryReleaseCalendarFallbackEvents(items: List<LibraryItem>): List<LibraryCalendarEvent> =
    items
        .asSequence()
        .mapNotNull { item ->
            val rawReleaseInfo = item.releaseInfo?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val date = parseLibraryCalendarDate(rawReleaseInfo) ?: return@mapNotNull null
            LibraryCalendarEvent(
                key = "item:${item.type}:${item.id}:${date.iso}",
                date = date,
                rawReleaseInfo = rawReleaseInfo,
                item = item,
                title = item.name,
                imageUrl = item.banner ?: item.poster,
                sortTitle = item.name,
            )
        }
        .sortedWith(compareBy<LibraryCalendarEvent> { it.date.iso }.thenBy { it.item.name.lowercase() })
        .toList()

private suspend fun buildLibraryEpisodeCalendarEvents(
    items: List<LibraryItem>,
    targetMonthKeys: Set<String>,
    onlySeriesKeys: Set<String>?,
    bypassMetaCacheFor: (LibraryItem) -> Boolean,
): LibraryCalendarBuildResult =
    coroutineScope {
        val permits = Semaphore(LIBRARY_CALENDAR_FETCH_CONCURRENCY)
        val results = items
            .filter(LibraryItem::isLibrarySeries)
            .filter { item -> onlySeriesKeys == null || item.librarySeriesKey() in onlySeriesKeys }
            .distinctBy { item -> item.librarySeriesKey() }
            .map { item ->
                async {
                    permits.withPermit {
                        val details = try {
                            MetaDetailsRepository.fetch(item.type, item.id, useCache = !bypassMetaCacheFor(item))
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Throwable) {
                            null
                        }
                        item to details
                    }
                }
            }
            .awaitAll()
        val events = mutableListOf<LibraryCalendarEvent>()
        val failed = mutableSetOf<String>()
        results.forEach { (item, details) ->
            if (details == null) {
                failed += item.librarySeriesKey()
                return@forEach
            }
            details.videos
                .mapNotNull { video -> video.toLibraryCalendarEvent(item) }
                .filterTo(events) { event -> event.date.iso.take(7) in targetMonthKeys }
        }
        LibraryCalendarBuildResult(events = events, failedSeriesKeys = failed)
    }

private fun MetaVideo.toLibraryCalendarEvent(item: LibraryItem): LibraryCalendarEvent? {
    val rawReleaseInfo = released?.takeIf { it.isNotBlank() } ?: return null
    val date = parseLibraryCalendarDate(rawReleaseInfo) ?: return null
    val seasonNumber = season?.takeIf { it > 0 }
    val episodeNumber = episode?.takeIf { it > 0 }
    val episodeLabel = when {
        seasonNumber != null && episodeNumber != null -> "S${seasonNumber}E${episodeNumber}"
        episodeNumber != null -> "E$episodeNumber"
        else -> null
    }
    val subtitle = listOfNotNull(episodeLabel, title.takeIf { it.isNotBlank() })
        .joinToString(" - ")
        .takeIf { it.isNotBlank() }
    return LibraryCalendarEvent(
        key = "episode:${item.type}:${item.id}:${season ?: 0}:${episode ?: id}:${date.iso}",
        date = date,
        rawReleaseInfo = rawReleaseInfo,
        item = item,
        title = item.name,
        subtitle = subtitle,
        imageUrl = thumbnail ?: item.banner ?: item.poster,
        sortTitle = "${item.name} ${season ?: 0} ${episode ?: 0} $title",
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
    )
}

private fun LibraryItem.isLibrarySeries(): Boolean =
    type.equals("series", ignoreCase = true) ||
        type.equals("tv", ignoreCase = true) ||
        type.equals("show", ignoreCase = true) ||
        type.equals("tvshow", ignoreCase = true)

private fun parseLibraryCalendarDate(raw: String?): LibraryCalendarDate? {
    val datePart = raw
        ?.trim()
        ?.substringBefore('T')
        ?.takeIf { it.length == 10 }
        ?: return null
    val parts = datePart.split('-')
    if (parts.size != 3) return null
    val year = parts[0].toIntOrNull()?.takeIf { it in 1000..9999 } ?: return null
    val month = parts[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
    val day = parts[2].toIntOrNull()?.takeIf { it in 1..daysInLibraryCalendarMonth(year, month) } ?: return null
    return LibraryCalendarDate(year, month, day)
}

private fun initialLibraryCalendarMonth(): LibraryCalendarMonth {
    val today = parseLibraryCalendarDate(CurrentDateProvider.todayIsoDate())
        ?: LibraryCalendarDate(1970, 1, 1)
    return LibraryCalendarMonth(today.year, today.month)
}

private fun defaultLibraryCalendarSelectedDate(
    monthEvents: List<LibraryCalendarEvent>,
    month: LibraryCalendarMonth,
    todayIso: String,
): String? {
    val isCurrentMonth = todayIso.take(7) == month.key
    return monthEvents
        .firstOrNull { event -> !isCurrentMonth || event.date.iso >= todayIso }
        ?.date
        ?.iso
        ?: monthEvents.firstOrNull()?.date?.iso
}

private fun defaultLibraryCalendarSelection(
    events: List<LibraryCalendarEvent>,
    month: LibraryCalendarMonth,
    todayIso: String,
): LibraryCalendarSelection {
    val monthEvents = events
        .filter { event -> event.date.year == month.year && event.date.month == month.month }
        .sortedWith(compareBy<LibraryCalendarEvent> { it.date.iso }.thenBy { it.sortTitle.lowercase() })
    return LibraryCalendarSelection(
        month = month,
        dateIso = defaultLibraryCalendarSelectedDate(monthEvents, month, todayIso)
            ?: LibraryCalendarDate(month.year, month.month, 1).iso,
    )
}

private fun displayLibraryCalendarEventDate(date: LibraryCalendarDate): String =
    "${localizedMonthName(date.month)} ${date.day}, ${date.year}"

private fun libraryCalendarCells(month: LibraryCalendarMonth): List<LibraryCalendarDate?> {
    val firstDayOffset = firstLibraryCalendarWeekdayOffset(month.year, month.month)
    val days = daysInLibraryCalendarMonth(month.year, month.month)
    val cells = MutableList<LibraryCalendarDate?>(firstDayOffset) { null }
    for (day in 1..days) {
        cells += LibraryCalendarDate(month.year, month.month, day)
    }
    while (cells.size < 42) {
        cells += null
    }
    return cells
}

private fun firstLibraryCalendarWeekdayOffset(year: Int, month: Int): Int {
    val epochDay = isoEpochDay(LibraryCalendarDate(year, month, 1).iso)
    val raw = (epochDay + 3L) % 7L
    return if (raw < 0L) (raw + 7L).toInt() else raw.toInt()
}

private fun daysInLibraryCalendarMonth(year: Int, month: Int): Int =
    when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if (isLibraryCalendarLeapYear(year)) 29 else 28
        else -> 30
    }

private fun isLibraryCalendarLeapYear(year: Int): Boolean =
    (year % 4 == 0 && year % 100 != 0) || year % 400 == 0

private fun isoEpochDay(date: String): Long {
    val year = date.substring(0, 4).toLong()
    val month = date.substring(5, 7).toLong()
    val day = date.substring(8, 10).toLong()

    val adjustedYear = year - if (month <= 2L) 1L else 0L
    val era = if (adjustedYear >= 0L) adjustedYear / 400L else (adjustedYear - 399L) / 400L
    val yearOfEra = adjustedYear - era * 400L
    val adjustedMonth = month + if (month > 2L) -3L else 9L
    val dayOfYear = (153L * adjustedMonth + 2L) / 5L + day - 1L
    val dayOfEra = yearOfEra * 365L + yearOfEra / 4L - yearOfEra / 100L + dayOfYear
    return era * 146_097L + dayOfEra - 719_468L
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

internal data class LibraryUpcomingEpisode(
    val key: String,
    val item: LibraryItem,
    val dateIso: String,
    val subtitle: String?,
    val imageUrl: String?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
)

internal suspend fun warmLibraryReleaseSchedule(items: List<LibraryItem>) {
    LibraryReleaseCalendarCache.warm(items)
}

internal fun libraryUpcomingEpisodesFlow(days: Int = 7): Flow<List<LibraryUpcomingEpisode>> =
    LibraryReleaseCalendarCache.state.map { state -> state.events.upcomingEpisodes(days) }

private fun List<LibraryCalendarEvent>.upcomingEpisodes(days: Int): List<LibraryUpcomingEpisode> {
    val today = parseLibraryCalendarDate(CurrentDateProvider.todayIsoDate()) ?: return emptyList()
    val windowIsoDates = (0 until days).map { offset -> libraryCalendarDatePlusDays(today, offset).iso }.toSet()
    return asSequence()
        .filter { event -> event.key.startsWith("episode:") && event.date.iso in windowIsoDates }
        .distinctBy { it.key }
        .sortedWith(compareBy<LibraryCalendarEvent> { it.date.iso }.thenBy { it.sortTitle.lowercase() })
        .map { event ->
            LibraryUpcomingEpisode(
                key = event.key,
                item = event.item,
                dateIso = event.date.iso,
                subtitle = event.subtitle,
                imageUrl = event.imageUrl,
                seasonNumber = event.seasonNumber,
                episodeNumber = event.episodeNumber,
            )
        }
        .toList()
}

@Serializable
private data class StoredLibraryCalendarEvent(
    val key: String,
    val dateIso: String,
    val rawReleaseInfo: String,
    val itemType: String,
    val itemId: String,
    val title: String,
    val subtitle: String? = null,
    val imageUrl: String? = null,
    val sortTitle: String,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
)

@Serializable
private data class StoredLibraryReleaseSchedule(
    val cacheKey: String,
    val savedOnIsoDate: String,
    val addonSignature: String? = null,
    val failedSeriesKeys: Set<String> = emptySet(),
    val loadedMonthKeys: Set<String> = emptySet(),
    val events: List<StoredLibraryCalendarEvent> = emptyList(),
)

private class RestoredLibraryReleaseSchedule(
    val cacheKey: String,
    val savedOnIsoDate: String,
    val addonSignature: String?,
    val failedSeriesKeys: Set<String>,
    val loadedMonthKeys: Set<String>,
    val events: List<LibraryCalendarEvent>,
)

private object LibraryReleaseSchedulePersistence {
    private val json = Json { ignoreUnknownKeys = true }

    fun save(state: LibraryReleaseCalendarCacheState) {
        val cacheKey = state.cacheKey ?: return
        runCatching {
            val payload = StoredLibraryReleaseSchedule(
                cacheKey = cacheKey,
                savedOnIsoDate = state.builtOnIsoDate ?: CurrentDateProvider.todayIsoDate(),
                addonSignature = state.addonSignature,
                failedSeriesKeys = state.failedSeriesKeys,
                loadedMonthKeys = state.loadedMonthKeys,
                events = state.events.map { event ->
                    StoredLibraryCalendarEvent(
                        key = event.key,
                        dateIso = event.date.iso,
                        rawReleaseInfo = event.rawReleaseInfo,
                        itemType = event.item.type,
                        itemId = event.item.id,
                        title = event.title,
                        subtitle = event.subtitle,
                        imageUrl = event.imageUrl,
                        sortTitle = event.sortTitle,
                        seasonNumber = event.seasonNumber,
                        episodeNumber = event.episodeNumber,
                    )
                },
            )
            LibraryReleaseScheduleStorage.savePayload(json.encodeToString(StoredLibraryReleaseSchedule.serializer(), payload))
        }
    }

    fun load(items: List<LibraryItem>): RestoredLibraryReleaseSchedule? {
        val raw = LibraryReleaseScheduleStorage.loadPayload() ?: return null
        val stored = runCatching {
            json.decodeFromString(StoredLibraryReleaseSchedule.serializer(), raw)
        }.getOrNull() ?: return null
        val itemsByKey = items.associateBy { item -> "${item.type.lowercase()}:${item.id}" }
        val events = stored.events.mapNotNull { event ->
            val item = itemsByKey["${event.itemType.lowercase()}:${event.itemId}"] ?: return@mapNotNull null
            val date = parseLibraryCalendarDate(event.dateIso) ?: return@mapNotNull null
            LibraryCalendarEvent(
                key = event.key,
                date = date,
                rawReleaseInfo = event.rawReleaseInfo,
                item = item,
                title = event.title,
                subtitle = event.subtitle,
                imageUrl = event.imageUrl,
                sortTitle = event.sortTitle,
                seasonNumber = event.seasonNumber,
                episodeNumber = event.episodeNumber,
            )
        }
        return RestoredLibraryReleaseSchedule(
            cacheKey = stored.cacheKey,
            savedOnIsoDate = stored.savedOnIsoDate,
            addonSignature = stored.addonSignature,
            failedSeriesKeys = stored.failedSeriesKeys,
            loadedMonthKeys = stored.loadedMonthKeys,
            events = events,
        )
    }
}

private fun libraryCalendarDatePlusDays(date: LibraryCalendarDate, days: Int): LibraryCalendarDate {
    var year = date.year
    var month = date.month
    var day = date.day + days
    while (day > daysInLibraryCalendarMonth(year, month)) {
        day -= daysInLibraryCalendarMonth(year, month)
        if (month == 12) {
            month = 1
            year += 1
        } else {
            month += 1
        }
    }
    return LibraryCalendarDate(year, month, day)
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
