package com.nuvio.app.features.player

import android.app.Application
import android.content.Context
import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.disposeRouteResources
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watchprogress.ResumePromptRepository
import com.nuvio.app.features.watchprogress.ResumePromptStorage
import com.nuvio.app.navigation.PlayerRoute
import com.nuvio.app.navigation.RouteDisposalRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MiniPlayerRouteLifecycleTest {
    private val profile get() = ProfileRepository.activeProfileId
    private val prefs get() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("nuvio_resume_prompt", Context.MODE_PRIVATE)

    @Before
    fun initialize() {
        MiniPlayerController.close()
        MiniPlayerController.commit(null, null)
        PlayerLaunchStore.clear()
        ResumePromptRepository.clearMarkerOwners()
        prefs.edit().clear().commit()
        ResumePromptStorage.initialize(RuntimeEnvironment.getApplication())
    }

    @After
    fun cleanup() {
        MiniPlayerController.close()
        MiniPlayerController.commit(null, null)
        PlayerLaunchStore.clear()
        ResumePromptRepository.clearMarkerOwners()
        prefs.edit().clear().commit()
    }

    @Test
    fun poppedPlaceholderKeepsLaunchAndMarkerUntilMiniPlayerCloses() {
        val route = launch("episode-1")
        val registry = RouteDisposalRegistry<PlayerRoute>(::disposeRouteResources)
        registry.register(route, route)
        MiniPlayerController.commit(route, route)
        MiniPlayerController.onPlaceholderEntered(route)
        assertTrue(MiniPlayerController.requestMinimize())
        MiniPlayerController.commit(null, route)
        MiniPlayerController.onPlaceholderDisposed(route)
        registry.dispose(route)

        assertEquals(route, MiniPlayerController.hostedRoute(null, true))
        assertNotNull(PlayerLaunchStore.get(route.launchId))
        assertEquals("episode-1", markerVideo())
        // A settings/profile-ready effect must not consume a marker from live mini playback.
        assertNull(runBlocking { ResumePromptRepository.consumeResumePrompt() })
        assertEquals("episode-1", markerVideo())

        MiniPlayerController.close()
        MiniPlayerController.commit(null, null)
        assertNull(PlayerLaunchStore.get(route.launchId))
        assertFalse(prefs.getBoolean(ProfileScopedKey.of("was_in_player", profile), false))
    }

    @Test
    fun expandedMiniPlayerRemainsOwnedUntilItsNextPop() {
        val route = launch("episode-1")
        MiniPlayerController.commit(route, route)
        assertTrue(MiniPlayerController.requestMinimize())
        MiniPlayerController.commit(null, route)
        disposeRouteResources(route)
        MiniPlayerController.commit(route, route)
        assertNotNull(PlayerLaunchStore.get(route.launchId))
        assertEquals("episode-1", markerVideo())

        MiniPlayerController.commit(null, null)
        disposeRouteResources(route)
        assertNull(PlayerLaunchStore.get(route.launchId))
        assertNull(markerVideo())
    }

    @Test
    fun delayedOldRouteDisposalDoesNotClearNewerLaunchMarker() {
        val old = launch("old-episode")
        val newer = launch("new-episode")
        disposeRouteResources(old)
        assertEquals("new-episode", markerVideo())
        disposeRouteResources(newer)
        assertNull(markerVideo())
    }

    @Test
    fun replacingPoppedMiniPlayerReleasesOnlyOldResources() {
        val old = launch("old-episode")
        MiniPlayerController.commit(old, old)
        assertTrue(MiniPlayerController.requestMinimize())
        MiniPlayerController.commit(null, old)
        disposeRouteResources(old)
        val newer = launch("new-episode")
        MiniPlayerController.commit(newer, newer)
        assertNull(PlayerLaunchStore.get(old.launchId))
        assertNotNull(PlayerLaunchStore.get(newer.launchId))
        assertEquals("new-episode", markerVideo())
    }

    @Test
    fun accountCleanupDoesNotRecycleLaunchIdsForLateDisposal() {
        val old = launch("old-episode")
        PlayerLaunchStore.clear()
        ResumePromptRepository.clearMarkerOwners()
        val newer = launch("new-episode")
        assertTrue(newer.launchId > old.launchId)
        disposeRouteResources(old)
        assertNotNull(PlayerLaunchStore.get(newer.launchId))
        assertEquals("new-episode", markerVideo())
    }

    private fun launch(video: String): PlayerRoute {
        val id = PlayerLaunchStore.put(PlayerLaunch(
            profileId = profile, title = video, sourceUrl = "https://example.com/video",
            streamTitle = "Source", providerName = "Test",
            videoId = video, parentMetaId = "series", parentMetaType = "series",
        ))
        ResumePromptRepository.markPlayerEntered(video, "series", 1, 1, profile, id)
        return PlayerRoute(id)
    }

    private fun markerVideo(): String? =
        prefs.getString(ProfileScopedKey.of("last_player_video_id", profile), null)
}
