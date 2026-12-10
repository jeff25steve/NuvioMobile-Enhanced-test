package com.nuvio.app.features.library

import androidx.compose.runtime.setValue

import androidx.compose.runtime.getValue

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.nuvio.app.core.i18n.localizedShortMonthName
import com.nuvio.app.core.ui.glass.isLiquidGlassBackdropReady
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassTextContrastScope
import com.nuvio.app.core.ui.glass.LocalLiquidGlassBackdrop
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfaceEffectivelyEnabled
import com.nuvio.app.core.ui.glass.liquidGlassForSurface
import com.nuvio.app.core.ui.glass.liquidGlassShape
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.home.components.ContinueWatchingNewSeasonBadgeColor
import com.nuvio.app.features.home.components.ContinueWatchingPremiereBadgeColor
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal enum class LibraryCalendarViewMode {
    MONTH,
    AGENDA,
}

internal fun nextLibraryCalendarViewMode(mode: LibraryCalendarViewMode): LibraryCalendarViewMode =
    if (mode == LibraryCalendarViewMode.MONTH) LibraryCalendarViewMode.AGENDA else LibraryCalendarViewMode.MONTH

internal fun libraryCalendarTimelineDateOrder(dateIsos: List<String>): List<String> =
    dateIsos.distinct().sorted()

internal fun libraryCalendarUsesTwoPaneLayout(maxWidth: Dp, maxHeight: Dp): Boolean =
    maxWidth >= 600.dp && maxHeight >= 600.dp

