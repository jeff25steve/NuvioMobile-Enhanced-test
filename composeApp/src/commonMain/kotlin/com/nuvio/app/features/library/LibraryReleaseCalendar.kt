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

/**
 * Incremental deterministic fingerprint: avoids materializing a second string proportional
 * to the size of the library, and remains stable when section ordering changes.
 */
internal fun libraryReleaseCalendarCacheKey(
    profileId: Int,
    monthKeys: Collection<String>,
    items: List<LibraryItem>,
): String {
    var hash = -3750763034362895579L
    fun append(value: String) {
        value.forEach { character ->
            hash = (hash xor character.code.toLong()) * 1099511628211L
        }
        hash = (hash xor 255L) * 1099511628211L
    }
    fun itemHash(item: LibraryItem): Long {
        var value = -3750763034362895579L
        fun add(part: String) {
            part.forEach { character -> value = (value xor character.code.toLong()) * 1099511628211L }
            value = (value xor 255L) * 1099511628211L
        }
        add(item.type.trim().lowercase())
        add(item.id.trim())
        add(item.releaseInfo.orEmpty())
        add(item.name)
        add(item.banner.orEmpty())
        add(item.poster.orEmpty())
        return value
    }
    val sortedMonths = monthKeys.distinct().sorted()
    append(profileId.toString())
    append(sortedMonths.size.toString())
    sortedMonths.forEach(::append)
    append(items.size.toString())
    // Commutative aggregation preserves order independence without sorting the full library.
    var itemHashSum = 0L
    var itemHashXor = 0L
    items.forEach { item ->
        val fingerprint = itemHash(item)
        itemHashSum += fingerprint
        itemHashXor = itemHashXor xor fingerprint
    }
    append(itemHashSum.toString(16))
    append(itemHashXor.toString(16))
    return "$profileId:${sortedMonths.joinToString(",")}:${items.size}:${hash.toString(16)}"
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
internal fun LibraryReleaseCalendarPanel(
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

internal data class LibraryCalendarEvent(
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

internal data class LibraryCalendarDate(
    val year: Int,
    val month: Int,
    val day: Int,
) {
    val iso: String = "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
}

internal data class LibraryCalendarMonth(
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
    otherMonthJobsInProgress: Boolean = false,
): Boolean = currentCacheKey == requestedCacheKey &&
    isWarming &&
    !fullWarmInProgress &&
    !otherMonthJobsInProgress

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

internal data class LibraryReleaseCalendarCacheState(
    val cacheKey: String? = null,
    val events: List<LibraryCalendarEvent> = emptyList(),
    val isWarming: Boolean = false,
    val isReady: Boolean = false,
    val loadedMonthKeys: Set<String> = emptySet(),
    val builtOnIsoDate: String? = null,
    val addonSignature: String? = null,
    val failedSeriesKeys: Set<String> = emptySet(),
)

internal object LibraryReleaseCalendarCache {
    private val retryDelaysMs = longArrayOf(60_000L, 5L * 60_000L, 15L * 60_000L)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(LibraryReleaseCalendarCacheState())
    private val persistenceMutex = Mutex()
    val state: StateFlow<LibraryReleaseCalendarCacheState> = _state.asStateFlow()

    private var lastItems: List<LibraryItem> = emptyList()
    private var warmGeneration = 0L
    private var warmJob: Job? = null
    private var warmJobKey: String? = null
    private val monthJobs = mutableMapOf<String, Job>()
    private var lastForcedRefreshAtEpochMs = 0L
    private var lastRetryAtEpochMs = 0L
    private val seriesRefetchedAtEpochMs = mutableMapOf<String, Long>()
    private var retryJob: Job? = null
    private var retryAttempt = 0
    private var addonWatcher: Job? = null

    fun cacheKeyFor(items: List<LibraryItem>): String =
        libraryReleaseCalendarCacheKey(
            profileId = ProfileRepository.activeProfileId,
            monthKeys = libraryCalendarWarmMonthKeys(),
            items = items,
        )

    suspend fun warm(items: List<LibraryItem>) {
        if (items.isEmpty()) {
            lastItems = emptyList()
            warmGeneration += 1
            warmJob?.cancelAndJoin()
            warmJob = null
            warmJobKey = null
            monthJobs.values.toList().forEach { it.cancelAndJoin() }
            monthJobs.clear()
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
        // A refresh requested during an ordinary warm must run after that warm completes;
        // returning here silently discarded the user's explicit refresh request.
        warmJob?.takeIf { it.isActive }?.join()
        val now = WatchedClock.nowEpochMs()
        if (now - lastForcedRefreshAtEpochMs < LIBRARY_CALENDAR_FORCE_REFRESH_COOLDOWN_MS) return
        lastForcedRefreshAtEpochMs = now
        monthJobs.values.toList().forEach { it.cancel() }
        monthJobs.clear()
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
        monthJobs.values.toList().forEach { it.cancelAndJoin() }
        monthJobs.clear()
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
        val initial = _state.value
        if (initial.cacheKey != cacheKey) {
            requestWarm(items)?.join()
        } else {
            warmJob?.takeIf { it.isActive && warmJobKey == cacheKey }?.join()
        }
        val current = _state.value
        if (cacheKeyFor(items) != cacheKey || current.cacheKey != cacheKey || monthKey in current.loadedMonthKeys) return
        monthJobs[monthKey]?.takeIf { it.isActive }?.let { return it.join() }
        val requestedGeneration = warmGeneration
        val job = scope.launch {
            val initial = _state.value
            if (
                initial.cacheKey != cacheKey ||
                warmGeneration != requestedGeneration ||
                cacheKeyFor(items) != cacheKey
            ) return@launch
            _state.value = initial.copy(isWarming = true)
            try {
                val result = buildLibraryReleaseCalendarEvents(items, setOf(monthKey))
                val latest = _state.value
                if (
                    latest.cacheKey == cacheKey &&
                    warmGeneration == requestedGeneration &&
                    cacheKeyFor(items) == cacheKey
                ) {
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
                        _state.value == snapshot &&
                            warmGeneration == requestedGeneration &&
                            cacheKeyFor(items) == cacheKey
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
                        otherMonthJobsInProgress = monthJobs.any { (activeMonthKey, activeJob) ->
                            activeMonthKey != monthKey && activeJob.isActive
                        },
                    )
                ) {
                    _state.value = latest.copy(isWarming = false)
                }
            }
        }
        monthJobs[monthKey] = job
        job.invokeOnCompletion {
            if (monthJobs[monthKey] === job) monthJobs.remove(monthKey)
        }
        // The cache owns this work. Cancelling a screen-level waiter must not remove the
        // in-flight job from the deduplication map while it continues populating the cache.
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
        monthJobs.values.toList().forEach { it.cancel() }
        monthJobs.clear()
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

internal fun buildLibraryReleaseCalendarFallbackEvents(items: List<LibraryItem>): List<LibraryCalendarEvent> =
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
