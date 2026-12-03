package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LibraryDownloadedContentTest {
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
        compose.onNodeWithText("3 ready offline · 2 with unfinished downloads").assertExists()
        compose.onNodeWithText("This device").assertExists()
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
}

