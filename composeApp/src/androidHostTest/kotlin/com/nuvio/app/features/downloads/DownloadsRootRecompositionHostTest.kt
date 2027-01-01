package com.nuvio.app.features.downloads

import android.app.Application
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.ui.test.junit4.createComposeRule
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DownloadsRootRecompositionHostTest {
    @get:Rule
    val compose = createComposeRule()

    private fun item(index: Int, status: DownloadStatus = DownloadStatus.Completed) = DownloadItem(
        id = "download-$index", contentType = "series", parentMetaId = "show", parentMetaType = "series",
        videoId = "show:1:$index", title = "Show", streamTitle = "stream", providerName = "demo",
        seasonNumber = 1, episodeNumber = index, fileName = "$index.mkv",
        status = status, downloadedBytes = 10L, totalBytes = 100L,
        createdAtEpochMs = index.toLong(), updatedAtEpochMs = 1L,
    )

    @Test
    fun activeUpdatesRetainCompletedGroupingAndEqualValueOwnerRowsDoNotRetainOldReferences() {
        var items = List(600) { item(it, if (it < 5) DownloadStatus.Downloading else DownloadStatus.Completed) }
        val state = mutableStateOf(items, referentialEqualityPolicy())
        val owner = mutableStateOf(DownloadsRootOwner(1, "profile-a", "user", 0))
        val speed = mutableStateOf(0L)
        val observations = AtomicInteger()
        val latest = AtomicReference<DownloadsRootPresentation>()
        compose.setContent {
            val result = rememberDownloadsRootPresentation(state.value, owner.value)
            val currentSpeed = speed.value
            SideEffect {
                if (currentSpeed >= 0L) observations.incrementAndGet()
                latest.set(result)
            }
        }
        compose.waitForIdle()
        val initial = latest.get()
        val initialObserved = observations.get()
        repeat(30) { event ->
            val index = event % 5
            val row = items[index].copy(downloadedBytes = event + 100L, updatedAtEpochMs = event + 1000L)
            items = items.toMutableList().also { it[index] = row }
            compose.runOnIdle {
                state.value = items
                speed.value = event + 1000L
            }
            compose.waitForIdle()
            assertSame(initial.downloaded, latest.get().downloaded)
            assertSame(row, latest.get().active[index])
        }
        assertEquals(initialObserved + 30, observations.get())
        // Speed-only frame also cannot rebuild the completed grouping.
        compose.runOnIdle { speed.value = 9999L }
        compose.waitForIdle()
        assertSame(initial.downloaded, latest.get().downloaded)
        assertEquals(initialObserved + 31, observations.get())

        // Equal-value replacement rows may represent a new provider/owner operation.
        val existing = latest.get()
        val equalCopy = items[5].copy()
        items = items.toMutableList().also { it[5] = equalCopy }
        compose.runOnIdle { state.value = items }
        compose.waitForIdle()
        val replacement = latest.get()
        assertNotSame(existing.downloaded, replacement.downloaded)
        assertSame(equalCopy, replacement.downloaded.filterIsInstance<DownloadsRootEntry.Show>().single().episodes.first())

        compose.runOnIdle { owner.value = owner.value.copy(profileId = "profile-b", ownerRevision = 1) }
        compose.waitForIdle()
        assertNotSame(replacement.downloaded, latest.get().downloaded)
        val retired = latest.get()
        val copiedRows = items.map { it.copy() }
        compose.runOnIdle {
            owner.value = owner.value.copy(userId = "other", ownerRevision = 2)
            state.value = copiedRows
        }
        compose.waitForIdle()
        assertNotSame(retired.downloaded, latest.get().downloaded)
        assertSame(copiedRows[5], latest.get().downloaded.filterIsInstance<DownloadsRootEntry.Show>().single().episodes.first())
        compose.runOnIdle { state.value = emptyList() }
        compose.waitForIdle()
        assertTrue(latest.get().downloaded.isEmpty())
        assertTrue(latest.get().active.isEmpty())
    }
}
