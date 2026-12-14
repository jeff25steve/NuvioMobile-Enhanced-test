package com.nuvio.app.features.settings

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceOverrides
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceRecipe
import com.nuvio.app.features.library.LibraryViewMode
import com.nuvio.app.features.home.components.posterGridColumnCountForWidth
import com.nuvio.app.core.ui.glass.liquidGlassSurfaceRecipe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiquidGlassPreviewSizingTest {
    @Test
    fun streamSearchAndResumePreviewIsTallEnoughForBothControls() {
        assertEquals(152f, LIQUID_GLASS_STREAM_SELECTION_PREVIEW_HEIGHT_DP, 0f)
    }

    @Test
    fun libraryStudioAvailablePreviewHeightUsesMeasuredHeaderAndSingleGap() {
        assertEquals(
            368.dp,
            liquidGlassLibraryStudioAvailablePreviewHeight(
                viewportHeight = 456.dp,
                stickyHeaderHeight = 76.dp,
            ),
        )
        assertEquals(
            0.dp,
            liquidGlassLibraryStudioAvailablePreviewHeight(
                viewportHeight = 80.dp,
                stickyHeaderHeight = 76.dp,
            ),
        )
    }

    @Test
    fun libraryStudioUsesBlankPosterBackdropOnlyForSavedDestination() {
        assertEquals(true, libraryStudioUsesPosterBackdrop(LibraryViewMode.Saved))
        assertEquals(false, libraryStudioUsesPosterBackdrop(LibraryViewMode.Downloaded))
        assertEquals(false, libraryStudioUsesPosterBackdrop(LibraryViewMode.Cloud))
        assertEquals(false, libraryStudioUsesPosterBackdrop(LibraryViewMode.Servers))
    }

    @Test
    fun libraryStudioPreviewUsesAReadablePhoneAndTabletViewport() {
        assertEquals(440.dp, liquidGlassLibraryStudioPreviewHeight(360.dp))
        assertEquals(520.dp, liquidGlassLibraryStudioPreviewHeight(800.dp))
    }

    @Test
    fun libraryStudioPreviewShrinksToShortLandscapeAndSplitWindowSpace() {
        assertEquals(320.dp, liquidGlassLibraryStudioPreviewHeight(360.dp, 320.dp))
        assertEquals(280.dp, liquidGlassLibraryStudioPreviewHeight(800.dp, 280.dp))
    }

    @Test
    fun libraryStudioPreviewUsesAllSmallAvailableSpaceWithoutOverflowing() {
        assertEquals(180.dp, liquidGlassLibraryStudioPreviewHeight(360.dp, 180.dp))
        assertEquals(224.dp, liquidGlassLibraryStudioPreviewHeight(360.dp, 224.dp))
    }

    @Test
    fun libraryStudioPreviewKeepsPreferredHeightWhenSheetSpaceIsNotMeasuredYet() {
        assertEquals(440.dp, liquidGlassLibraryStudioPreviewHeight(360.dp, Dp.Infinity))
    }

    @Test
    fun libraryStudioPreviewDoesNotGrowWhenTheMeasuredViewportHasNoRemainingHeight() {
        assertEquals(0.dp, liquidGlassLibraryStudioPreviewHeight(360.dp, 0.dp))
    }

    @Test
    fun playerPreviewHeightPreservesLandscapeSixteenByNineRatio() {
        assertEquals(180.dp, liquidGlassPlayerPreviewHeight(320.dp))
        assertEquals(202.5.dp, liquidGlassPlayerPreviewHeight(360.dp))
    }

    @Test
    fun playerPreviewScaleUsesAnEightHundredDpLandscapeCanvas() {
        assertEquals(0.4f, liquidGlassPlayerPreviewScale(320.dp), 0.001f)
        assertEquals(0.45f, liquidGlassPlayerPreviewScale(360.dp), 0.001f)
        assertEquals(1f, liquidGlassPlayerPreviewScale(800.dp), 0.001f)
    }

    @Test
    fun highlightSwitchDefaultsMatchProductionSurfaceRecipes() {
        assertEquals(false, LiquidGlassSurface.DETAIL_HEADER.defaultWithHighlight)
        assertEquals(true, LiquidGlassSurface.DETAILS.defaultWithHighlight)
        assertEquals(true, LiquidGlassSurface.BOTTOM_SHEETS.defaultWithHighlight)
        assertEquals(true, LiquidGlassSurface.STREAM_RESULTS.defaultWithHighlight)
    }

    @Test
    fun everyLiquidGlassSurfaceHasAValidPreviewRecipe() {
        LiquidGlassSurface.entries.forEach { surface ->
            val recipe = liquidGlassSurfaceRecipe(surface, LiquidGlassSurfaceOverrides())
            assertTrue(recipe.cornerRadiusPercent.isFinite() && recipe.cornerRadiusPercent in 0f..50f, surface.name)
            assertTrue(recipe.blurRadiusDp.isFinite() && recipe.blurRadiusDp in 0f..32f, surface.name)
            assertTrue(recipe.refractionHeightDp.isFinite() && recipe.refractionHeightDp in 0f..48f, surface.name)
            assertTrue(recipe.refractionAmountDp.isFinite() && recipe.refractionAmountDp in 0f..48f, surface.name)
            assertTrue(recipe.tintOpacity.isFinite() && recipe.tintOpacity in 0f..1f, surface.name)
        }
    }

    @Test
    fun libraryPreviewRecipesMatchTheirProductionGlassDefaults() {
        val defaults = LiquidGlassSurfaceOverrides()
        assertEquals(
            LiquidGlassSurfaceRecipe(36f, 12f, 6f, 9f, 0.32f),
            liquidGlassSurfaceRecipe(LiquidGlassSurface.LIBRARY_SAVED_TYPE_FILTER, defaults),
        )
        assertEquals(
            LiquidGlassSurfaceRecipe(36f, 12f, 6f, 9f, 0.32f),
            liquidGlassSurfaceRecipe(LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER, defaults),
        )
        assertEquals(
            LiquidGlassSurfaceRecipe(36f, 12f, 6f, 9f, 0.32f),
            liquidGlassSurfaceRecipe(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS, defaults),
        )
        assertEquals(
            LiquidGlassSurfaceRecipe(36f, 12f, 6f, 9f, 0.34f),
            liquidGlassSurfaceRecipe(LiquidGlassSurface.LIBRARY_CLOUD_SEARCH, defaults),
        )
        assertEquals(
            LiquidGlassSurfaceRecipe(15f, 12f, 6f, 9f, 0.38f),
            liquidGlassSurfaceRecipe(LiquidGlassSurface.LIBRARY_CLOUD_CARDS, defaults),
        )
    }

    @Test
    fun hiddenCalendarSelectionFallsBackToTheSavedLibrarySurface() {
        val visible = libraryStudioSelectableSurfaces(
            mode = LibraryViewMode.Saved,
            calendarVisible = false,
        )
        assertEquals(
            LiquidGlassSurface.LIBRARY,
            libraryStudioResolvedPreviewSurface(
                mode = LibraryViewMode.Saved,
                selectedSurface = LiquidGlassSurface.LIBRARY_CALENDAR,
                selectableSurfaces = visible,
            ),
        )
    }

    @Test
    fun legacyCloudCardSelectionFallsBackToCloudFiltersWhenResultsAreVisible() {
        val resultSurfaces = libraryStudioSelectableSurfaces(
            mode = LibraryViewMode.Cloud,
            calendarVisible = false,
            cloudToolbarVisible = true,
        )
        assertEquals(
            LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
            libraryStudioResolvedPreviewSurface(
                mode = LibraryViewMode.Cloud,
                selectedSurface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
                selectableSurfaces = resultSurfaces,
            ),
        )
    }

    @Test
    fun hiddenCloudToolbarFallsBackToTheSharedLibrarySurface() {
        val filePickerSurfaces = libraryStudioSelectableSurfaces(
            mode = LibraryViewMode.Cloud,
            calendarVisible = false,
            cloudToolbarVisible = false,
        )
        assertEquals(setOf(LiquidGlassSurface.LIBRARY), filePickerSurfaces)
        assertEquals(
            LiquidGlassSurface.LIBRARY,
            libraryStudioResolvedPreviewSurface(
                mode = LibraryViewMode.Cloud,
                selectedSurface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
                selectableSurfaces = filePickerSurfaces,
            ),
        )
        assertEquals(
            LiquidGlassSurface.LIBRARY,
            libraryStudioResolvedPreviewSurface(
                mode = LibraryViewMode.Cloud,
                selectedSurface = LiquidGlassSurface.LIBRARY_CLOUD_SEARCH,
                selectableSurfaces = filePickerSurfaces,
            ),
        )
    }

    @Test
    fun detailActionPreviewTargetsMatchTheConfiguredProductionActionLayout() {
        val detailsOnly = setOf(LiquidGlassSurface.DETAILS)
        val detailsAndDownload = setOf(
            LiquidGlassSurface.DETAILS,
            LiquidGlassSurface.DETAIL_PRIMARY_ACTION,
        )

        assertEquals(
            detailsOnly,
            liquidGlassDetailActionPreviewSelectableSurfaces(
                iconActionRow = true,
                downloadActionAvailable = true,
            ),
        )
        assertEquals(
            detailsOnly,
            liquidGlassDetailActionPreviewSelectableSurfaces(
                iconActionRow = true,
                downloadActionAvailable = false,
            ),
        )
        assertEquals(
            detailsAndDownload,
            liquidGlassDetailActionPreviewSelectableSurfaces(
                iconActionRow = false,
                downloadActionAvailable = true,
            ),
        )
        assertEquals(
            detailsOnly,
            liquidGlassDetailActionPreviewSelectableSurfaces(
                iconActionRow = false,
                downloadActionAvailable = false,
            ),
        )
    }
    @Test
    fun libraryStudioExposesOnlySavedControlsPresentInTheHorizontalPhonePreview() {
        assertEquals(
            setOf(LiquidGlassSurface.LIBRARY, LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER),
            libraryStudioSelectableSurfaces(LibraryViewMode.Saved, calendarVisible = false),
        )
        assertFalse(
            LiquidGlassSurface.LIBRARY_SAVED_TYPE_FILTER in
                libraryStudioSelectableSurfaces(LibraryViewMode.Saved, calendarVisible = false),
        )
        assertTrue(LiquidGlassSurface.LIBRARY_CALENDAR in libraryStudioSelectableSurfaces(LibraryViewMode.Saved, calendarVisible = true))
    }

    @Test
    fun downloadedAndServersExposeOnlyTheNavigationMaterial() {
        val expected = setOf(LiquidGlassSurface.LIBRARY)
        assertEquals(expected, libraryStudioSelectableSurfaces(LibraryViewMode.Downloaded, calendarVisible = false))
        assertEquals(expected, libraryStudioSelectableSurfaces(LibraryViewMode.Servers, calendarVisible = false))
    }

    @Test
    fun cloudContentCardsNeverBecomeGlassPreviewTargets() {
        val resultsVisible = libraryStudioSelectableSurfaces(
            LibraryViewMode.Cloud,
            calendarVisible = false,
            cloudToolbarVisible = true,
        )
        val filePickerVisible = libraryStudioSelectableSurfaces(
            LibraryViewMode.Cloud,
            calendarVisible = false,
            cloudToolbarVisible = false,
        )
        assertTrue(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS in resultsVisible)
        assertTrue(LiquidGlassSurface.LIBRARY_CLOUD_SEARCH in resultsVisible)
        assertFalse(LiquidGlassSurface.LIBRARY_CLOUD_CARDS in resultsVisible)
        assertFalse(LiquidGlassSurface.LIBRARY_CLOUD_CARDS in filePickerVisible)
    }


    @Test
    fun cloudNoResultsHidesBothToolbarAndCardGlassTargets() {
        val emptyResults = libraryStudioSelectableSurfaces(
            mode = LibraryViewMode.Cloud,
            calendarVisible = false,
            cloudToolbarVisible = true,
        )

        assertEquals(
            setOf(
                LiquidGlassSurface.LIBRARY,
                LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
                LiquidGlassSurface.LIBRARY_CLOUD_SEARCH,
            ),
            emptyResults,
        )
    }

    @Test
    fun primaryStudioSurfaceMatchesEachDestination() {
        assertEquals(LiquidGlassSurface.LIBRARY, libraryStudioPrimarySurface(LibraryViewMode.Saved))
        assertEquals(LiquidGlassSurface.LIBRARY, libraryStudioPrimarySurface(LibraryViewMode.Downloaded))
        assertEquals(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS, libraryStudioPrimarySurface(LibraryViewMode.Cloud))
        assertEquals(LiquidGlassSurface.LIBRARY, libraryStudioPrimarySurface(LibraryViewMode.Servers))
    }

    @Test
    fun libraryStudioPosterDensityMatchesProductionAvailableWidthPolicy() {
        assertEquals(3, posterGridColumnCountForWidth(360.dp))
        assertEquals(3, posterGridColumnCountForWidth(520.dp))
        assertEquals(5, posterGridColumnCountForWidth(840.dp))
        assertEquals(6, posterGridColumnCountForWidth(1000.dp))
        assertEquals(7, posterGridColumnCountForWidth(1400.dp))
    }
}


