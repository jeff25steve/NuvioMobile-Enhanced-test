package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LibraryCloudContentTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun resultHeaderShowsTheVisibleMatchCount() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxWidth()) {
                    CloudLibraryResultsHeader(resultCount = 2)
                }
            }
        }

        compose.onNodeWithText("2 results").assertExists()
    }

    @Test
    fun resultHeaderUsesSingularCopyForOneMatch() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxWidth()) {
                    CloudLibraryResultsHeader(resultCount = 1)
                }
            }
        }

        compose.onNodeWithText("1 result").assertExists()
    }

    @Test
    fun cloudCardShowsProviderTypeAndMakesTheChooserActionObvious() {
        var openedChooser = false
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxWidth()) {
                    CloudLibraryRow(
                        item = CloudLibraryItem(
                            providerId = "torbox",
                            providerName = "Torbox",
                            id = "release-1",
                            type = CloudLibraryItemType.Torrent,
                            name = "Dune: Part Two",
                            files = listOf(
                                CloudLibraryFile(id = "movie-1", name = "Dune.Part.Two.mkv"),
                                CloudLibraryFile(id = "sample-1", name = "sample.mkv"),
                            ),
                        ),
                        onClick = { openedChooser = true },
                    )
                }
            }
        }

        compose.onNodeWithText("Dune: Part Two").assertExists()
        compose.onNodeWithText("Torbox").assertExists()
        compose.onNodeWithText("2 playable files").assertExists()
        compose.onNodeWithContentDescription("Choose a file for Dune: Part Two")
            .assertHasClickAction()
            .performClick()
        compose.runOnIdle { assertTrue(openedChooser) }
    }


    @Test
    fun largeCloudFilePickerComposesOnlyVisibleRows() {
        val files = (1..80).map { index ->
            CloudLibraryFile(
                id = "episode-$index",
                name = "Archive entry " + index.toString().padStart(3, '0') + ".mkv",
                sizeBytes = 1_000_000_000L + index,
            )
        }

        compose.setContent {
            NuvioTheme {
                LazyColumn(Modifier.fillMaxSize()) {
                    cloudLibraryFilePickerContent(
                        cloudItem = CloudLibraryItem(
                            providerId = "torbox",
                            providerName = "Torbox",
                            id = "large-archive",
                            type = CloudLibraryItemType.Torrent,
                            name = "Large archive",
                            files = files,
                        ),
                        keyPrefix = "large-picker",
                        onBack = {},
                        onFileSelected = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Archive entry 001.mkv").assertExists()
        compose.onNodeWithText("Archive entry 080.mkv").assertDoesNotExist()
    }

    @Test
    fun singlePlayableFileExposesDirectPlayRatherThanAFileChooser() {
        var played = false
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxWidth()) {
                    CloudLibraryRow(
                        item = CloudLibraryItem(
                            providerId = "torbox",
                            providerName = "Torbox",
                            id = "release-single",
                            type = CloudLibraryItemType.Torrent,
                            name = "Arrival",
                            files = listOf(CloudLibraryFile(id = "movie-2", name = "Arrival.mkv")),
                        ),
                        onClick = { played = true },
                    )
                }
            }
        }

        compose.onNodeWithContentDescription("Play Arrival")
            .assertHasClickAction()
            .performClick()
        compose.runOnIdle { assertTrue(played) }
    }

    @Test
    fun filePickerKeepsEachFileChoiceEasyToTap() {
        var selectedFile: String? = null
        compose.setContent {
            NuvioTheme {
                LazyColumn(Modifier.fillMaxSize()) {
                    cloudLibraryFilePickerContent(
                        cloudItem = CloudLibraryItem(
                            providerId = "torbox",
                            providerName = "Torbox",
                            id = "release-2",
                            type = CloudLibraryItemType.Torrent,
                            name = "Severance",
                            files = listOf(
                                CloudLibraryFile(
                                    id = "episode-1",
                                    name = "Severance.S02E01.mkv",
                                    sizeBytes = 1_500_000_000L,
                                ),
                            ),
                        ),
                        keyPrefix = "test-picker",
                        onBack = {},
                        onFileSelected = { selectedFile = it.id },
                    )
                }
            }
        }

        compose.onNodeWithText("Severance.S02E01.mkv").assertExists()
        compose.onNodeWithContentDescription("Play file Severance.S02E01.mkv")
            .assertHasClickAction()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.runOnIdle { kotlin.test.assertEquals("episode-1", selectedFile) }
    }
}
