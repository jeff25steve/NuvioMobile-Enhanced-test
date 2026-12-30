package com.nuvio.app.features.calendar

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.core.time.isoDateFromEpochDay
import com.nuvio.app.core.ui.NuvioTheme
import java.io.File
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CalendarAgendaTodayHostTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h720dp")
    fun phoneReturnsToExactCurrentRowAtLargeText() = verifyLayout(CalendarAgendaLayout.Phone)

    @Test
    @Config(qualifiers = "en-rUS-w1024dp-h768dp")
    fun tabletReturnsToExactCurrentRowAtLargeText() = verifyLayout(CalendarAgendaLayout.Wide)

    @Test
    @Config(qualifiers = "en-rUS-w720dp-h390dp-land")
    fun compactLandscapeReturnsToExactCurrentRowAtLargeText() = verifyLayout(CalendarAgendaLayout.Compact)

    private fun verifyLayout(layout: CalendarAgendaLayout) {
        val today = isoEpochDay("2026-12-30")
        val dates = (today - 3L..today + 35L).toList()
        val state = mutableStateOf(fixture(today, dates))
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    val current = state.value
                    val month = CalendarMonth.of(current.today)
                    when (layout) {
                        CalendarAgendaLayout.Phone -> CalendarPhoneLayout(
                            state = current, viewMode = CalendarViewMode.AGENDA, month = month,
                            selectedDay = current.today, firstDayOfWeek = 1, onViewModeChange = {},
                            onMonthChange = {}, onDaySelected = {}, onEntryClick = {}, onBack = {},
                        )
                        CalendarAgendaLayout.Compact -> CalendarCompactLayout(
                            state = current, viewMode = CalendarViewMode.AGENDA, month = month,
                            selectedDay = current.today, firstDayOfWeek = 1, onViewModeChange = {},
                            onMonthChange = {}, onDaySelected = {}, onEntryClick = {}, onBack = {},
                        )
                        CalendarAgendaLayout.Wide -> CalendarWideLayout(
                            state = current, viewMode = CalendarViewMode.AGENDA, month = month,
                            selectedDay = current.today, firstDayOfWeek = 1, onViewModeChange = {},
                            onMonthChange = {}, onDaySelected = {}, onEntryClick = {}, onBack = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag("calendar_agenda_day_$today").assertIsDisplayed()
        compose.onNodeWithTag("calendar_agenda_today").assertDoesNotExist()
        val list = compose.onNodeWithTag("calendar_agenda_list")
        list.performScrollToIndex(dates.lastIndex + layout.headerRows)
        val todayAction = compose.onNodeWithTag("calendar_agenda_today").assertIsDisplayed().assertHasClickAction()
        val modeAction = compose.onNodeWithContentDescription("Month").assertIsDisplayed().assertHasClickAction()
        val title = compose.onNodeWithText("Calendar").assertIsDisplayed()
        val todayBounds = todayAction.fetchSemanticsNode().boundsInRoot
        assertTrue(title.fetchSemanticsNode().boundsInRoot.right <= todayBounds.left,
            "Calendar title and contextual return action must not overlap")
        assertTrue(todayBounds.right <= modeAction.fetchSemanticsNode().boundsInRoot.left,
            "Today and existing Month view action must not overlap")
        capture(layout.name.lowercase())
        compose.onNodeWithTag("calendar_agenda_today").performClick()
        compose.onNodeWithTag("calendar_agenda_day_$today").assertIsDisplayed()
        compose.onNodeWithTag("calendar_agenda_today").assertDoesNotExist()

        // An existing offscreen action must use the current day's new target.
        list.performScrollToIndex(dates.lastIndex + layout.headerRows)
        compose.onNodeWithTag("calendar_agenda_today").assertIsDisplayed()
        compose.runOnIdle { state.value = fixture(today + 1L, dates) }
        compose.onNodeWithTag("calendar_agenda_today").performClick()
        compose.onNodeWithTag("calendar_agenda_day_${today + 1L}").assertIsDisplayed()
        compose.onNodeWithTag("calendar_agenda_today").assertDoesNotExist()
        compose.runOnIdle {
            state.value = CalendarUiState(today = today + 1L, isRefreshing = true)
        }
        compose.onNodeWithTag("calendar_agenda_today").assertDoesNotExist()
    }

    private fun fixture(today: Long, dates: List<Long>): CalendarUiState {
        val days = dates.mapIndexed { dayIndex, date ->
            val entries = List(1 + dayIndex % 3) { episodeIndex ->
                val id = "fixture-$dayIndex-$episodeIndex"
                CalendarEntry(
                    key = id,
                    contentId = id,
                    contentType = "series",
                    name = if (episodeIndex == 1) "A longer fictional series title for large text" else "Fixture series ${episodeIndex + 1}",
                    poster = null,
                    background = null,
                    episode = CalendarEpisode(
                        videoId = id,
                        season = 1,
                        episode = episodeIndex + 1,
                        title = "Episode fixture ${episodeIndex + 1}",
                        released = isoDateFromEpochDay(date),
                        thumbnail = null,
                    ),
                    releasedAt = date * 86_400_000L,
                )
            }
            CalendarDay(date, entries)
        }
        return CalendarUiState(
            days = days,
            daysByDate = days.associateBy { it.epochDay },
            today = today,
            firstMonth = CalendarMonth.of(today).plus(-1),
            lastMonth = CalendarMonth.of(today).plus(2),
            focusDayIndex = dates.indexOfFirst { it >= today },
            hasRefreshed = true,
        )
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        // Whole native screen: actual title, both header actions and realistic agenda cards.
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        try {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            File(dir, "calendar-agenda-today-$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }
    }
}
