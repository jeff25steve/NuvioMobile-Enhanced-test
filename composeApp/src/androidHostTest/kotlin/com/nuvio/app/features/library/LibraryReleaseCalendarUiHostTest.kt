package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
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
    fun emptyCalendarKeepsMonthAndAgendaNavigationAvailable() {
        val requestedMonths = mutableListOf<String>()
        val initialMonth = initialLibraryCalendarMonth()

        compose.setContent {
            Box(modifier = Modifier.size(400.dp, 800.dp)) {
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
        }

        compose.onNodeWithText("No calendar dates found").assertIsDisplayed()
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
}
