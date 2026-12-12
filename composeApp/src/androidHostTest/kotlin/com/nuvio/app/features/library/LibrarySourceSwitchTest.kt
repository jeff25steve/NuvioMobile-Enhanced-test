package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.nuvioTypeScale
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LibrarySourceSwitchTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun jellySourceSwitchSelectsTheRequestedLibraryDestination() {
        var selectedMode = LibraryViewMode.Saved
        compose.setContent {
            NuvioTheme {
                LibrarySourceSwitch(
                    selectedMode = selectedMode,
                    showServers = false,
                    onModeSelected = { selectedMode = it },
                )
            }
        }

        compose.onNodeWithTag("library_source_switch").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Saved").assertIsSelected()
        compose.onNodeWithContentDescription("Cloud").performClick()
        compose.runOnIdle {
            assertEquals(LibraryViewMode.Cloud, selectedMode)
        }
    }

    @Test
    fun libraryPageTitleUsesTheLargePageHeadingStyle() {
        val actualStyle = mutableStateOf<TextStyle?>(null)
        val expectedStyle = mutableStateOf<TextStyle?>(null)
        compose.setContent {
            NuvioTheme {
                val typeScale = MaterialTheme.nuvioTypeScale
                SideEffect {
                    actualStyle.value = libraryHeaderTitleStyle(typeScale)
                    expectedStyle.value = typeScale.titleLg
                }
            }
        }
        compose.runOnIdle {
            assertEquals(expectedStyle.value, actualStyle.value)
        }
    }

    @Test
    fun serverDestinationIsHiddenWhenServersAreUnavailable() {
        compose.setContent {
            NuvioTheme {
                LibrarySourceSwitch(
                    selectedMode = LibraryViewMode.Saved,
                    showServers = false,
                    onModeSelected = {},
                )
            }
        }
        compose.onAllNodesWithContentDescription("Servers").assertCountEquals(0)
    }

    @Test
    fun serverDestinationIsIncludedWhenServersAreAvailable() {
        compose.setContent {
            NuvioTheme {
                LibrarySourceSwitch(
                    selectedMode = LibraryViewMode.Saved,
                    showServers = true,
                    onModeSelected = {},
                )
            }
        }
        compose.onNodeWithContentDescription("Servers").assertIsDisplayed()
    }
}
