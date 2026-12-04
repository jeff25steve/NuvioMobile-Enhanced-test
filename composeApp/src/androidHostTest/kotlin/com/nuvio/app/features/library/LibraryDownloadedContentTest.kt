package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LibraryDownloadedContentHostTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun summaryShowsOfflineCountUnfinishedCountAndDeviceLocation() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxWidth()) {
                    LibraryDownloadedSummary(
                        completedTitleCount = 3,
                        unfinishedTitleCount = 2,
                    )
                }
            }
        }

        compose.onNodeWithText("Offline library").assertExists()
        compose.onNodeWithText("3").assertExists()
        compose.onNodeWithText("Ready offline").assertExists()
        compose.onNodeWithText("2").assertExists()
        compose.onNodeWithText("Unfinished").assertExists()
        compose.onNodeWithText("This device").assertExists()
    }

    @Test
    fun summaryReflectsAConfiguredCustomDownloadFolder() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxWidth()) {
                    LibraryDownloadedSummary(
                        completedTitleCount = 3,
                        unfinishedTitleCount = 2,
                        customLocationSelected = true,
                    )
                }
            }
        }

        compose.onNodeWithText("Custom folder").assertExists()
        compose.onNodeWithText("This device").assertDoesNotExist()
    }


    @Test
    fun summaryMetricLabelsWrapAtNarrowWidthsAndLargeText() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.6f)) {
                NuvioTheme {
                    Box(Modifier.width(200.dp)) {
                        LibraryDownloadedSummary(
                            completedTitleCount = 3,
                            unfinishedTitleCount = 2,
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Ready offline").assertHeightIsAtLeast(28.dp)
        compose.onNodeWithText("Unfinished").assertHeightIsAtLeast(28.dp)
    }

    @Test
    fun storageUsageCountsCompletedBytesAndPartialTransferBytes() {
        val completed = movieDownload("done", "movie-done", DownloadStatus.Completed)
            .copy(downloadedBytes = 700L, totalBytes = 1_200L)
        val partial = movieDownload("partial", "movie-partial", DownloadStatus.Downloading)
            .copy(downloadedBytes = 450L, totalBytes = 2_000L)

        assertEquals(1_650L, downloadedLibraryStorageBytes(listOf(completed, partial)))
    }

    @Test
    fun failedActiveDownloadExposesAnAccessibleRetryAction() {
        var retried = false
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxWidth()) {
                    ActiveDownloadPosterCard(
                        item = ActiveDownloadCard(
                            title = "Dune",
                            poster = null,
                            isShow = false,
                            contentId = "tt15239678",
                            status = com.nuvio.app.features.downloads.DownloadStatus.Failed,
                            progressFraction = 0f,
                            segmentProgresses = listOf(0f),
                        ),
                        posterPattern = "",
                        onClick = {},
                        onTogglePause = null,
                        onRetry = { retried = true },
                    )
                }
            }
        }

        compose.onNodeWithContentDescription("Retry")
            .assertHasClickAction()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.runOnIdle { assertTrue(retried) }
    }

    @Test
    fun mixedStatusSeriesKeepsPauseAndRetryActionsAvailableTogether() {
        var paused = false
        var retried = false
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxWidth()) {
                    ActiveDownloadPosterCard(
                        item = ActiveDownloadCard(
                            title = "Severance",
                            poster = null,
                            isShow = true,
                            contentId = "show-1",
                            status = DownloadStatus.Downloading,
                            progressFraction = 0.5f,
                            segmentProgresses = listOf(1f, 0.5f, 0f),
                            failedEpisodeCount = 1,
                            completedEpisodeCount = 1,
                            totalEpisodeCount = 3,
                        ),
                        posterPattern = "",
                        onClick = {},
                        onTogglePause = { paused = true },
                        onRetry = { retried = true },
                    )
                }
            }
        }

        compose.onNodeWithContentDescription("Pause")
            .assertHasClickAction()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.onNodeWithContentDescription("Retry")
            .assertHasClickAction()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.runOnIdle {
            assertTrue(paused)
            assertTrue(retried)
        }
    }

    @Test
    fun activeDownloadPauseActionHasAnAccessibleTouchTargetAndWorks() {
        var paused = false
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxWidth()) {
                    ActiveDownloadPosterCard(
                        item = ActiveDownloadCard(
                            title = "Dune",
                            poster = null,
                            isShow = false,
                            contentId = "tt15239678",
                            status = com.nuvio.app.features.downloads.DownloadStatus.Downloading,
                            progressFraction = 0.4f,
                            segmentProgresses = listOf(0.4f),
                        ),
                        posterPattern = "",
                        onClick = {},
                        onTogglePause = { paused = true },
                    )
                }
            }
        }

        compose.onNodeWithContentDescription("Pause")
            .assertHasClickAction()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.runOnIdle { assertTrue(paused) }
    }

    private fun movieDownload(id: String, movie: String, status: DownloadStatus) = DownloadItem(
        id = id,
        contentType = "video",
        parentMetaId = movie,
        parentMetaType = "movie",
        videoId = movie,
        title = movie,
        streamTitle = "stream",
        providerName = "provider",
        sourceUrl = "https://example.invalid/$id",
        fileName = "$id.mp4",
        status = status,
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 2L,
    )
}

