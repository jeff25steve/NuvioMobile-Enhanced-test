package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.servers.ServerConnection
import com.nuvio.app.features.servers.ServerLibrary
import com.nuvio.app.features.servers.ServerLibraryRef
import com.nuvio.app.features.servers.ServerMediaKind
import com.nuvio.app.features.servers.ServerFailure
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LibraryServerContentHostTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun successfulEmptyServerLibraryRendersItsOwnEmptyState() {
        val connection = ServerConnection(
            id = "preview-server",
            providerId = "jellyfin",
            name = "Living room",
            address = "https://preview.invalid",
            remoteServerId = "preview",
            remoteUserId = "preview-user",
            userName = "Preview",
            credentialRef = "preview-only",
        )
        val ref = ServerLibraryRef(
            connection = connection,
            library = ServerLibrary(
                id = "movies",
                name = "Movies",
                kind = ServerMediaKind.MOVIE,
            ),
        )
        val shelf = LibraryServerShelf(
            ref = ref,
            section = HomeCatalogSection(
                key = "preview-empty-movies",
                title = ref.title,
                subtitle = "Jellyfin",
                addonName = "Jellyfin",
                target = ref.target,
                items = emptyList(),
            ),
        )

        compose.setContent {
            NuvioTheme {
                LazyColumn(Modifier.fillMaxSize()) {
                    serverLibraryContent(
                        shelves = listOf(shelf),
                        watchedKeys = emptySet(),
                        fullyWatchedSeriesKeys = emptySet(),
                        onCatalogClick = null,
                        onPosterClick = null,
                        onPosterLongClick = null,
                        onRetry = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Living room · Movies is empty").assertIsDisplayed()
        compose.onNodeWithText("This connected library has no media available right now.").assertIsDisplayed()
    }
    @Test
    fun failedShelfRetryTargetsItsLibraryAndKeepsHealthyShelfVisible() {
        val healthyRef = serverLibraryRef(
            connectionId = "living-room",
            connectionName = "Living room",
            libraryId = "movies",
            libraryName = "Movies",
            kind = ServerMediaKind.MOVIE,
        )
        val failedRef = serverLibraryRef(
            connectionId = "bedroom",
            connectionName = "Bedroom",
            libraryId = "shows",
            libraryName = "TV Shows",
            kind = ServerMediaKind.SERIES,
        )
        val healthyShelf = LibraryServerShelf(
            ref = healthyRef,
            section = HomeCatalogSection(
                key = "healthy-movies",
                title = healthyRef.title,
                subtitle = "Jellyfin",
                addonName = "Jellyfin",
                target = healthyRef.target,
                items = emptyList(),
            ),
        )
        var retriedRef: ServerLibraryRef? = null

        compose.setContent {
            NuvioTheme {
                LazyColumn(Modifier.fillMaxSize()) {
                    serverLibraryContent(
                        shelves = listOf(
                            healthyShelf,
                            LibraryServerShelf(ref = failedRef, failure = ServerFailure.UNREACHABLE),
                        ),
                        watchedKeys = emptySet(),
                        fullyWatchedSeriesKeys = emptySet(),
                        onCatalogClick = null,
                        onPosterClick = null,
                        onPosterLongClick = null,
                        onRetry = { retriedRef = it },
                    )
                }
            }
        }

        compose.onNodeWithText("Living room · Movies is empty").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle { assertEquals(failedRef, retriedRef) }
        compose.onNodeWithText("Living room · Movies is empty").assertIsDisplayed()
    }


    @Test
    fun retryingShelfShowsLoadingInsteadOfAnotherRetryAction() {
        val healthyRef = serverLibraryRef(
            connectionId = "living-room",
            connectionName = "Living room",
            libraryId = "movies",
            libraryName = "Movies",
            kind = ServerMediaKind.MOVIE,
        )
        val retryingRef = serverLibraryRef(
            connectionId = "bedroom",
            connectionName = "Bedroom",
            libraryId = "shows",
            libraryName = "TV Shows",
            kind = ServerMediaKind.SERIES,
        )
        val healthyShelf = LibraryServerShelf(
            ref = healthyRef,
            section = HomeCatalogSection(
                key = "healthy-movies",
                title = healthyRef.title,
                subtitle = "Jellyfin",
                addonName = "Jellyfin",
                target = healthyRef.target,
                items = emptyList(),
            ),
        )

        compose.setContent {
            NuvioTheme {
                LazyColumn(Modifier.fillMaxSize()) {
                    serverLibraryContent(
                        shelves = listOf(healthyShelf, LibraryServerShelf(ref = retryingRef, isLoading = true)),
                        watchedKeys = emptySet(),
                        fullyWatchedSeriesKeys = emptySet(),
                        onCatalogClick = null,
                        onPosterClick = null,
                        onPosterLongClick = null,
                        onRetry = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Living room · Movies is empty").assertIsDisplayed()
        compose.onNodeWithText("Bedroom · TV Shows").assertIsDisplayed()
        compose.onAllNodesWithText("Retry").assertCountEquals(0)
    }

    private fun serverLibraryRef(
        connectionId: String,
        connectionName: String,
        libraryId: String,
        libraryName: String,
        kind: ServerMediaKind,
    ) = ServerLibraryRef(
        connection = ServerConnection(
            id = connectionId,
            providerId = "jellyfin",
            name = connectionName,
            address = "https://preview.invalid",
            remoteServerId = "preview",
            remoteUserId = "preview-user",
            userName = "Preview",
            credentialRef = "preview-only-$connectionId",
        ),
        library = ServerLibrary(id = libraryId, name = libraryName, kind = kind),
    )

}
