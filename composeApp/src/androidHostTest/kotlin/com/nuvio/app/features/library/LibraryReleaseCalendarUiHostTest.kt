package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp", application = Application::class)
class LibraryReleaseCalendarUiHostTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun emptyCalendarKeepsMonthAndAgendaNavigationAvailable() {
        val requestedMonths = mutableListOf<String>()
        val initialMonth = initialLibraryCalendarMonth()

        compose.setContent {
            NuvioTheme {
                LibraryReleaseCalendarPanel(
                    events = emptyList(),
                    isLoading = false,
                    onDismiss = {},
                    onPosterClick = null,
                    onCalendarEpisodeClick = null,
                    onMonthRequested = { month -> requestedMonths += month.key },
                )
            }
        }

        compose.onNodeWithText("No calendar dates found").assertIsDisplayed()
        val weekdayNode = compose.onNodeWithText("Mon").fetchSemanticsNode()
        val weekdayLayouts = mutableListOf<TextLayoutResult>()
        assertTrue(
            weekdayNode.config[SemanticsActions.GetTextLayoutResult].action?.invoke(weekdayLayouts) == true,
        )
        assertEquals(1, weekdayLayouts.size)
        assertTrue(weekdayLayouts.single().layoutInput.style.fontSize >= 12.sp)
        assertEquals(1f, weekdayLayouts.single().layoutInput.style.color.alpha)
        compose.onNodeWithContentDescription("Previous month").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Next month").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Today").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Show release agenda").performClick()
        compose.onNodeWithText("No calendar dates found").assertIsDisplayed()

        compose.onNodeWithContentDescription("Previous month")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.onNodeWithContentDescription("Next month")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.onNodeWithContentDescription("Next month").performClick()

        compose.runOnIdle {
            assertEquals(
                listOf(
                    initialMonth.previous().previous().key,
                    initialMonth.next().key,
                    initialMonth.next().next().key,
                ),
                requestedMonths,
            )
        }
    }

    @Test
    fun agendaOffersDirectReturnToTodayAndWarmsItsVisibleMonthRange() {
        val requestedMonths = mutableListOf<String>()
        val todayIso = CurrentDateProvider.todayIsoDate()
        val todayMonth = LibraryCalendarMonth(
            year = todayIso.substring(0, 4).toInt(),
            month = todayIso.substring(5, 7).toInt(),
        )
        val initialMonth = todayMonth

        compose.setContent {
            NuvioTheme {
                LibraryReleaseCalendarPanel(
                    events = emptyList(),
                    isLoading = false,
                    onDismiss = {},
                    onPosterClick = null,
                    onCalendarEpisodeClick = null,
                    onMonthRequested = { month -> requestedMonths += month.key },
                )
            }
        }

        compose.onNodeWithContentDescription("Show release agenda").performClick()
        compose.onNodeWithContentDescription("Previous month").performClick()
        compose.onNodeWithText("Today").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Today").performClick()

        compose.onNodeWithText(todayMonth.displayTitle).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(
                listOf(
                    initialMonth.previous().previous().key,
                    todayMonth.previous().key,
                    todayMonth.key,
                    todayMonth.next().key,
                ),
                requestedMonths,
            )
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h800dp")
    fun compactPhoneCalendarKeepsDateCellsReadableAndSelectable() {
        val month = initialLibraryCalendarMonth()
        val preferredDate = LibraryCalendarDate(month.year, month.month, 15)
        // Keep this accessibility assertion on a non-today cell when CI runs on the 15th.
        val date = if (preferredDate.iso == CurrentDateProvider.todayIsoDate()) {
            LibraryCalendarDate(month.year, month.month, 16)
        } else {
            preferredDate
        }
        val dayDescription = libraryCalendarDayAccessibilityDescription(
            dateLabel = displayLibraryCalendarEventDate(date),
            todayLabel = null,
            releaseCountLabel = null,
        )

        compose.setContent {
            NuvioTheme {
                LibraryReleaseCalendarPanel(
                    events = emptyList(),
                    isLoading = false,
                    onDismiss = {},
                    onPosterClick = null,
                    onCalendarEpisodeClick = null,
                    onMonthRequested = {},
                )
            }
        }

        val dayCell = compose.onNodeWithContentDescription(dayDescription)
        dayCell.assertHasClickAction()
        dayCell.assertWidthIsAtLeast(40.dp)
        dayCell.assertHeightIsAtLeast(48.dp)
        dayCell.performClick().assertIsSelected()
    }

    @Test
    fun automaticAgendaSelectionTracksReleasesThatLoadAfterTheCalendarOpens() {
        val month = initialLibraryCalendarMonth()
        val releaseDate = LibraryCalendarDate(month.year, month.month, 15)
        val loadedEvents = mutableStateOf(emptyList<LibraryCalendarEvent>())

        compose.setContent {
            NuvioTheme {
                LibraryReleaseCalendarPanel(
                    events = loadedEvents.value,
                    isLoading = false,
                    onDismiss = {},
                    onPosterClick = null,
                    onCalendarEpisodeClick = null,
                    onMonthRequested = {},
                )
            }
        }

        compose.onNodeWithText("No calendar dates found").assertIsDisplayed()
        compose.runOnIdle {
            loadedEvents.value = listOf(
                LibraryCalendarEvent(
                    key = "late-arriving-release",
                    date = releaseDate,
                    rawReleaseInfo = releaseDate.iso,
                    item = LibraryItem(
                        id = "late-show",
                        type = "series",
                        name = "Late show",
                        savedAtEpochMs = 0L,
                    ),
                    title = "Late arriving episode",
                    subtitle = "S1E1",
                    seasonNumber = 1,
                    episodeNumber = 1,
                ),
            )
        }

        compose.onNodeWithText("Late arriving episode")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun releaseArtworkDoesNotRepeatAdjacentTitleInAccessibilityTree() {
        val month = initialLibraryCalendarMonth()
        val releaseDate = LibraryCalendarDate(month.year, month.month, 15)

        compose.setContent {
            NuvioTheme {
                LibraryReleaseCalendarPanel(
                    events = listOf(
                        LibraryCalendarEvent(
                            key = "accessible-release",
                            date = releaseDate,
                            rawReleaseInfo = releaseDate.iso,
                            item = LibraryItem(
                                id = "accessible-show",
                                type = "series",
                                name = "Accessible show",
                                savedAtEpochMs = 0L,
                            ),
                            title = "Accessible episode",
                            subtitle = "S1E1",
                            seasonNumber = 1,
                            episodeNumber = 1,
                            imageUrl = "https://example.com/release-artwork.jpg",
                        ),
                    ),
                    isLoading = false,
                    onDismiss = {},
                    onPosterClick = null,
                    onCalendarEpisodeClick = null,
                    onMonthRequested = {},
                )
            }
        }

        compose.onNodeWithText("Accessible episode")
            .performScrollTo()
            .assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Accessible episode").assertCountEquals(0)
    }
}
