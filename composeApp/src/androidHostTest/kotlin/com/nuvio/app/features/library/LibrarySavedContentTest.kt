package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LibrarySavedContentTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun secondaryFiltersStayCollapsedUntilRequested() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.width(360.dp)) {
                    LibrarySavedControls(
                        layoutMode = LibraryLayoutMode.VERTICAL,
                        sourceMode = LibrarySourceMode.TRAKT,
                        sortOption = LibrarySortOption.entries.first(),
                        verticalProjection = projection(),
                        onSectionSelected = {},
                        onTypeSelected = {},
                        onSortSelected = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Genre: All").assertDoesNotExist()
        compose.onNodeWithText("Year: All").assertDoesNotExist()
        compose.onNodeWithText("Watched: All").assertDoesNotExist()

        compose.onNodeWithText("More filters").assertExists().performClick()

        compose.onNodeWithText("Genre: All").assertExists()
        compose.onNodeWithText("Year: All").assertExists()
        compose.onNodeWithText("Watched: All").assertExists()
    }

    @Test
    fun horizontalLayoutKeepsItsSupportedSortControlVisible() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.width(360.dp)) {
                    LibrarySavedControls(
                        layoutMode = LibraryLayoutMode.HORIZONTAL,
                        sourceMode = LibrarySourceMode.TRAKT,
                        sortOption = LibrarySortOption.entries.first(),
                        verticalProjection = projection(),
                        onSectionSelected = {},
                        onTypeSelected = {},
                        onSortSelected = {},
                    )
                }
            }
        }

        // Horizontal poster layout intentionally keeps its leading sort control only.
        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
    }

    @Test
    fun clearActionIsVisibleAndInvokesTheSuppliedCallback() {
        var cleared = false
        compose.setContent {
            NuvioTheme {
                Box(Modifier.width(360.dp)) {
                    LibrarySavedControls(
                        layoutMode = LibraryLayoutMode.VERTICAL,
                        sourceMode = LibrarySourceMode.TRAKT,
                        sortOption = LibrarySortOption.entries.first(),
                        verticalProjection = projection(),
                        onSectionSelected = {},
                        onTypeSelected = {},
                        onSortSelected = {},
                        showClearFilters = true,
                        onClearFilters = { cleared = true },
                    )
                }
            }
        }

        compose.onNodeWithText("Clear").assertExists().performClick()
        compose.runOnIdle { assertTrue(cleared) }
    }

    private fun projection() = LibraryVerticalProjection(
        availableSections = listOf(
            LibrarySection("watchlist", "Watchlist", emptyList()),
            LibrarySection("favorites", "Favorites", emptyList()),
        ),
        selectedSectionKey = "watchlist",
        availableTypes = listOf("movie", "series"),
        selectedType = null,
        entries = emptyList(),
        typeCounts = mapOf("movie" to 2, "series" to 2),
        allTypesCount = 4,
        availableGenres = listOf(LibraryFilterOption("Drama", 2)),
        availableYears = listOf(LibraryFilterOption("2025", 3)),
    )
}
