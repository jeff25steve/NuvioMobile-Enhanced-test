package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import com.nuvio.app.core.ui.NuvioTheme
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

        compose.onNodeWithContentDescription("Refresh").assertIsNotEnabled()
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

        compose.onNodeWithContentDescription("Refresh").assertIsEnabled()
    }
}
