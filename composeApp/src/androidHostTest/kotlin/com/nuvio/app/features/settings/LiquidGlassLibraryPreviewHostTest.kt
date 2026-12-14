package com.nuvio.app.features.settings

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassSurfacesSettings
import com.nuvio.app.features.library.shouldAffectLibrarySourceSwitchTabIcons
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LiquidGlassLibraryPreviewHostTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun sourceSwitchTabRefractionIsEnabledOnlyForTheEditorPreview() {
        assertEquals(false, shouldAffectLibrarySourceSwitchTabIcons(isPreview = false))
        assertEquals(true, shouldAffectLibrarySourceSwitchTabIcons(isPreview = true))
    }

    @Test
    fun completedCloudPreviewRefreshDoesNotReplayAfterStateRestoration() {
        val restorationTester = StateRestorationTester(compose)
        var selectedSurfaceFromToolbar: LiquidGlassSurface? = null

        restorationTester.setContent {
            NuvioTheme {
                LiquidGlassLibraryPreview(
                    settings = LiquidGlassSurfacesSettings(),
                    selectedSurface = LiquidGlassSurface.LIBRARY,
                    onSelectSurface = { selectedSurfaceFromToolbar = it },
                )
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.scheduler.runCurrent()

        // Keep automatic synchronization enabled while changing Library destinations.
        // The Cloud tab and its lazy content must settle before the refresh animation
        // switches to deterministic manual-clock control.
        val cloudTab = compose.onNodeWithTag("library_source_tab_cloud")
        cloudTab.assertHasClickAction().performClick()
        cloudTab.assertIsSelected()
        compose.runOnIdle { selectedSurfaceFromToolbar = null }

        compose.mainClock.autoAdvance = false
        val refreshButton = compose.onNodeWithTag("cloud_library_refresh_button")
        refreshButton.assertHasClickAction().performClick()
        compose.runOnIdle {
            assertEquals(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS, selectedSurfaceFromToolbar)
        }
        // The refresh callback sets loading synchronously. One frame publishes the
        // disabled state; the keyed effect then owns only the 420 ms completion delay.
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.scheduler.runCurrent()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.scheduler.runCurrent()
        refreshButton.assertIsNotEnabled()

        compose.mainClock.advanceTimeBy(420 + 16)
        compose.mainClock.scheduler.runCurrent()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.scheduler.runCurrent()
        refreshButton.assertIsEnabled()

        restorationTester.emulateSavedInstanceStateRestore()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.scheduler.runCurrent()
        refreshButton.assertIsEnabled()
    }

    @Test
    fun glassPreviewHotspotAnnouncesWhichSurfaceIsSelected() {
        compose.setContent {
            NuvioTheme {
                GlassPreviewHotspot(
                    surface = LiquidGlassSurface.DETAILS,
                    selectedSurface = LiquidGlassSurface.DETAILS,
                    onClick = {},
                )
            }
        }

        compose.onAllNodes(isSelected()).assertCountEquals(1)
    }

    @Test
    fun libraryStudioDestinationTabsHaveAccessibleTouchTargetsAndSelectionSemantics() {
        compose.setContent {
            NuvioTheme {
                LiquidGlassLibraryPreview(
                    settings = LiquidGlassSurfacesSettings(),
                    selectedSurface = LiquidGlassSurface.LIBRARY,
                    onSelectSurface = {},
                )
            }
        }

        compose.onNodeWithTag("library_source_tab_downloaded").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("library_studio_saved_more_actions").assertHeightIsAtLeast(48.dp)

        val downloadedTab = compose.onNodeWithTag("library_source_tab_downloaded")
        downloadedTab.performClick()
        downloadedTab.assertIsSelected()
    }

    @Test
    fun libraryStudioSavedSearchRemainsCancellableWithAnActiveQuery() {
        compose.setContent {
            NuvioTheme {
                LiquidGlassLibraryPreview(
                    settings = LiquidGlassSurfacesSettings(),
                    selectedSurface = LiquidGlassSurface.LIBRARY,
                    onSelectSurface = {},
                )
            }
        }

        compose.onNodeWithContentDescription("Search saved library").performClick()
        val searchField = compose.onNodeWithTag("library_saved_search_field")
        searchField.performTextInput("Dune")
        compose.onNodeWithContentDescription("Cancel").assertIsDisplayed().performClick()
        compose.onAllNodesWithTag("library_saved_search_field").assertCountEquals(0)
        compose.onNodeWithContentDescription("Search saved library").assertIsDisplayed()
    }

    @Test
    fun libraryStudioUsesHorizontalBlankPosterShelvesAndThreeDestinations() {
        compose.setContent {
            NuvioTheme {
                LiquidGlassLibraryPreview(
                    settings = LiquidGlassSurfacesSettings(),
                    selectedSurface = LiquidGlassSurface.LIBRARY,
                    onSelectSurface = {},
                )
            }
        }

        val savedShelves = compose.onNodeWithTag("library_studio_saved_shelves")
        savedShelves.performScrollToNode(hasTestTag("library_studio_saved_movies_row"))
        compose.onNodeWithTag("library_studio_saved_movies_row").assertIsDisplayed()
        compose.onNodeWithTag("library_studio_saved_movies_row")
            .performScrollToNode(hasTestTag("library_studio_blank_poster_studio-saved-john-wick"))
        compose.onNodeWithTag("library_studio_blank_poster_studio-saved-john-wick").assertIsDisplayed()
        savedShelves.performScrollToNode(hasTestTag("library_studio_saved_series_row"))
        compose.onNodeWithTag("library_studio_saved_series_row").assertIsDisplayed()
        compose.onNodeWithTag("library_studio_saved_series_row")
            .performScrollToNode(hasTestTag("library_studio_blank_poster_studio-saved-the-boys"))
        compose.onNodeWithTag("library_studio_blank_poster_studio-saved-the-boys").assertIsDisplayed()
        compose.onAllNodesWithTag("library_source_tab_servers").assertCountEquals(0)

        compose.onNodeWithTag("library_source_tab_downloaded").performClick()
        compose.onAllNodesWithText("Dune: Part Two").onFirst().assertIsDisplayed()

        compose.onNodeWithTag("library_source_tab_cloud").performClick()
        compose.onNodeWithText("Torrentio").assertIsDisplayed()

        compose.onNodeWithTag("library_source_tab_saved").performClick()
        compose.onNodeWithTag("library_studio_saved_shelves")
            .performScrollToNode(hasTestTag("library_studio_saved_movies_row"))
        compose.onNodeWithTag("library_studio_saved_movies_row").assertIsDisplayed()
    }

    @Test
    fun tappingSavedSortGlassSelectsItsLibrarySurface() {
        var selectedSurface: LiquidGlassSurface? = null
        compose.setContent {
            NuvioTheme {
                LiquidGlassLibraryPreview(
                    settings = LiquidGlassSurfacesSettings(),
                    selectedSurface = LiquidGlassSurface.LIBRARY,
                    onSelectSurface = { selectedSurface = it },
                )
            }
        }

        compose.onNodeWithTag("library_saved_sort_filter_chip").assertHasClickAction().performClick()
        compose.runOnIdle {
            assertEquals(LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER, selectedSurface)
        }
    }

    @Test
    fun tappingSavedSourcePillSelectsTheMainLibraryGlassSurface() {
        var selectedSurface: LiquidGlassSurface? = null
        compose.setContent {
            NuvioTheme {
                LiquidGlassLibraryPreview(
                    settings = LiquidGlassSurfacesSettings(),
                    selectedSurface = LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER,
                    onSelectSurface = { selectedSurface = it },
                )
            }
        }

        compose.onNodeWithTag("library_source_tab_saved").assertHasClickAction().performClick()
        compose.runOnIdle {
            assertEquals(LiquidGlassSurface.LIBRARY, selectedSurface)
        }
    }

    @Test
    fun libraryStudioCloudFilePickerReturnsToTheSameCloudResults() {
        compose.setContent {
            NuvioTheme {
                LiquidGlassLibraryPreview(
                    settings = LiquidGlassSurfacesSettings(),
                    selectedSurface = LiquidGlassSurface.LIBRARY,
                    onSelectSurface = {},
                )
            }
        }

        compose.onNodeWithTag("library_source_tab_cloud").performClick()
        compose.onNodeWithText("Dune: Part Two").performClick()
        compose.onNodeWithText("Dune.Part.Two.2024.2160p.HDR.mkv").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Dune: Part Two").assertIsDisplayed()
    }

    @Test
    fun libraryStudioSingleFileCloudResultUsesTheDirectPlayPath() {
        compose.setContent {
            NuvioTheme {
                LiquidGlassLibraryPreview(
                    settings = LiquidGlassSurfacesSettings(),
                    selectedSurface = LiquidGlassSurface.LIBRARY,
                    onSelectSurface = {},
                )
            }
        }

        compose.onNodeWithTag("library_source_tab_cloud").performClick()
        compose.onNodeWithTag("library_cloud_preview_results")
            .performScrollToNode(hasContentDescription("Play Severance · Season 2"))
        compose.onNodeWithContentDescription("Play Severance · Season 2").performClick()

        compose.onNodeWithTag("library_cloud_preview_results")
            .performScrollToNode(hasText("Direct play preview: Severance.S02E01.1080p.mkv"))
        compose.onNodeWithText(
            "Direct play preview: Severance.S02E01.1080p.mkv",
        ).assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Back").assertCountEquals(0)
    }


}
