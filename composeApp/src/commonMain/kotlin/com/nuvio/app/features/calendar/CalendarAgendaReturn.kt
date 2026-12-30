package com.nuvio.app.features.calendar

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import com.nuvio.app.core.ui.Chip
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calendar_today
import org.jetbrains.compose.resources.stringResource

private fun agendaTargetOffscreen(
    listState: LazyListState,
    target: CalendarAgendaReturnTarget,
    layout: CalendarAgendaLayout,
    expectedCount: Int,
): Boolean {
    val info = listState.layoutInfo
    if (info.totalItemsCount != expectedCount) return false
    val top = if (layout == CalendarAgendaLayout.Phone) {
        maxOf(
            info.viewportStartOffset,
            info.visibleItemsInfo.firstOrNull { it.key == CALENDAR_HEADER_KEY }
                ?.let { it.offset + it.size } ?: info.viewportStartOffset,
        )
    } else info.viewportStartOffset
    val bottom = info.viewportEndOffset
    // Skip initial/unlaid-out and header-only states. A sticky header does not
    // count as a visible agenda day and must not hide a wholly occluded target.
    fun visible(offset: Int, size: Int): Boolean =
        offset.toLong() + size > top.toLong() && offset < bottom
    return info.visibleItemsInfo.any { layout.isDayKey(it.key) && visible(it.offset, it.size) } &&
        info.visibleItemsInfo.none { it.key == target.key && visible(it.offset, it.size) }
}

/**
 * A contextual local list action, not a calendar refresh. Derive visibility
 * from the actual laid-out row keys and re-admit the current date before moving.
 */
@Composable
internal fun rememberCalendarAgendaReturn(
    state: CalendarUiState,
    viewMode: CalendarViewMode,
    listState: LazyListState,
    layout: CalendarAgendaLayout,
    headerHeightPx: Int = 0,
): (() -> Unit)? {
    val target = remember(state.days, state.daysByDate, state.today, state.focusDayIndex, state.isLoading, layout) {
        calendarAgendaReturnTarget(state, layout)
    }
    val expectedCount = state.days.size + layout.headerRows
    val latestState by rememberUpdatedState(state)
    val latestMode by rememberUpdatedState(viewMode)
    val latestHeaderHeight by rememberUpdatedState(headerHeightPx)
    val scope = rememberCoroutineScope()
    val show by remember(target, listState, layout, viewMode, expectedCount) {
        derivedStateOf {
            viewMode == CalendarViewMode.AGENDA && target != null &&
                agendaTargetOffscreen(listState, target, layout, expectedCount)
        }
    }
    if (!show || target == null) return null
    return {
        scope.launch {
            if (latestMode != CalendarViewMode.AGENDA) return@launch
            val current = calendarAgendaReturnTarget(latestState, layout) ?: return@launch
            if (current != target ||
                !agendaTargetOffscreen(listState, current, layout, latestState.days.size + layout.headerRows)
            ) return@launch
            // Match the existing immediate Agenda entry behavior; no animated
            // scrolling, so reduced-motion users get the same direct result.
            listState.scrollToItem(current.index)
            if (layout == CalendarAgendaLayout.Phone &&
                latestMode == CalendarViewMode.AGENDA &&
                calendarAgendaReturnTarget(latestState, layout) == current
            ) {
                listState.scrollBy(-latestHeaderHeight.toFloat())
            }
        }
    }
}

@Composable
internal fun CalendarAgendaTodayAction(onClick: () -> Unit, iconOnly: Boolean = false) {
    val label = stringResource(Res.string.calendar_today)
    if (iconOnly || LocalDensity.current.fontScale >= 1.5f) {
        // Preserve the header title and existing view-mode action at narrow/large text.
        IconButton(onClick = onClick, modifier = Modifier.testTag("calendar_agenda_today")) {
            Icon(
                imageVector = Icons.Rounded.Today,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        Chip(
            label = label,
            selected = false,
            onClick = onClick,
            modifier = Modifier.testTag("calendar_agenda_today"),
        )
    }
}
