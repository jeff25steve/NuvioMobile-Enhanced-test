package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.SemanticsMatcher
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
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LibrarySavedContentTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun librarySourceSwitchExposesTheSelectedDestinationToAccessibility() {
        compose.setContent {
            NuvioTheme {
                LibrarySourceSwitch(
                    selectedMode = LibraryViewMode.Saved,
                    showServers = false,
                    onModeSelected = {},
                )
            }
        }

        compose.onNodeWithText("Saved")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        compose.onNodeWithText("Cloud")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
    }

    @Test
    fun compactSourceSwitchExposesHorizontalScrollingInsteadOfClippingDestinationLabels() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.width(280.dp)) {
                    LibrarySourceSwitch(
                        selectedMode = LibraryViewMode.Servers,
                        showServers = true,
                        onModeSelected = {},
                    )
                }
            }
        }

        compose.onNodeWithTag("library_source_switch").assert(hasScrollAction())
        compose.onNodeWithText("Servers")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
    }

    @Test
    fun primarySavedControlsWrapOnCompactViewportInsteadOfScrollingHorizontally() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.width(280.dp)) {
                    LibrarySavedControls(
                        layoutMode = LibraryLayoutMode.VERTICAL,
                        sourceMode = LibrarySourceMode.TRAKT,
                        sortOption = LibrarySortOption.ADDED_DESC,
                        verticalProjection = projection(),
                        searchExpanded = false,
                        onSectionSelected = {},
                        onTypeSelected = {},
                        onSortSelected = {},
                    )
                }
            }
        }

        compose.onNodeWithTag("library_saved_primary_filter_flow")
            .assertExists()
            .assert(!hasScrollAction())
        compose.onNodeWithText("Watchlist").assertIsDisplayed()
        compose.onNodeWithText("All types").assertIsDisplayed()
        compose.onNodeWithText("Recently added").assertIsDisplayed()
    }

    @Test
    fun selectedFacetsWrapOnCompactViewportInsteadOfHidingBeyondTheEdge() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.width(280.dp)) {
                    LibrarySavedControls(
                        layoutMode = LibraryLayoutMode.VERTICAL,
                        sourceMode = LibrarySourceMode.TRAKT,
                        sortOption = LibrarySortOption.ADDED_DESC,
                        verticalProjection = projection().copy(
                            selectedGenre = "Drama",
                            selectedYear = "2025",
                        ),
                        watchedFilter = LibraryWatchedFilter.WATCHED,
                        searchExpanded = false,
                        onSectionSelected = {},
                        onTypeSelected = {},
                        onGenreSelected = {},
                        onYearSelected = {},
                        onWatchedFilterSelected = {},
                        onSortSelected = {},
                    )
                }
            }
        }

        compose.onNodeWithTag("library_saved_active_facets_flow")
            .assertExists()
            .assert(!hasScrollAction())
        compose.onNodeWithText("Genre: Drama").assertIsDisplayed()
        compose.onNodeWithText("Year: 2025").assertIsDisplayed()
        compose.onNodeWithText("Watched: Watched").assertIsDisplayed()
    }

    @Test
    fun secondaryFiltersStayCollapsedUntilRequested() {
        val expanded = mutableStateOf(false)
        compose.setContent {
            NuvioTheme {
                Box(Modifier.width(360.dp)) {
                    LibrarySavedControls(
                        layoutMode = LibraryLayoutMode.VERTICAL,
                        sourceMode = LibrarySourceMode.TRAKT,
                        sortOption = LibrarySortOption.entries.first(),
                        verticalProjection = projection(),
                        advancedFiltersExpanded = expanded.value,
                        onAdvancedFiltersExpandedChange = { expanded.value = it },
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

        compose.onNodeWithText("More filters")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Additional filters are collapsed"))
            .performClick()

        compose.onNodeWithTag("library_saved_expanded_facets_flow")
            .assertExists()
            .assert(!hasScrollAction())
        compose.onNodeWithText("Genre: All").assertExists()
        compose.onNodeWithText("Year: All").assertExists()
        compose.onNodeWithText("Watched: All").assertExists()
        compose.onNodeWithText("Fewer filters")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Additional filters are expanded"))
    }

    @Test
    fun selectedSecondaryFacetsRemainVisibleWhileTheFilterPanelIsCollapsed() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.width(360.dp)) {
                    LibrarySavedControls(
                        layoutMode = LibraryLayoutMode.VERTICAL,
                        sourceMode = LibrarySourceMode.TRAKT,
                        sortOption = LibrarySortOption.entries.first(),
                        verticalProjection = projection().copy(
                            selectedGenre = "Drama",
                            selectedYear = "2025",
                        ),
                        watchedFilter = LibraryWatchedFilter.WATCHED,
                        advancedFiltersExpanded = false,
                        onSectionSelected = {},
                        onTypeSelected = {},
                        onGenreSelected = {},
                        onYearSelected = {},
                        onWatchedFilterSelected = {},
                        onSortSelected = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Genre: Drama").assertExists()
        compose.onNodeWithText("Year: 2025").assertExists()
        compose.onNodeWithText("Watched: Watched").assertExists()
        compose.onNodeWithText("Genre: All").assertDoesNotExist()
        compose.onNodeWithText("Year: All").assertDoesNotExist()
        compose.onNodeWithText("Watched: All").assertDoesNotExist()
    }

    @Test
    fun selectedFacetsRemainClearableWhenOtherFiltersRemoveTheirOptions() {
        val expanded = mutableStateOf(false)
        compose.setContent {
            NuvioTheme {
                Box(Modifier.width(360.dp)) {
                    LibrarySavedControls(
                        layoutMode = LibraryLayoutMode.VERTICAL,
                        sourceMode = LibrarySourceMode.TRAKT,
                        sortOption = LibrarySortOption.entries.first(),
                        verticalProjection = projection().copy(
                            availableGenres = emptyList(),
                            selectedGenre = "Drama",
                            availableYears = emptyList(),
                            selectedYear = "2025",
                        ),
                        watchedFilter = LibraryWatchedFilter.WATCHED,
                        advancedFiltersExpanded = expanded.value,
                        onAdvancedFiltersExpandedChange = { expanded.value = it },
                        onSectionSelected = {},
                        onTypeSelected = {},
                        onGenreSelected = {},
                        onYearSelected = {},
                        onWatchedFilterSelected = {},
                        onSortSelected = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Genre: Drama").assertExists()
        compose.onNodeWithText("Year: 2025").assertExists()
        compose.onNodeWithText("Watched: Watched").assertExists()

        compose.onNodeWithText("More filters (3)").performClick()
        compose.onNodeWithText("Genre: Drama").assertExists()
        compose.onNodeWithText("Year: 2025").assertExists()
        compose.onNodeWithText("Watched: Watched").assertExists()
    }

    @Test
    fun savedFilterInsetAndScrollCompensationFollowDisclosureState() {
        assertEquals(172.dp, librarySavedControlsInset(false, LibraryLayoutMode.VERTICAL))
        assertEquals(220.dp, librarySavedControlsInset(true, LibraryLayoutMode.VERTICAL))
        assertEquals(172.dp, librarySavedControlsInset(true, LibraryLayoutMode.HORIZONTAL))
        assertEquals(52, librarySavedControlsScrollOffset(12, 40))
        assertEquals(12, librarySavedControlsScrollOffset(52, -40))
        assertEquals(0, librarySavedControlsScrollOffset(8, -40))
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
    fun listLayoutKeepsSelectedFacetsVisibleWhenCollapsed() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.width(360.dp)) {
                    LibrarySavedControls(
                        layoutMode = LibraryLayoutMode.LIST,
                        sourceMode = LibrarySourceMode.TRAKT,
                        sortOption = LibrarySortOption.entries.first(),
                        verticalProjection = projection().copy(selectedGenre = "Drama", selectedYear = "2025"),
                        watchedFilter = LibraryWatchedFilter.WATCHED,
                        advancedFiltersExpanded = false,
                        onSectionSelected = {},
                        onTypeSelected = {},
                        onGenreSelected = {},
                        onYearSelected = {},
                        onWatchedFilterSelected = {},
                        onSortSelected = {},
                    )
                }
            }
        }
        compose.onNodeWithText("Genre: Drama").assertExists()
        compose.onNodeWithText("Year: 2025").assertExists()
        compose.onNodeWithText("Watched: Watched").assertExists()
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

        compose.onNodeWithText("Clear filters").assertExists().performClick()
        compose.runOnIdle { assertTrue(cleared) }
    }


    @Test
    fun savedSearchExpandsFromTheToolbarAndCollapsesWithoutAQuery() {
        val expanded = mutableStateOf(false)
        compose.setContent {
            NuvioTheme {
                Column(Modifier.width(360.dp)) {
                    LibrarySavedSearchToggle(
                        isExpanded = expanded.value,
                        query = "",
                        onExpandedChange = { expanded.value = it },
                    )
                    LibrarySavedControls(
                        layoutMode = LibraryLayoutMode.VERTICAL,
                        sourceMode = LibrarySourceMode.TRAKT,
                        sortOption = LibrarySortOption.entries.first(),
                        verticalProjection = projection(),
                        searchQuery = "",
                        searchExpanded = expanded.value,
                        onSectionSelected = {},
                        onTypeSelected = {},
                        onSortSelected = {},
                    )
                }
            }
        }

        compose.onNodeWithContentDescription("Search saved library").performClick()
        compose.onNodeWithText("Search saved library").assertExists()
        compose.onNodeWithContentDescription("Cancel").performClick()
        compose.onNodeWithText("Search saved library").assertDoesNotExist()
    }

    @Test
    fun activeSavedQueryRemainsVisibleAndCannotBeHiddenByTheToolbarToggle() {
        compose.setContent {
            NuvioTheme {
                Column(Modifier.width(360.dp)) {
                    LibrarySavedSearchToggle(
                        isExpanded = false,
                        query = "Dune",
                        onExpandedChange = {},
                    )
                    LibrarySavedControls(
                        layoutMode = LibraryLayoutMode.VERTICAL,
                        sourceMode = LibrarySourceMode.TRAKT,
                        sortOption = LibrarySortOption.entries.first(),
                        verticalProjection = projection(),
                        searchQuery = "Dune",
                        searchExpanded = false,
                        onSectionSelected = {},
                        onTypeSelected = {},
                        onSortSelected = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Dune").assertExists()
        compose.onNodeWithContentDescription("Search saved library").assertDoesNotExist()
    }

    @Test
    fun savedSearchIsVisibleAndItsClearActionRemovesOnlyTheQuery() {
        var query = "Dune"
        compose.setContent {
            NuvioTheme {
                Box(Modifier.width(360.dp)) {
                    LibrarySavedControls(
                        layoutMode = LibraryLayoutMode.VERTICAL,
                        sourceMode = LibrarySourceMode.TRAKT,
                        sortOption = LibrarySortOption.entries.first(),
                        verticalProjection = projection(),
                        searchQuery = query,
                        onSearchQueryChange = { query = it },
                        onSectionSelected = {},
                        onTypeSelected = {},
                        onSortSelected = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Search saved library").assertExists()
        compose.onNodeWithText("Dune").assertExists()
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.runOnIdle { assertEquals("", query) }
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
