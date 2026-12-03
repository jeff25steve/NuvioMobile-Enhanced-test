package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNode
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
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LibraryListContentTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun titleFirstRowKeepsItsTitleVisibleAndRemainsClickableWithoutArtwork() {
        val item = LibraryItem("the-batman", "movie", "The Batman", releaseInfo = "2022", savedAtEpochMs = 1L)
        val section = LibrarySection("watchlist", "Watchlist", listOf(item))
        val projection = LibraryVerticalProjection(
            availableSections = listOf(section),
            selectedSectionKey = "watchlist",
            availableTypes = listOf("movie"),
            selectedType = null,
            entries = listOf(LibraryVerticalEntry(item, section)),
            typeCounts = mapOf("movie" to 1),
            allTypesCount = 1,
        )
        var opened = false
        compose.setContent {
            NuvioTheme {
                LazyColumn {
                    libraryListContent(
                        projection = projection,
                        releaseInfoFor = { it.releaseInfo.orEmpty() },
                        watchedKeys = emptySet(),
                        fullyWatchedSeriesKeys = emptySet(),
                        posterPattern = "",
                        onPosterClick = { opened = it.id == "the-batman" },
                        onPosterLongClick = null,
                    )
                }
            }
        }
        compose.onNodeWithText("The Batman").assertExists()
        compose.onNode(hasClickAction()).performClick()
        compose.runOnIdle { assertTrue(opened) }
    }

    @Test
    fun compactTitleFirstRowKeepsItsTitleVisibleAndRemainsClickableWithoutArtwork() {
        val item = LibraryItem("compact-batman", "movie", "The Batman", releaseInfo = "2022", savedAtEpochMs = 1L)
        val section = LibrarySection("watchlist", "Watchlist", listOf(item))
        val projection = LibraryVerticalProjection(
            availableSections = listOf(section),
            selectedSectionKey = "watchlist",
            availableTypes = listOf("movie"),
            selectedType = null,
            entries = listOf(LibraryVerticalEntry(item, section)),
            typeCounts = mapOf("movie" to 1),
            allTypesCount = 1,
        )
        var opened = false
        compose.setContent {
            NuvioTheme {
                LazyColumn {
                    libraryListContent(
                        projection = projection,
                        releaseInfoFor = { it.releaseInfo.orEmpty() },
                        watchedKeys = emptySet(),
                        fullyWatchedSeriesKeys = emptySet(),
                        posterPattern = "",
                        onPosterClick = { opened = it.id == "compact-batman" },
                        onPosterLongClick = null,
                        density = LibraryListDensity.COMPACT,
                    )
                }
            }
        }
        compose.onNodeWithText("The Batman").assertExists()
        compose.onNode(hasClickAction()).performClick()
        compose.runOnIdle { assertTrue(opened) }
    }

    @Test
    fun alphabetRailAnnouncesAndSelectsTheRequestedLetter() {
        var selectedLetter: Char? = null
        compose.setContent {
            NuvioTheme {
                LibraryLetterRail(
                    jumps = listOf(
                        LibraryLetterJump('A', 0),
                        LibraryLetterJump('B', 12),
                        LibraryLetterJump('Z', 24),
                    ),
                    selectedLetter = 'A',
                    onLetterSelected = { selectedLetter = it },
                )
            }
        }
        compose.onNodeWithContentDescription("Jump to B").assertExists().performClick()
        compose.runOnIdle { assertEquals('B', selectedLetter) }
    }
    @Test
    fun listDensityControlChangesTheSelectedPreference() {
        var selectedDensity = LibraryListDensity.COMFORTABLE
        compose.setContent {
            NuvioTheme {
                LibraryDensityControls(
                    layoutMode = LibraryLayoutMode.LIST,
                    listDensity = selectedDensity,
                    onListDensitySelected = { selectedDensity = it },
                    gridDensity = LibraryGridDensity.READABLE,
                    onGridDensitySelected = {},
                )
            }
        }
        compose.onNodeWithText("List density: Comfortable").performClick()
        compose.onNodeWithText("Compact").performClick()
        compose.runOnIdle { assertEquals(LibraryListDensity.COMPACT, selectedDensity) }
    }

    @Test
    fun posterDensityControlChangesTheSelectedPreference() {
        var selectedDensity = LibraryGridDensity.READABLE
        compose.setContent {
            NuvioTheme {
                LibraryDensityControls(
                    layoutMode = LibraryLayoutMode.VERTICAL,
                    listDensity = LibraryListDensity.COMFORTABLE,
                    onListDensitySelected = {},
                    gridDensity = selectedDensity,
                    onGridDensitySelected = { selectedDensity = it },
                )
            }
        }
        compose.onNodeWithText("Poster density: Readable").performClick()
        compose.onNodeWithText("Dense").performClick()
        compose.runOnIdle { assertEquals(LibraryGridDensity.DENSE, selectedDensity) }
    }

}