internal fun libraryCalendarKeepsMonthGridPinned(maxHeight: Dp): Boolean =
    maxHeight >= 600.dp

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
        defaultShape = RoundedCornerShape(50.dp),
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
                        tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.22f),
                        fallback = MaterialTheme.colorScheme.surfaceContainerHigh,
                        blurRadius = 14.dp,
                        refractionHeight = 3.dp,
                        refractionAmount = 4.dp,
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
        shadowElevation = 0.dp,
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
    var calendarViewMode by rememberSaveable { mutableStateOf(LibraryCalendarViewMode.MONTH) }
    var selectedDateIso by remember(today.iso, initialMonth) {
        mutableStateOf(defaultLibraryCalendarSelection(emptyList(), initialMonth, today.iso).dateIso)
    }
    val selectedDate = parseLibraryCalendarDate(selectedDateIso)
    val noEventsByDate = remember { emptyMap<String, List<LibraryCalendarEvent>>() }
    Surface(
        modifier = modifier.clickable(onClick = onSelect),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            if (selectedPreview) 2.dp else 1.dp,
            if (selectedPreview) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
        ),
        shadowElevation = if (selectedPreview) 8.dp else 2.dp,
    ) {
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
                previewGlass = true,
                viewMode = calendarViewMode,
                onToggleViewMode = {
                    calendarViewMode = nextLibraryCalendarViewMode(calendarViewMode)
                },
            )
            if (calendarViewMode == LibraryCalendarViewMode.AGENDA) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    LibraryCalendarAgendaPager(
                        month = visibleMonth,
                        previewGlass = true,
                        onPrevious = {
                            visibleMonth = visibleMonth.previous()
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
                        onNext = {
                            visibleMonth = visibleMonth.next()
                            selectedDateIso = defaultLibraryCalendarSelection(
                                events = emptyList(),
                                month = visibleMonth,
                                todayIso = today.iso,
                            ).dateIso
                        },
                    )
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        libraryCalendarTimelineContent(
                            events = emptyList(),
                            todayIso = today.iso,
                            isLoading = false,
                            onEventClick = null,
                        )
                    }
                }
            } else {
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
                            previewGlass = true,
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
                    item(key = "library-calendar-preview-empty", contentType = "calendar_empty_state") {
                        LibraryCalendarEmptyState()
                    }
                }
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
    var calendarSelectionIsUserControlled by remember(initialMonth, todayIso) {
        mutableStateOf(false)
    }
    var calendarSelection by remember(initialMonth, todayIso) {
        mutableStateOf(defaultLibraryCalendarSelection(events, initialMonth, todayIso))
    }
    var calendarViewMode by rememberSaveable { mutableStateOf(LibraryCalendarViewMode.MONTH) }
    val selectedDayAgendaState = rememberLazyListState()
    val releaseTimelineState = rememberLazyListState()
    var monthNavigationDirection by remember { mutableStateOf(1) }
    val visibleMonth = calendarSelection.month
    val selectedDateIso = calendarSelection.dateIso
    // Events can arrive after the dialog opens. Keep the default agenda date in sync until
    // the user deliberately chooses a date; never overwrite an explicit user selection.
    LaunchedEffect(events, visibleMonth) {
        if (!calendarSelectionIsUserControlled) {
            calendarSelectionIsUserControlled = false
            calendarSelection = defaultLibraryCalendarSelection(
                events = events,
                month = visibleMonth,
                todayIso = todayIso,
            )
        }
    }
    val monthEvents = remember(events, visibleMonth) {
        events
            .filter { event -> event.date.year == visibleMonth.year && event.date.month == visibleMonth.month }
            .sortedWith(compareBy<LibraryCalendarEvent> { it.date.iso }.thenBy { it.sortTitle.lowercase() })
    }
    val agendaMonthKeys = remember(visibleMonth) {
        setOf(visibleMonth.previous().key, visibleMonth.key, visibleMonth.next().key)
    }
    val agendaEvents = remember(events, agendaMonthKeys) {
        events.filter { event -> event.date.iso.take(7) in agendaMonthKeys }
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
    LaunchedEffect(calendarViewMode, selectedDateIso) {
        if (calendarViewMode == LibraryCalendarViewMode.MONTH) {
            selectedDayAgendaState.scrollToItem(0)
        } else {
            releaseTimelineState.scrollToItem(0)
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = RoundedCornerShape(0.dp),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                // Breakpoints use the safe content viewport, not the larger window size
                // underneath status/navigation bars or display cutouts.
                val useHorizontalLayout = libraryCalendarUsesTwoPaneLayout(maxWidth, maxHeight)
                val keepMonthGridPinned = libraryCalendarKeepsMonthGridPinned(maxHeight)
                val contentPadding = when {
                    maxWidth >= 600.dp -> 24.dp
                    maxWidth <= 420.dp -> 12.dp
                    else -> 16.dp
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding),
                ) {
                    LibraryCalendarTopBar(
                        title = stringResource(Res.string.library_calendar_title),
                        subtitle = stringResource(Res.string.library_calendar_exact_dates_only),
                        onDismiss = onDismiss,
                        isRefreshing = isLoading,
                        onRefresh = onRefresh,
                        viewMode = calendarViewMode,
                        onToggleViewMode = {
                            calendarViewMode = nextLibraryCalendarViewMode(calendarViewMode)
                        },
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
                        calendarViewMode == LibraryCalendarViewMode.AGENDA -> {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            ) {
                                LibraryCalendarAgendaPager(
                                    month = visibleMonth,
                                    onPrevious = {
                                        val previousMonth = visibleMonth.previous()
                                        monthNavigationDirection = -1
                                        onMonthRequested(previousMonth.previous())
                                        calendarSelectionIsUserControlled = false
                                        calendarSelection = defaultLibraryCalendarSelection(
                                            events = events,
                                            month = previousMonth,
                                            todayIso = todayIso,
                                        )
                                    },
                                    onToday = {
                                        val todayMonth = LibraryCalendarMonth(today.year, today.month)
                                        monthNavigationDirection = if (todayMonth.key >= visibleMonth.key) 1 else -1
                                        onMonthRequested(todayMonth.previous())
                                        onMonthRequested(todayMonth)
                                        onMonthRequested(todayMonth.next())
                                        calendarSelectionIsUserControlled = true
                                        calendarSelection = LibraryCalendarSelection(
                                            month = todayMonth,
                                            dateIso = todayIso,
                                        )
                                    },
                                    onNext = {
                                        val nextMonth = visibleMonth.next()
                                        monthNavigationDirection = 1
                                        onMonthRequested(nextMonth.next())
                                        calendarSelectionIsUserControlled = false
                                        calendarSelection = defaultLibraryCalendarSelection(
                                            events = events,
                                            month = nextMonth,
                                            todayIso = todayIso,
                                        )
                                    },
                                )
                                LazyColumn(
                                    state = releaseTimelineState,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                ) {
                                    libraryCalendarTimelineContent(
                                        events = agendaEvents,
                                        todayIso = todayIso,
                                        isLoading = isLoading,
                                        onEventClick = handleEventClick,
                                    )
                                }
                            }
                        }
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
                                            onPrevious = {
                                                monthNavigationDirection = -1
                                                onMonthRequested(visibleMonth.previous())
                                                calendarSelectionIsUserControlled = false
                                                calendarSelection = defaultLibraryCalendarSelection(
                                                    events = events,
                                                    month = visibleMonth.previous(),
                                                    todayIso = todayIso,
                                                )
                                            },
                                            onNext = {
                                                monthNavigationDirection = 1
                                                onMonthRequested(visibleMonth.next())
                                                calendarSelectionIsUserControlled = false
                                                calendarSelection = defaultLibraryCalendarSelection(
                                                    events = events,
                                                    month = visibleMonth.next(),
                                                    todayIso = todayIso,
                                                )
                                            },
                                            onToday = {
                                                calendarSelectionIsUserControlled = true
                                                calendarSelection = LibraryCalendarSelection(
                                                    month = LibraryCalendarMonth(today.year, today.month),
                                                    dateIso = todayIso,
                                                )
                                            },
                                            onDateSelected = { date ->
                                                calendarSelectionIsUserControlled = true
                                                calendarSelection = calendarSelection.copy(dateIso = date.iso)
                                            },
                                        )
                                        }
                                    }
                                }
                                LazyColumn(
                                    state = selectedDayAgendaState,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    if (events.isEmpty()) {
                                            item(key = "library-calendar-empty-selected-day", contentType = "calendar_empty_state") {
                                                LibraryCalendarEmptyState()
                                            }
                                        } else {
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
                        else -> {
                            if (keepMonthGridPinned) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                ) {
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
                                            onPrevious = {
                                                monthNavigationDirection = -1
                                                onMonthRequested(visibleMonth.previous())
                                                calendarSelectionIsUserControlled = false
                                                calendarSelection = defaultLibraryCalendarSelection(
                                                    events = events,
                                                    month = visibleMonth.previous(),
                                                    todayIso = todayIso,
                                                )
                                            },
                                            onNext = {
                                                monthNavigationDirection = 1
                                                onMonthRequested(visibleMonth.next())
                                                calendarSelectionIsUserControlled = false
                                                calendarSelection = defaultLibraryCalendarSelection(
                                                    events = events,
                                                    month = visibleMonth.next(),
                                                    todayIso = todayIso,
                                                )
                                            },
                                            onToday = {
                                                calendarSelectionIsUserControlled = true
                                                calendarSelection = LibraryCalendarSelection(
                                                    month = LibraryCalendarMonth(today.year, today.month),
                                                    dateIso = todayIso,
                                                )
                                            },
                                            onDateSelected = { date ->
                                                calendarSelectionIsUserControlled = true
                                                calendarSelection = calendarSelection.copy(dateIso = date.iso)
                                            },
                                        )
                                    }
                                    LazyColumn(
                                        state = selectedDayAgendaState,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth(),
                                    ) {
                                        if (events.isEmpty()) {
                                            item(key = "library-calendar-empty-selected-day", contentType = "calendar_empty_state") {
                                                LibraryCalendarEmptyState()
                                            }
                                        } else {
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
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                ) {
                                    item(key = "library-calendar-month", contentType = "calendar_month") {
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
                                                onPrevious = {
                                                    monthNavigationDirection = -1
                                                    onMonthRequested(visibleMonth.previous())
                                                    calendarSelectionIsUserControlled = false
                                                    calendarSelection = defaultLibraryCalendarSelection(
                                                        events = events,
                                                        month = visibleMonth.previous(),
                                                        todayIso = todayIso,
                                                    )
                                                },
                                                onNext = {
                                                    monthNavigationDirection = 1
                                                    onMonthRequested(visibleMonth.next())
                                                    calendarSelectionIsUserControlled = false
                                                    calendarSelection = defaultLibraryCalendarSelection(
                                                        events = events,
                                                        month = visibleMonth.next(),
                                                        todayIso = todayIso,
                                                    )
                                                },
                                                onToday = {
                                                    calendarSelectionIsUserControlled = true
                                                    calendarSelection = LibraryCalendarSelection(
                                                        month = LibraryCalendarMonth(today.year, today.month),
                                                        dateIso = todayIso,
                                                    )
                                                },
                                                onDateSelected = { date ->
                                                    calendarSelectionIsUserControlled = true
                                                    calendarSelection = calendarSelection.copy(dateIso = date.iso)
                                                },
                                            )
                                        }
                                    }
                                    if (events.isEmpty()) {
                                            item(key = "library-calendar-empty-selected-day", contentType = "calendar_empty_state") {
                                                LibraryCalendarEmptyState()
                                            }
                                        } else {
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
    }
}

