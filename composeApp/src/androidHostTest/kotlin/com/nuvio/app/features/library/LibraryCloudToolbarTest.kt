package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.NuvioDropdownOption
import com.nuvio.app.features.cloud.CloudLibraryUiState
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test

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

}
