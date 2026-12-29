package com.nuvio.app.features.home.components

import android.app.Application
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

/** Real Compose request identity; no resolver, network, player or fake frame. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HomeHeroTrailerSessionCompositionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun sameTypedMediaAndSettingsReplaceRequestAcrossOwnerAvailability() {
        val observedEpoch = mutableStateOf<Long?>(10L)
        var synchronousEpoch: Long? = 10L
        lateinit var current: HomeHeroTrailerRequest
        var retired = 0
        compose.setContent {
            val request = rememberHomeHeroTrailerRequest(
                enabled = true, type = "movie", id = "tt1", startDelaySeconds = 5,
                ownerEpoch = observedEpoch.value,
                isOwnerCurrent = { it != null && it == synchronousEpoch },
            )
            SideEffect { current = request }
        }
        lateinit var old: HomeHeroTrailerRequest
        compose.runOnIdle {
            old = current
            assertTrue(old.begin { retired++ })
            synchronousEpoch = null
            // Synchronous owner check fails before Compose observes its new epoch.
            assertFalse(old.canPublish(old))
            observedEpoch.value = null
        }
        lateinit var unknown: HomeHeroTrailerRequest
        compose.runOnIdle {
            unknown = current
            assertNotSame(old, unknown)
            assertFalse(unknown.begin { error("Unavailable owner must not resolve") })
            assertEquals(1, retired)
            synchronousEpoch = 11L
            observedEpoch.value = 11L
        }
        compose.runOnIdle {
            assertNotSame(old, current)
            assertNotSame(unknown, current)
            assertFalse(old.canPublish(current))
            assertTrue(current.begin {})
            assertTrue(current.canPublish(current))
            assertEquals(1, retired)
        }
    }
    @Test
    fun directOwnerChangeCannotReuseResolvedPresentationEvenWhenSourceUrlsMatch() {
        val epoch = mutableStateOf<Long?>(10L)
        var synchronousEpoch: Long? = 10L
        val source = TrailerPlaybackSource("https://example.test/same", "https://example.test/audio")
        lateinit var request: HomeHeroTrailerRequest
        lateinit var presentation: HomeHeroTrailerPresentation
        compose.setContent {
            val current = rememberHomeHeroTrailerRequest(
                enabled = true, type = "movie", id = "tt1", startDelaySeconds = 5,
                ownerEpoch = epoch.value, isOwnerCurrent = { it != null && it == synchronousEpoch },
            )
            // Same request-owned presentation identity as the actual Home block;
            // this fixture intentionally resolves no media or network.
            val resolved = remember(current) { HomeHeroTrailerPresentation(source) }
            SideEffect { request = current; presentation = resolved }
        }
        lateinit var oldRequest: HomeHeroTrailerRequest
        lateinit var oldPresentation: HomeHeroTrailerPresentation
        val oldMount = HomeHeroTrailerMount()
        compose.runOnIdle {
            oldRequest = request
            oldPresentation = presentation
            assertTrue(oldRequest.begin {})
            oldRequest.complete()
            oldPresentation.attach(oldMount)
            assertTrue(oldPresentation.publishReady(oldPresentation, oldMount, true))
            synchronousEpoch = 11L
            assertFalse(oldRequest.canPublish(oldRequest))
            epoch.value = 11L
        }
        compose.runOnIdle {
            assertNotSame(oldRequest, request)
            assertNotSame(oldPresentation, presentation)
            assertEquals(source, presentation.source)
            assertFalse(presentation.outputReady)
            assertFalse(oldRequest.canPublish(request))
            assertFalse(oldPresentation.publishReady(presentation, oldMount, true))
            assertTrue(request.begin {})
            assertTrue(request.canPublish(request))
        }
    }

}