@Composable
private fun LibraryCalendarTodayButton(onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick),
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
}

@Composable
private fun LibraryCalendarAgendaPager(
    month: LibraryCalendarMonth,
    previewGlass: Boolean = false,
    onPrevious: () -> Unit,
    onToday: () -> Unit,
    onNext: () -> Unit,
) {
    LibraryCalendarGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        previewGlass = previewGlass,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = month.displayTitle,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(
                onClick = onPrevious,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = stringResource(Res.string.library_calendar_previous_month),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            LibraryCalendarTodayButton(onClick = onToday)
            IconButton(
                onClick = onNext,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = stringResource(Res.string.library_calendar_next_month),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

private fun LazyListScope.libraryCalendarTimelineContent(
    events: List<LibraryCalendarEvent>,
    todayIso: String,
    isLoading: Boolean,
    onEventClick: ((LibraryCalendarEvent) -> Unit)?,
) {
    val eventsByDate = events.groupBy { event -> event.date.iso }
    val orderedDates = libraryCalendarTimelineDateOrder(events.map { event -> event.date.iso })
    if (orderedDates.isEmpty()) {
        item(key = "library-calendar-agenda-empty", contentType = "calendar_empty_state") {
            LibraryCalendarEmptyState()
        }
    } else {
        orderedDates.forEach { dateIso ->
            val dayEvents = eventsByDate[dateIso].orEmpty()
                .sortedBy { event -> event.sortTitle.lowercase() }
            val date = parseLibraryCalendarDate(dateIso)
            item(key = "library-calendar-agenda-date-$dateIso", contentType = "calendar_date_header") {
                Spacer(modifier = Modifier.height(8.dp))
                LibraryCalendarTimelineDateHeader(
                    date = date,
                    eventCount = dayEvents.size,
                    isToday = date?.iso == todayIso,
                )
                Spacer(modifier = Modifier.height(10.dp))
            }
            items(items = dayEvents, key = { event -> event.key }, contentType = { "calendar_event" }) { event ->
                LibraryCalendarEventRow(
                    event = event,
                    todayIso = todayIso,
                    onClick = onEventClick?.let { eventClick -> { eventClick(event) } },
                )
            }
        }
    }
    if (isLoading) {
        item(key = "library-calendar-agenda-loading", contentType = "calendar_loading") {
            LibraryCalendarInlineLoading()
        }
    }
    item(key = "library-calendar-agenda-bottom-space", contentType = "calendar_spacer") {
        Spacer(modifier = Modifier.height(16.dp))
    }
}

private fun LazyListScope.libraryCalendarAgendaContent(
    selectedDate: LibraryCalendarDate?,
    selectedEvents: List<LibraryCalendarEvent>,
    todayIso: String,
    isLoading: Boolean,
    onEventClick: ((LibraryCalendarEvent) -> Unit)?,
) {
    item(contentType = "calendar_agenda_header") {
        Spacer(modifier = Modifier.height(4.dp))
        LibraryCalendarAgendaHeader(
            selectedDate = selectedDate,
            eventCount = selectedEvents.size,
        )
        Spacer(modifier = Modifier.height(12.dp))
    }
    if (selectedEvents.isEmpty()) {
        item(contentType = "calendar_empty_state") { LibraryCalendarNoDayEvents() }
    } else {
        items(items = selectedEvents, key = { event -> event.key }, contentType = { "calendar_event" }) { event ->
            LibraryCalendarEventRow(
                event = event,
                todayIso = todayIso,
                onClick = onEventClick?.let { eventClick -> { eventClick(event) } },
            )
        }
    }
    if (isLoading) {
        item(contentType = "calendar_loading") { LibraryCalendarInlineLoading() }
    }
    item(contentType = "calendar_spacer") { Spacer(modifier = Modifier.height(12.dp)) }
}

@Composable
private fun LibraryCalendarTopBar(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    isRefreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    compact: Boolean = false,
    previewGlass: Boolean = false,
    viewMode: LibraryCalendarViewMode,
    onToggleViewMode: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = if (compact) 8.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = if (compact) 0.dp else 2.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = title,
                style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        LibraryCalendarGlassSurface(
            modifier = Modifier,
            previewGlass = previewGlass,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onToggleViewMode,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = if (viewMode == LibraryCalendarViewMode.MONTH) {
                            Icons.Rounded.ViewAgenda
                        } else {
                            Icons.Rounded.CalendarMonth
                        },
                        contentDescription = stringResource(
                            if (viewMode == LibraryCalendarViewMode.MONTH) {
                                Res.string.library_calendar_show_agenda
                            } else {
                                Res.string.library_calendar_show_month
                            },
                        ),
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (onRefresh != null) {
                    IconButton(
                        onClick = onRefresh,
                        enabled = !isRefreshing,
                        modifier = Modifier.size(48.dp),
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(Res.string.library_calendar_refresh),
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(Res.string.action_close),
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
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
    previewGlass: Boolean = false,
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
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(28.dp),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(
                alpha = 0.48f,
            ),
        ),
    ) {
        BoxWithConstraints {
            // Keep the 7-column date grid as wide as the safe viewport allows.
            // Compose expands undersized clickable targets to its minimum touch area.
            val horizontalGridInset = ((maxWidth - 336.dp) / 2).coerceIn(0.dp, 14.dp)
            Column(
                modifier = Modifier.padding(horizontal = horizontalGridInset, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                LibraryCalendarGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    previewGlass = previewGlass,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        IconButton(
                            onClick = onPrevious,
                            modifier = Modifier.size(48.dp),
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
                        LibraryCalendarTodayButton(onClick = onToday)
                        IconButton(
                            onClick = onNext,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = stringResource(Res.string.library_calendar_next_month),
                                modifier = Modifier.size(22.dp),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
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
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            Row(modifier = Modifier.fillMaxWidth()) {
                week.forEach { date ->
                    if (date == null) {
                        Spacer(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                        )
                    } else {
                        val dayEvents = eventsByDate[date.iso].orEmpty()
                        val hasEvents = dayEvents.isNotEmpty()
                        val artwork = dayEvents.firstOrNull { !it.imageUrl.isNullOrBlank() }?.imageUrl
                        val isSelected = selectedDateIso == date.iso
                        val isToday = todayIso == date.iso
                        val dayAccessibilityDescription = libraryCalendarDayAccessibilityDescription(
                            dateLabel = displayLibraryCalendarEventDate(date),
                            todayLabel = if (isToday) stringResource(Res.string.library_calendar_today) else null,
                            releaseCountLabel = if (hasEvents) libraryCalendarReleaseCountText(dayEvents.size) else null,
                        )
                        val tileShape = RoundedCornerShape(12.dp)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clickable(role = Role.Button) { onDateSelected(date) }
                                .semantics {
                                    contentDescription = dayAccessibilityDescription
                                    selected = isSelected
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 1.dp, vertical = 1.dp)
                                    .clip(tileShape)
                                    .background(
                                        when {
                                            isSelected -> MaterialTheme.colorScheme.primary
                                            hasEvents -> MaterialTheme.colorScheme.surfaceContainerHigh
                                            else -> Color.Transparent
                                        },
                                    )
                                    .then(
                                        if (!isSelected && isToday) {
                                            Modifier.border(
                                                1.5.dp,
                                                MaterialTheme.colorScheme.primary,
                                                tileShape,
                                            )
                                        } else {
                                            Modifier
                                        },
                                    ),
                            ) {
                                if (artwork != null) {
                                    AsyncImage(
                                        model = artwork,
                                        contentDescription = null,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    0f to Color.Black.copy(alpha = 0.62f),
                                                    1f to Color.Black.copy(alpha = 0.30f),
                                                ),
                                            ),
                                    )
                                    if (isSelected) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.46f)),
                                        )
                                    }
                                }
                                Text(
                                    text = date.day.toString(),
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(5.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = when {
                                        artwork != null -> Color.White
                                        isSelected -> MaterialTheme.colorScheme.onPrimary
                                        hasEvents || isToday -> MaterialTheme.colorScheme.onSurface
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    fontWeight = if (hasEvents || isToday) FontWeight.Bold else FontWeight.Normal,
                                )
                                if (dayEvents.size > 1) {
                                    Text(
                                        text = "+${dayEvents.size - 1}",
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(3.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(Color.Black.copy(alpha = 0.62f))
                                            .padding(horizontal = 4.dp, vertical = 1.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                } else if (hasEvents && artwork == null) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = 3.dp)
                                            .size(4.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isSelected) MaterialTheme.colorScheme.onPrimary
                                                else MaterialTheme.colorScheme.primary,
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
private fun LibraryCalendarTimelineDateHeader(
    date: LibraryCalendarDate?,
    eventCount: Int,
    isToday: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = date?.let(::displayLibraryCalendarEventDate).orEmpty(),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
            )
            if (isToday) {
                Text(
                    text = stringResource(Res.string.library_calendar_today),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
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
                val (statusLabel, statusColor) = when (libraryCalendarEventStatus(event)) {
                    LibraryCalendarEventStatus.PREMIERE ->
                        stringResource(Res.string.cw_premiere) to ContinueWatchingPremiereBadgeColor
                    LibraryCalendarEventStatus.NEW_SEASON -> {
                        val label = if (isUpcoming) {
                            "${event.date.day} ${localizedShortMonthName(event.date.month)}"
                        } else {
                            stringResource(Res.string.cw_new_season)
                        }
                        label to ContinueWatchingNewSeasonBadgeColor
                    }
                    LibraryCalendarEventStatus.STANDARD -> if (isUpcoming) {
                        stringResource(Res.string.library_calendar_upcoming) to MaterialTheme.colorScheme.primary
                    } else {
                        stringResource(Res.string.library_calendar_available) to MaterialTheme.colorScheme.primary
                    }
                }
                Surface(
                    color = statusColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(6.dp),
                    contentColor = statusColor,
                ) {
                    Text(
                        text = statusLabel,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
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
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (event.blurArtwork) Modifier.blur(18.dp) else Modifier),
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
