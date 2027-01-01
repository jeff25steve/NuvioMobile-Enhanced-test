package com.nuvio.app.features.downloads

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.collectMappedAsState
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DownloadStructuralRecompositionHostTest {
    @get:Rule
    val compose = createComposeRule()

    private fun item(index: Int) = DownloadItem(
        id = "download-$index", contentType = "series", parentMetaId = "show", parentMetaType = "series",
        videoId = "show:1:${index+1}", title = "Show", streamTitle = "stream", providerName = "demo",
        seasonNumber = 1, episodeNumber = index+1, fileName = "$index.mkv",
        localFileUri = if (index >= 5) "file:/$index.mkv" else null,
        status = if (index < 5) DownloadStatus.Downloading else DownloadStatus.Completed,
        createdAtEpochMs = index.toLong(), updatedAtEpochMs = index.toLong(),
    )

    @Composable
    private fun LegacyAvailabilityProbe(flow: StateFlow<DownloadsUiState>, builds: AtomicInteger) {
        val downloads by flow.collectAsStateWithLifecycle()
        remember(downloads) { builds.incrementAndGet() }
    }

    @Composable
    private fun StructuralAvailabilityProbe(
        flow: StateFlow<DownloadsUiState>,
        builds: AtomicInteger,
        recompositions: AtomicInteger,
    ) {
        val revision by flow.collectMappedAsState { it.playbackAvailabilityRevision }
        remember(revision) { builds.incrementAndGet() }
        SideEffect { recompositions.incrementAndGet() }
    }

    @Composable
    private fun ActiveBadgeProbe(flow: StateFlow<DownloadsUiState>, builds: AtomicInteger) {
        val active by flow.collectMappedAsState { it.hasActiveDownloads }
        remember(active) { builds.incrementAndGet() }
    }

    @Test
    fun thirtyObservedProgressFramesDoNotRebuildPlaybackAvailabilityOrActiveBadge() {
        val projection = DownloadStructuralProjection()
        var items: List<DownloadItem> = List(600, ::item)
        fun state(
            force: Boolean = false,
            completedMayHaveChanged: Boolean = true,
            activeMayHaveChanged: Boolean = true,
        ): DownloadsUiState {
            val summary = projection.update(items, force, completedMayHaveChanged, activeMayHaveChanged)
            return DownloadsUiState(items, true, summary.playbackAvailabilityRevision, summary.hasActiveDownloads)
        }
        val flow = MutableStateFlow(state(force = true))
        val legacy = AtomicInteger()
        val structural = AtomicInteger()
        val structuralRecompositions = AtomicInteger()
        val active = AtomicInteger()
        compose.setContent {
            LegacyAvailabilityProbe(flow, legacy)
            StructuralAvailabilityProbe(flow, structural, structuralRecompositions)
            ActiveBadgeProbe(flow, active)
        }
        compose.waitForIdle()
        val initialLegacy = legacy.get()
        val initialStructural = structural.get()
        val initialStructuralRecompositions = structuralRecompositions.get()
        val initialActive = active.get()
        repeat(30) { event ->
            compose.runOnIdle {
                val index = event % 5
                val old = items[index]
                val next = old.copy(downloadedBytes = event + 100L, totalBytes = 10_000, updatedAtEpochMs = event + 1000L)
                items = items.toMutableList().also { it[index] = next }
                flow.value = state(
                    completedMayHaveChanged = couldChangeDownloadPlaybackAvailability(old, next),
                    activeMayHaveChanged = old.isActive != next.isActive,
                )
            }
            compose.waitForIdle()
        }
        assertEquals(initialLegacy + 30, legacy.get(), "Progress consumers still observe every state.")
        assertEquals(initialStructural, structural.get())
        assertEquals(initialStructuralRecompositions, structuralRecompositions.get())
        assertEquals(initialActive, active.get())

        compose.runOnIdle {
            items = items.toMutableList().also {
                it[0] = it[0].copy(status = DownloadStatus.Completed, localFileUri = "file:/0.mkv")
            }
            flow.value = state()
        }
        compose.waitForIdle()
        assertEquals(initialStructural + 1, structural.get())
        assertEquals(initialActive, active.get())

        compose.runOnIdle {
            items = items.map { if (it.isActive) it.copy(status = DownloadStatus.Paused) else it }
            flow.value = state()
        }
        compose.waitForIdle()
        assertEquals(initialStructural + 1, structural.get())
        assertEquals(initialActive + 1, active.get())

        compose.runOnIdle { flow.value = state(force = true) }
        compose.waitForIdle()
        assertEquals(initialStructural + 2, structural.get())
        assertEquals(initialActive + 1, active.get())
    }
}
