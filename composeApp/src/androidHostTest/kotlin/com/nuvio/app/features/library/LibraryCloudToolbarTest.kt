package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.stickyHeader
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioDropdownOption
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.cloud.CloudLibraryItemType
import com.nuvio.app.features.cloud.CloudLibraryUiState
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LibraryCloudToolbarTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun clearFiltersActionAppearsOnlyWhenFiltersAreActiveAndInvokesReset() {
        var cleared = false
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxWidth()) {
                    CloudLibraryToolbar(
                        uiState = CloudLibraryUiState(isLoaded = true, isEnabled = true, isRefreshing = false),
                        selectedProviderId = "torbox",
                        selectedType = null,
                        availableTypes = emptyList(),
                        onProviderSelected = {},
                        onTypeSelected = {},
                        onRefresh = {},
                        previewProviderOptions = listOf(
                            NuvioDropdownOption(key = "", label = "All providers"),
                            NuvioDropdownOption(key = "torbox", label = "Torbox"),
                        ),
                        showClearFilters = true,
                        onClearFilters = { cleared = true },
                    )
                }
            }
        }

        compose.onNodeWithText("Clear filters").assertExists().performClick()
        compose.runOnIdle { kotlin.test.assertTrue(cleared) }
    }

    @Test
    fun clearFiltersActionIsNotShownWhenNoFiltersAreActive() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxWidth()) {
                    CloudLibraryToolbar(
                        uiState = CloudLibraryUiState(isLoaded = true, isEnabled = true, isRefreshing = false),
                        selectedProviderId = null,
                        selectedType = null,
                        availableTypes = emptyList(),
                        onProviderSelected = {},
                        onTypeSelected = {},
                        onRefresh = {},
                        previewProviderOptions = listOf(NuvioDropdownOption(key = "", label = "All providers")),
                    )
                }
            }
        }

        compose.onNodeWithText("Clear filters").assertDoesNotExist()
    }

    @Test
    fun refreshActionIsDisabledWhileTheCloudLibraryIsRefreshing() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxWidth()) {
                    CloudLibraryToolbar(
                        uiState = CloudLibraryUiState(isLoaded = true, isEnabled = true, isRefreshing = true),
                        selectedProviderId = null,
                        selectedType = null,
                        availableTypes = emptyList(),
                        onProviderSelected = {},
                        onTypeSelected = {},
                        onRefresh = {},
                        previewProviderOptions = listOf(NuvioDropdownOption(key = "", label = "All providers")),
                    )
                }
            }
        }

        compose.onNodeWithContentDescription("Refresh cloud library").assertIsNotEnabled()
    }

    @Test
    fun refreshActionIsEnabledWhenIdle() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxWidth()) {
                    CloudLibraryToolbar(
                        uiState = CloudLibraryUiState(isLoaded = true, isEnabled = true, isRefreshing = false),
                        selectedProviderId = null,
                        selectedType = null,
                        availableTypes = emptyList(),
                        onProviderSelected = {},
                        onTypeSelected = {},
                        onRefresh = {},
                        previewProviderOptions = listOf(NuvioDropdownOption(key = "", label = "All providers")),
                    )
                }
            }
        }

        compose.onNodeWithContentDescription("Refresh cloud library").assertIsEnabled()
        compose.onNodeWithTag("cloud_library_refresh_button").assertHeightIsAtLeast(48.dp)
    }
    @Test
    fun providerAndTypeFiltersHaveFortyEightDpTouchTargets() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxWidth()) {
                    CloudLibraryToolbar(
                        uiState = CloudLibraryUiState(isLoaded = true, isEnabled = true, isRefreshing = false),
                        selectedProviderId = null,
                        selectedType = null,
                        availableTypes = listOf(com.nuvio.app.features.cloud.CloudLibraryItemType.Torrent),
                        onProviderSelected = {},
                        onTypeSelected = {},
                        onRefresh = {},
                        previewProviderOptions = listOf(
                            NuvioDropdownOption(key = "", label = "All providers"),
                            NuvioDropdownOption(key = "torbox", label = "Torbox"),
                        ),
                    )
                }
            }
        }

        compose.onNodeWithTag("library_cloud_provider_filter_chip")
            .assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("library_cloud_type_filter_chip")
            .assertHeightIsAtLeast(48.dp)
    }


    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun cloudFilterAndRefreshActionsRemainClickableInsideStickyHeader() {
        var selectedProvider: String? = null
        var selectedType: CloudLibraryItemType? = null
        var refreshCount = 0
        var filtersCleared = false

        compose.setContent {
            NuvioTheme {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    stickyHeader(key = "cloud-toolbar-test", contentType = "cloud_search_toolbar") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color.Black),
                        ) {
                            CloudLibraryToolbar(
                                uiState = CloudLibraryUiState(
                                    isLoaded = true,
                                    isEnabled = true,
                                    isRefreshing = false,
                                ),
                                selectedProviderId = selectedProvider,
                                selectedType = selectedType,
                                availableTypes = listOf(
                                    CloudLibraryItemType.Torrent,
                                    CloudLibraryItemType.Usenet,
                                ),
                                onProviderSelected = { selectedProvider = it },
                                onTypeSelected = { selectedType = it },
                                onRefresh = { refreshCount += 1 },
                                modifier = Modifier.padding(horizontal = 16.dp),
                                previewProviderOptions = listOf(
                                    NuvioDropdownOption(key = "", label = "All providers"),
                                    NuvioDropdownOption(key = "torbox", label = "Torbox"),
                                ),
                                showClearFilters = true,
                                onClearFilters = { filtersCleared = true },
                            )
                        }
                    }
                }
            }
        }

        compose.onNodeWithTag("library_cloud_provider_filter_chip").performClick()
        compose.onNodeWithText("Torbox").performClick()
        compose.runOnIdle { assertEquals("torbox", selectedProvider) }

        compose.onNodeWithTag("library_cloud_type_filter_chip").performClick()
        compose.onNodeWithText("Usenet").performClick()
        compose.runOnIdle { assertEquals(CloudLibraryItemType.Usenet, selectedType) }

        compose.onNodeWithContentDescription("Refresh cloud library").performClick()
        compose.onNodeWithText("Clear filters").performClick()
        compose.runOnIdle {
            assertEquals(1, refreshCount)
            kotlin.test.assertTrue(filtersCleared)
        }
    }

}
