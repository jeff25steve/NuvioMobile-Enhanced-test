package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DownloadedLibraryOwnerCacheHostTest {
    @get:Rule val compose = createComposeRule()

    private data class Owner(val index: Int, val id: String, val user: String, val revision: Long)

    @Test fun replacementOwnerRetiresMemoAndEveryDependentRememberEvenForEqualSources() {
        val title = LibraryItem("same","movie","Same title",savedAtEpochMs=1)
        val sections = listOf(LibrarySection("a","A",listOf(title)))
        val original = DownloadItem(
            id="same-download", contentType="video", parentMetaId="same", parentMetaType="movie",
            videoId="same-video", title="Same title", streamTitle="stream", providerName="fixture",
            fileName="same.mkv", status=DownloadStatus.Downloading, downloadedBytes=10L,totalBytes=100L,
            createdAtEpochMs=1L,updatedAtEpochMs=1L,
        )
        val owner = mutableStateOf(Owner(1,"profile-a","account-a",0))
        val rows = mutableStateOf(listOf(original), referentialEqualityPolicy())
        lateinit var cache: DownloadedLibraryProjectionCache
        lateinit var latest: DownloadedLibraryProjection
        compose.setContent {
            val currentOwner = owner.value
            val currentRows = rows.value
            val currentCache = rememberDownloadedLibraryProjectionCache(
                currentOwner.index,currentOwner.id,currentOwner.user,currentOwner.revision,
            )
            // These are the production LibraryScreen's dependent memo keys. A fresh
            // owner can legitimately have the same section/download revision value.
            val revision = remember(currentCache,currentRows) { currentCache.updateDownloads(currentRows) }
            val projectedSections = remember(currentCache,sections,revision) {
                currentCache.sectionsFor(sections,listOf(title),revision) { null }
            }
            val projected = remember(currentCache,projectedSections,currentRows) {
                currentCache.project(projectedSections)
            }
            SideEffect { cache=currentCache;latest=projected }
        }
        compose.waitForIdle()
        var previousCache = cache
        val first = latest.activeEntries.single()
        assertSame(original, first.activeCard.movieDownload)

        val copy = original.copy()
        compose.runOnIdle {
            owner.value = Owner(1,"profile-b","account-a",0)
            rows.value = listOf(copy)
        }
        compose.waitForIdle()
        assertNotSame(previousCache, cache)
        assertSame(copy, latest.activeEntries.single().activeCard.movieDownload)
        assertNotSame(first, latest.activeEntries.single())

        previousCache=cache
        compose.runOnIdle { owner.value = owner.value.copy(revision=1) }
        compose.waitForIdle()
        assertNotSame(previousCache, cache)
        assertSame(copy,latest.activeEntries.single().activeCard.movieDownload)

        previousCache=cache
        compose.runOnIdle { owner.value = owner.value.copy(user="account-b") }
        compose.waitForIdle()
        assertNotSame(previousCache,cache)
        assertSame(copy,latest.activeEntries.single().activeCard.movieDownload)

        previousCache=cache
        val changed=copy.copy(downloadedBytes=50L)
        compose.runOnIdle { rows.value=listOf(changed) }
        compose.waitForIdle()
        assertSame(previousCache,cache)
        assertSame(changed,latest.activeEntries.single().activeCard.movieDownload)
        assertEquals(0.5f,latest.activeEntries.single().activeCard.progressFraction)
    }
}
