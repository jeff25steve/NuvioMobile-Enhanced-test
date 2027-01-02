package com.nuvio.app.features.home

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.features.tracking.WatchProgressSource
import com.nuvio.app.features.watchprogress.CachedNextUpItem
import com.nuvio.app.features.watchprogress.ContinueWatchingEnrichmentCache
import com.nuvio.app.features.watchprogress.ContinueWatchingEnrichmentStorage
import kotlinx.coroutines.awaitCancellation
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HomeNextUpSessionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun progressiveSavesRefreshTheProjectionWithoutCancellingPendingWork() {
        val cache = ContinueWatchingEnrichmentCache
        ContinueWatchingEnrichmentStorage.initialize(RuntimeEnvironment.getApplication())
        cache.clearAll(1)
        val active = mutableStateOf(true)
        val profile = mutableStateOf(1)
        val source = mutableStateOf(WatchProgressSource.NUVIO_SYNC)
        val seeds = mutableStateOf(0)
        var started = 0
        var cancelled = 0
        var visible = 0
        compose.setContent {
            CompositionLocalProvider(LocalScreenActive provides active.value) {
                val generation by cache.generation.collectAsState()
                val saved by cache.savedVersion.collectAsState()
                val projection = rememberHomeNextUpProjection(profile.value, source.value, generation, saved)
                SideEffect { visible = projection.snapshots.first.size }
                ScreenActivityEffect(projection.session, seeds.value) { running ->
                    if (!running) return@ScreenActivityEffect
                    started++
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled++
                    }
                }
            }
        }
        compose.waitForIdle()
        val items = mutableListOf<CachedNextUpItem>()
        repeat(12) { index ->
            compose.runOnIdle {
                items += CachedNextUpItem(
                    contentId = "id$index", contentType = "series", name = "Title $index",
                    videoId = "$index:1:2", lastWatched = 1L, sortTimestamp = 1L,
                )
                assertTrue(cache.saveSnapshots(1, source.value, cache.generation.value, items, emptyList()))
            }
            compose.runOnIdle { assertEquals(index + 1, visible) }
        }
        assertEquals(1, started, "starts after 12 distinct persisted replies, cancellations=$cancelled")
        assertEquals(0, cancelled)
        compose.runOnIdle { seeds.value++ }
        compose.runOnIdle { assertEquals(2, started) }
        compose.runOnIdle { cache.invalidate(1, source.value) }
        compose.runOnIdle {
            assertEquals(0, visible)
            assertEquals(3, started)
            active.value = false
        }
        compose.runOnIdle {
            assertEquals(3, cancelled)
            active.value = true
        }
        compose.runOnIdle {
            assertEquals(4, started)
            source.value = WatchProgressSource.SIMKL
        }
        compose.runOnIdle {
            assertEquals(5, started)
            profile.value = 2
        }
        compose.runOnIdle { assertEquals(6, started) }
    }
}
