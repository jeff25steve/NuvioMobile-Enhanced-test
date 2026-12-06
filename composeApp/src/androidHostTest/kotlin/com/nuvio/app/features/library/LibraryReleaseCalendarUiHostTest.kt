package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LibraryReleaseCalendarUiHostTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun emptyAgendaCanPageToMonthsOutsideTheInitialWarmWindow() {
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

        compose.onNodeWithContentDescription("Show release agenda").performClick()
        compose.onNodeWithText("Release agenda").assertIsDisplayed()
        compose.onNodeWithText("No calendar dates found").assertIsDisplayed()

        compose.onNodeWithText("Load earlier releases").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Load next month").performClick()
        compose.waitForIdle()

        assertEquals(
            listOf(
                initialMonth.previous().previous().key,
                initialMonth.next().next().key,
            ),
            requestedMonths,
        )
    }
}
