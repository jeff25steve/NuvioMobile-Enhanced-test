package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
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

        compose.onNodeWithTag("library_source_tab_saved")
            .assertIsSelected()
        compose.onNodeWithTag("library_source_tab_cloud")
            .assertIsNotSelected()
        compose.onNodeWithTag("library_source_tab_saved")
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun compactSourceSwitchKeepsEveryDestinationAccessibleWithoutScrolling() {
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

        compose.onAllNodes(hasScrollAction()).assertCountEquals(0)
        compose.onNodeWithTag("library_source_tab_saved").assertIsDisplayed()
        compose.onNodeWithTag("library_source_tab_downloaded").assertIsDisplayed()
        compose.onNodeWithTag("library_source_tab_cloud").assertIsDisplayed()
        compose.onNodeWithTag("library_source_tab_servers")
            .assertIsSelected()
            .assertHeightIsAtLeast(48.dp)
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

        compose.onNodeWithTag("library_saved_primary_filter_flow").assertIsDisplayed()
        compose.onAllNodes(hasScrollAction()).assertCountEquals(0)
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

        compose.onNodeWithTag("library_saved_active_facets_flow").assertIsDisplayed()
        compose.onAllNodes(hasScrollAction()).assertCountEquals(0)
        compose.onNodeWithText("Genre: Drama").assertIsDisplayed()
        compose.onNodeWithText("Year: 2025").assertIsDisplayed()
        compose.onNodeWithText("Watched: Watched").assertIsDisplayed()
    }

    @Test
    fun savedFilterInsetAndScrollCompensationFollowDisclosureState() {
        assertEquals(132.dp, librarySavedControlsInset(false, LibraryLayoutMode.VERTICAL))
        assertEquals(180.dp, librarySavedControlsInset(true, LibraryLayoutMode.VERTICAL))
        assertEquals(132.dp, librarySavedControlsInset(true, LibraryLayoutMode.HORIZONTAL))
        assertEquals(52, librarySavedControlsScrollOffset(12, 40))
        assertEquals(12, librarySavedControlsScrollOffset(52, -40))
        assertEquals(0, librarySavedControlsScrollOffset(8, -40))
    }

    @Test
    fun displayPreferencesShowDirectLayoutChoicesAndKeepDensityOptionsTogether() {
        compose.setContent {
            NuvioTheme {
                LibraryDisplayOptionsSheet(
                    layoutMode = LibraryLayoutMode.VERTICAL,
                    onLayoutModeSelected = {},
                    listDensity = LibraryListDensity.COMFORTABLE,
                    onListDensitySelected = {},
                    gridDensity = LibraryGridDensity.READABLE,
                    onGridDensitySelected = {},
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithText("Layout").assertIsDisplayed()
        compose.onNodeWithTag("library_display_layout_horizontal").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("library_display_layout_vertical").assertIsDisplayed()
        compose.onNodeWithTag("library_display_layout_list").assertHeightIsAtLeast(48.dp)
        compose.onAllNodesWithTag("library_display_layout_chip").assertCountEquals(0)
        compose.onNodeWithTag("library_saved_density_controls").assertIsDisplayed()
    }

    @Test
    fun displayLayoutChoiceUpdatesSelectionWithOneTap() {
        val selectedLayout = mutableStateOf(LibraryLayoutMode.VERTICAL)
        compose.setContent {
            NuvioTheme {
                LibraryDisplayOptionsSheet(
                    layoutMode = selectedLayout.value,
                    onLayoutModeSelected = { selectedLayout.value = it },
                    listDensity = LibraryListDensity.COMFORTABLE,
                    onListDensitySelected = {},
                    gridDensity = LibraryGridDensity.READABLE,
                    onGridDensitySelected = {},
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithTag("library_display_layout_vertical").assertIsSelected()
        compose.onNodeWithTag("library_display_layout_list").performClick()
        compose.runOnIdle { assertEquals(LibraryLayoutMode.LIST, selectedLayout.value) }
        compose.onNodeWithTag("library_display_layout_list").assertIsSelected()
        compose.onNodeWithTag("library_display_layout_vertical").assertIsNotSelected()
    }


    @Test
    fun primarySavedFilterChipsHaveFortyEightDpTouchTargets() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.width(360.dp)) {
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

        compose.onNodeWithTag("library_saved_type_filter_chip").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("library_saved_sort_filter_chip").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun horizontalLayoutKeepsItsSupportedSortControlVisible() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.width(360.dp)) {
                    LibrarySavedControls(
                        layoutMode = LibraryLayoutMode.HORIZONTAL,
                        sourceMode = LibrarySourceMode.TRAKT,
                        searchExpanded = false,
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
        compose.onNodeWithText("Genre: Drama").assertIsDisplayed()
        compose.onNodeWithText("Year: 2025").assertIsDisplayed()
        compose.onNodeWithText("Watched: Watched").assertIsDisplayed()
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

        compose.onNodeWithText("Clear filters").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(cleared) }
    }


    @Test
    @Config(qualifiers = "w640dp-h800dp")
    fun moreFiltersAndClearActionsShareTheAdaptivePrimaryRow() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.width(640.dp)) {
                    LibrarySavedControls(
                        layoutMode = LibraryLayoutMode.VERTICAL,
                        sourceMode = LibrarySourceMode.TRAKT,
                        sortOption = LibrarySortOption.ADDED_DESC,
                        verticalProjection = projection(),
                        searchExpanded = false,
                        onSectionSelected = {},
                        onTypeSelected = {},
                        onSortSelected = {},
                        showClearFilters = true,
                        onClearFilters = {},
                    )
                }
            }
        }

        val sortTop = compose.onNodeWithTag("library_saved_sort_filter_chip")
            .fetchSemanticsNode().boundsInRoot.top
        val moreFiltersTop = compose.onNodeWithTag("library_saved_more_filters")
            .fetchSemanticsNode().boundsInRoot.top
        val clearFiltersTop = compose.onNodeWithTag("library_saved_clear_filters")
            .fetchSemanticsNode().boundsInRoot.top

        compose.onNodeWithTag("library_saved_primary_filter_row").assertIsDisplayed()
        assertEquals(sortTop, moreFiltersTop)
        assertEquals(sortTop, clearFiltersTop)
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
                        onCancelSearch = { expanded.value = false },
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

        compose.onNodeWithTag("library_saved_search_toggle").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Search saved library").performClick()
        compose.onNodeWithText("Search saved library").assertIsDisplayed()
        compose.onNodeWithContentDescription("Cancel").performClick()
        compose.onAllNodesWithText("Search saved library").assertCountEquals(0)
    }

    @Test
    fun activeSavedQueryCanBeCancelledInOneActionFromTheToolbar() {
        val query = mutableStateOf("Dune")
        val expanded = mutableStateOf(false)
        compose.setContent {
            NuvioTheme {
                Column(Modifier.width(360.dp)) {
                    LibrarySavedSearchToggle(
                        isExpanded = expanded.value,
                        query = query.value,
                        onExpandedChange = { expanded.value = it },
                        onCancelSearch = {
                            query.value = ""
                            expanded.value = false
                        },
                    )
                    LibrarySavedControls(
                        layoutMode = LibraryLayoutMode.VERTICAL,
                        sourceMode = LibrarySourceMode.TRAKT,
                        sortOption = LibrarySortOption.entries.first(),
                        verticalProjection = projection(),
                        searchQuery = query.value,
                        onSearchQueryChange = { query.value = it },
                        searchExpanded = expanded.value,
                        onSectionSelected = {},
                        onTypeSelected = {},
                        onSortSelected = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Dune").assertIsDisplayed()
        compose.onNodeWithContentDescription("Cancel").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals("", query.value)
            assertTrue(!expanded.value)
        }
        compose.onAllNodesWithTag("library_saved_search_field").assertCountEquals(0)
        compose.onNodeWithContentDescription("Search saved library").assertIsDisplayed()
    }

    @Test
    fun savedSearchIsVisibleAndItsClearActionRemovesOnlyTheQuery() {
        val query = mutableStateOf("Dune")
        compose.setContent {
            NuvioTheme {
                Box(Modifier.width(360.dp)) {
                    LibrarySavedControls(
                        layoutMode = LibraryLayoutMode.VERTICAL,
                        sourceMode = LibrarySourceMode.TRAKT,
                        sortOption = LibrarySortOption.entries.first(),
                        verticalProjection = projection(),
                        searchQuery = query.value,
                        onSearchQueryChange = { query.value = it },
                        onSectionSelected = {},
                        onTypeSelected = {},
                        onSortSelected = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Dune").assertIsDisplayed()
        compose.onAllNodesWithText("Clear filters").assertCountEquals(0)
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.runOnIdle { assertEquals("", query.value) }
        compose.onNodeWithText("Search saved library").assertIsDisplayed()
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
