package com.nuvio.app.features.downloads

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.details.MetaVideo
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EpisodeDownloadLookupRecompositionHostTest {
    @get:Rule
    val compose = createComposeRule()

    private fun item(title: String, type: String = "series", bytes: Long = 0) = DownloadItem(
        id = "shared-id", contentType = "series", parentMetaId = title, parentMetaType = type,
        videoId = "$title:1:1", title = title, streamTitle = "stream", providerName = "demo",
        seasonNumber = 1, episodeNumber = 1, fileName = "$title.mkv", status = DownloadStatus.Downloading,
        downloadedBytes = bytes, totalBytes = 1000, createdAtEpochMs = 1L, updatedAtEpochMs = 1L,
    )

    @Composable
    private fun LegacyProbe(flow: StateFlow<DownloadsUiState>, recompositions: AtomicInteger) {
        val state by flow.collectAsStateWithLifecycle()
        val count = state.items.size
        SideEffect { if (count >= 0) recompositions.incrementAndGet() }
    }

    @Composable
    private fun TitleProbe(
        flow: StateFlow<DownloadsUiState>,
        title: String,
        type: String,
        recompositions: AtomicInteger,
        latest: AtomicReference<DownloadItem?>,
    ) {
        val lookup = rememberEpisodeDownloadLookupFromState(flow, title, type)
        val item = lookup(MetaVideo("$title:1:1", title, season = 1, episode = 1))
        SideEffect {
            latest.set(item)
            recompositions.incrementAndGet()
        }
    }

    @Test
    fun unrelatedProgressDoesNotRecomposeButCurrentProgressAndTitleChangesAreObserved() {
        val mine = item("current", bytes = 7)
        val other = item("other", bytes = 2)
        val anime = item("current", type = "anime", bytes = 4)
        val flow = MutableStateFlow(DownloadsUiState(listOf(other, anime, mine), true))
        val legacy = AtomicInteger()
        val projected = AtomicInteger()
        val latest = AtomicReference<DownloadItem?>()
        val title = mutableStateOf("current")
        val type = mutableStateOf("series")
        compose.setContent {
            LegacyProbe(flow, legacy)
            TitleProbe(flow, title.value, type.value, projected, latest)
        }
        compose.waitForIdle()
        assertEquals(mine, latest.get())
        val initialLegacy = legacy.get()
        val initialProjection = projected.get()
        repeat(30) { event ->
            compose.runOnIdle {
                flow.value = DownloadsUiState(listOf(other.copy(downloadedBytes = event + 10L), anime, mine), true)
            }
            compose.waitForIdle()
        }
        assertEquals(initialLegacy + 30, legacy.get(), "Every input was actually observed.")
        assertEquals(initialProjection, projected.get(), "Unrelated progress must not invalidate episode badges.")
        val current = mine.copy(downloadedBytes = 40L)
        compose.runOnIdle { flow.value = DownloadsUiState(listOf(other, anime, current), true) }
        compose.waitForIdle()
        assertEquals(current, latest.get())
        assertEquals(initialProjection + 1, projected.get())
        // Same underlying flow, same numeric/row ID, new typed parent.
        compose.runOnIdle { type.value = "anime" }
        compose.waitForIdle()
        assertEquals(anime, latest.get())
        compose.runOnIdle { flow.value = DownloadsUiState(emptyList(), true) }
        compose.waitForIdle()
        assertNull(latest.get())
        compose.runOnIdle {
            title.value = "other"
            type.value = "series"
            flow.value = DownloadsUiState(listOf(other), true)
        }
        compose.waitForIdle()
        assertEquals(other, latest.get())
    }
}
