package com.nuvio.app.features.library

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import com.nuvio.app.features.cloud.CloudLibraryProviderState
import com.nuvio.app.features.cloud.CloudLibraryUiState
import com.nuvio.app.features.debrid.DebridProviders
import java.io.File
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals

/** Native content-only captures with the production Cloud black backdrop, no glass or remote metadata. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryCloudModeVisualEvidenceTest {
    @get:Rule val compose = createComposeRule()

    private val direct = CloudLibraryItem(
        providerId = DebridProviders.Torbox.id, providerName = DebridProviders.Torbox.displayName,
        id = "release-a", type = CloudLibraryItemType.Torrent, name = "Synthetic title",
        files = listOf(CloudLibraryFile(id = "movie", name = "Movie.mkv")),
        status = "ready",
    )
    private val archive = CloudLibraryItem(
        providerId = DebridProviders.Premiumize.id, providerName = DebridProviders.Premiumize.displayName,
        id = "release-b", type = CloudLibraryItemType.Torrent, name = "Synthetic title",
        files = listOf(
            CloudLibraryFile(id = "episode-1", name = "Episode one.mkv"),
            CloudLibraryFile(id = "episode-2", name = "Episode two.mkv"),
        ),
        status = "ready",
    )
    private val waiting = CloudLibraryItem(
        providerId = DebridProviders.Premiumize.id, providerName = DebridProviders.Premiumize.displayName,
        id = "release-c", type = CloudLibraryItemType.Usenet, name = "Waiting title",
        status = "downloading", progressFraction = 0.4f,
    )
    private val uiState = CloudLibraryUiState(
        isLoaded = true,
        providers = listOf(
            CloudLibraryProviderState(DebridProviders.Torbox, items = listOf(direct)),
            CloudLibraryProviderState(DebridProviders.Premiumize, items = listOf(archive, waiting)),
        ),
    )
    private val posterMode = mutableStateOf(false)
    private val selectedKey = mutableStateOf<String?>(null)
    private val provider = mutableStateOf<String?>(null)
    private var played: Pair<String, String?>? = null

    @Test
    @Config(qualifiers = "en-rUS-w390dp-h844dp")
    fun phoneCanToggleAndReachBothEqualNameItemsAndTheirFiles() {
        show(columns = 2)
        capture("phone-list")
        compose.onNodeWithContentDescription("Show as posters")
            .assertHeightIsAtLeast(48.dp).assertHasClickAction().performClick()
        compose.onNodeWithContentDescription("Show as list").assertIsDisplayed()
        compose.onNodeWithTag("library_cloud_provider_filter_chip").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("library_cloud_type_filter_chip").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("cloud_library_refresh_button").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Play Synthetic title").assertIsDisplayed()
        compose.onNodeWithContentDescription("Choose a file for Synthetic title").assertIsDisplayed()
        capture("phone-posters")
        compose.onNodeWithContentDescription("Play Synthetic title").performClick()
        compose.runOnIdle { assertEquals(direct.stableKey to "movie", played) }
        compose.onNodeWithContentDescription("Choose a file for Synthetic title").performClick()
        compose.onNodeWithContentDescription("Play file Episode two.mkv").assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(archive.stableKey to "episode-2", played) }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Show as list").performClick()
        compose.onNodeWithContentDescription("Show as posters").assertIsDisplayed()
        compose.onNodeWithContentDescription("Play Synthetic title").assertHasClickAction()
    }

    @Test
    @Config(qualifiers = "en-rUS-w768dp-h1024dp")
    fun tabletKeepsFilteredCardsIndependentAndNonplayableCardsDisabled() {
        posterMode.value = true
        show(columns = 4)
        compose.onNodeWithContentDescription("Play Synthetic title").assertIsDisplayed()
        compose.onNodeWithContentDescription("Choose a file for Synthetic title").assertIsDisplayed()
        compose.onNodeWithText("Waiting title").assertIsNotEnabled()
        capture("tablet-posters")
        compose.onNodeWithTag("library_cloud_provider_filter_chip").performClick()
        compose.onNodeWithText(DebridProviders.Premiumize.displayName).performClick()
        compose.onNodeWithContentDescription("Play Synthetic title").assertDoesNotExist()
        compose.onNodeWithContentDescription("Choose a file for Synthetic title").assertIsDisplayed()
        compose.onNodeWithText("Waiting title").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Show as list").performClick()
        compose.onNodeWithContentDescription("Show as posters").assertIsDisplayed()
        capture("tablet-filtered-list")
    }

    private fun show(columns: Int) {
        compose.setContent {
            NuvioTheme {
                // LibraryScreen uses opaque black beneath Cloud content when artwork is absent.
                LazyColumn(Modifier.fillMaxSize().background(Color.Black).testTag(FIXTURE_TAG)) {
                    cloudLibraryContent(
                        uiState = uiState,
                        artworkBackgroundActive = false,
                        cloudFiltersGlassEnabled = false,
                        cloudSearchGlassEnabled = false,
                        selectedProviderId = provider.value,
                        selectedType = null,
                        selectedCloudItemKey = selectedKey.value,
                        searchQuery = "",
                        searchVisible = false,
                        onSearchQueryChange = {},
                        onProviderSelected = { provider.value = it },
                        onTypeSelected = {},
                        onItemSelected = { item ->
                            if (item.playableFiles.size == 1) played = item.stableKey to item.playableFiles.single().id
                            else if (item.playableFiles.size > 1) selectedKey.value = item.stableKey
                        },
                        onFileSelected = { item, file -> played = item.stableKey to file.id },
                        onBackToItems = { selectedKey.value = null },
                        onRefresh = {},
                        onConnectCloudClick = null,
                        posterMode = posterMode.value,
                        gridColumns = columns,
                        onToggleViewMode = { posterMode.value = !posterMode.value },
                    )
                }
            }
        }
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "cloud-mode-$name.png").outputStream().use { stream ->
            val image = compose.onNodeWithTag(FIXTURE_TAG).captureToImage().asAndroidBitmap()
            check(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }

    private companion object {
        const val FIXTURE_TAG = "cloud-mode-visual-fixture"
    }
}
