package com.nuvio.app.features.details.components

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.downloads.BatchDownloadPlan
import com.nuvio.app.features.downloads.BatchDialogStep
import com.nuvio.app.features.downloads.EpisodePlanStatus
import com.nuvio.app.features.downloads.PlannedEpisodeItem
import com.nuvio.app.features.downloads.PlannedSeasonEpisodes
import com.nuvio.app.features.downloads.buildBatchQueuePreflight
import com.nuvio.app.features.streams.StreamItem
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h720dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BatchQueuePreflightSummaryTest {
    @get:Rule val compose = createComposeRule()

    private fun plan(vararg sizes: Long?): BatchDownloadPlan {
        val source = StreamItem(addonName = "Fixture", addonId = "fixture")
        val episodes = sizes.mapIndexed { index, size ->
            PlannedEpisodeItem(
                MetaVideo("fixture:${index + 1}", "Episode ${index + 1}", season = 1, episode = index + 1),
                EpisodePlanStatus.Ready,
                streamCandidate = source,
                sizeBytes = size,
            )
        }
        return BatchDownloadPlan(
            MetaDetails("fixture-show", "series", "Fixture show"),
            seasonsToSource = listOf(1),
            selectedEpisodeKeys = episodes.indices.map { "1_${it + 1}" }.toSet(),
            seasonPlans = mapOf(1 to PlannedSeasonEpisodes(1, episodes)),
        )
    }

    @Test
    fun finalSummaryUpdatesDeclaredAndUnavailableSizesWithoutGuessingAtLargeText() {
        val current = mutableStateOf(plan(1L, 2L, null))
        compose.setContent {
            MaterialTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    Box(Modifier.width(272.dp).testTag("batch-preflight")) {
                        BatchQueuePreflightSummary(buildBatchQueuePreflight(current.value))
                    }
                }
            }
        }
        compose.onNodeWithText("3 items selected to queue").assertIsDisplayed()
        compose.onNodeWithText("Known source-declared size: 3 B").assertIsDisplayed()
        compose.onNodeWithText("Size unavailable for 1 item").assertIsDisplayed()
        capture("partial")
        compose.runOnIdle { current.value = plan(null, 0L) }
        compose.onNodeWithText("2 items selected to queue").assertIsDisplayed()
        compose.onNodeWithText("Size unavailable for 2 items").assertIsDisplayed()
        compose.onNodeWithText("Known source-declared size:", substring = true).assertDoesNotExist()
        capture("unknown")
        compose.runOnIdle { current.value = plan(4L) }
        compose.onNodeWithText("1 item selected to queue").assertIsDisplayed()
        compose.onNodeWithText("Known source-declared size: 4 B").assertIsDisplayed()
        compose.onNodeWithText("Size unavailable", substring = true).assertDoesNotExist()
        compose.runOnIdle { current.value = plan(Long.MAX_VALUE, 1L, null) }
        compose.onNodeWithText("Declared sizes exceed the supported total").assertIsDisplayed()
        compose.onNodeWithText("Size unavailable for 1 item").assertIsDisplayed()
        compose.runOnIdle { current.value = plan() }
        compose.onNodeWithText("items selected to queue", substring = true).assertDoesNotExist()
    }

    @Test
    fun actualFinalDialogShowsCurrentPreviewAndConfirmsExactlyTheRenderedPlanAtLargeText() {
        val initial = plan(1L, null).copy(step = BatchDialogStep.SourceSelection(0))
        val current = mutableStateOf(initial)
        val confirmed = mutableListOf<BatchDownloadPlan>()
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    BatchDownloadDialog(
                        plan = current.value,
                        onDismissRequest = {},
                        onConfirm = { confirmed += it },
                    )
                }
            }
        }
        compose.onNodeWithText("2 items selected to queue").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Known source-declared size: 1 B").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Size unavailable for 1 item").performScrollTo().assertIsDisplayed()
        val queue = compose.onNodeWithText("Queue download")
        queue.performScrollTo().assertIsDisplayed().assertHasClickAction().assertIsEnabled()
        capture("final-dialog-partial", compose.onNode(isDialog(), useUnmergedTree = true))
        queue.performClick()
        compose.runOnIdle {
            assertEquals(1, confirmed.size)
            assertSame(initial, confirmed.single())
            // The same open plan receives revised source sizes. The callback
            // must confirm the new immutable render, not the old preview.
            current.value = initial.copy(seasonPlans = plan(4L, 5L).seasonPlans)
        }
        compose.onNodeWithText("Known source-declared size: 9 B").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Size unavailable", substring = true).assertDoesNotExist()
        queue.performScrollTo().assertIsDisplayed().assertHasClickAction().assertIsEnabled()
        capture("final-dialog-updated", compose.onNode(isDialog(), useUnmergedTree = true))
        queue.performClick()
        compose.runOnIdle {
            assertEquals(2, confirmed.size)
            assertSame(current.value, confirmed.last())
        }
    }

    private fun capture(name: String, node: SemanticsNodeInteraction = compose.onNodeWithTag("batch-preflight")) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val bitmap = node.captureToImage().asAndroidBitmap()
        try {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            File(dir, "batch-queue-preflight-$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }
    }
}
