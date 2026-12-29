package com.nuvio.app.features.details.components

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.player.MiniPlayerController
import com.nuvio.app.navigation.PlayerRoute
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val FIXTURE_TAG = "detail-hero-controls-fixture"
// A local-only missing media asset. This is a control-state host fixture, not a decoder/frame test.
private const val LOCAL_TRAILER = "file:///android_asset/nuvio-detail-hero-controls-fixture-missing.mp4"

private class ControlFixtureState {
    var frameReady by mutableStateOf(false)
    var legacyReady by mutableStateOf(false)
    var routeAllowed by mutableStateOf(true)
    var replayLegacyDecision by mutableStateOf(false)
    var muted by mutableStateOf(true)
    var toggleCount = 0

    fun controlsReady(): Boolean = if (replayLegacyDecision) legacyReady else detailHeroTrailerControlsReady(
        outputReady = frameReady,
        sourcePresent = true,
        playbackAllowed = routeAllowed,
        miniPlayerActive = MiniPlayerController.isActive,
    )

    fun toggle() {
        toggleCount++
        muted = !muted
    }
}

private fun ComposeContentTestRule.assertControlHidden() {
    onNodeWithContentDescription("Mute trailer").assertDoesNotExist()
    onNodeWithContentDescription("Unmute trailer").assertDoesNotExist()
}

private fun ComposeContentTestRule.captureControlState(name: String) {
    if (System.getenv("GITHUB_ACTIONS") != "true") return
    val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
    val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
    check(dir.mkdirs() || dir.isDirectory)
    File(dir, "detail-hero-controls-$name.png").outputStream().use { stream ->
        val image = onNodeWithTag(FIXTURE_TAG).captureToImage().asAndroidBitmap()
        try {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
        } finally {
            image.recycle()
        }
    }
}

/** Exercise actual phone/tablet renderers with deterministic readiness inputs.
 * Android first-frame/session tests independently qualify the event producer.
 */
private fun ComposeContentTestRule.verifyControlStates(state: ControlFixtureState, form: String) {
    assertControlHidden()
    captureControlState("$form-01-awaiting-output")
    runOnIdle { state.frameReady = true; state.legacyReady = true }
    onNodeWithContentDescription("Unmute trailer").assertIsDisplayed().assertHasClickAction()
    captureControlState("$form-02-live-before-loss")
    onNodeWithContentDescription("Unmute trailer").performClick()
    onNodeWithContentDescription("Mute trailer").assertIsDisplayed().assertHasClickAction()
    runOnIdle { assertEquals(1, state.toggleCount) }
    captureControlState("$form-03-unmuted")

    // Keep the legacy once-ready value true deliberately: a stale one-time callback must
    // not keep the existing control visible on actual output loss.
    runOnIdle { state.frameReady = false; state.replayLegacyDecision = true }
    onNodeWithContentDescription("Mute trailer").assertIsDisplayed()
    // Actual production renderer with the legacy once-ready decision replayed;
    // not a screenshot captured from the previous source revision.
    captureControlState("$form-04a-output-lost-legacy-decision-replay")
    runOnIdle { state.replayLegacyDecision = false }
    assertControlHidden()
    captureControlState("$form-04b-output-lost-current-decision")
    runOnIdle { state.frameReady = true }
    onNodeWithContentDescription("Mute trailer").assertIsDisplayed()
    runOnIdle { state.routeAllowed = false }
    assertControlHidden()
    captureControlState("$form-05-route-ineligible")
    runOnIdle { state.routeAllowed = true }
    onNodeWithContentDescription("Mute trailer").assertIsDisplayed()

    // Real MiniPlayerController transitions, not a duplicate test-only visibility predicate.
    try {
        runOnIdle {
            MiniPlayerController.commit(null, PlayerRoute(841001L, "Fixture"))
            assertTrue(MiniPlayerController.requestMinimize())
            assertTrue(MiniPlayerController.isActive)
        }
        assertControlHidden()
        captureControlState("$form-06-mini-active")
    } finally {
        runOnIdle {
            MiniPlayerController.close()
            MiniPlayerController.commit(null, null)
            state.frameReady = false
        }
    }
    assertControlHidden()
    runOnIdle { assertEquals(1, state.toggleCount) }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneDetailHeroControlVisualTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun currentOutputAndRouteControlTheActualPhoneHeroMuteAction() {
        val state = ControlFixtureState()
        val meta = MetaDetails("tt841001", "movie", "Example film")
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag(FIXTURE_TAG)) {
                    DetailHero(
                        meta = meta,
                        heroTrailerSourceUrl = LOCAL_TRAILER,
                        heroTrailerReady = state.legacyReady,
                        heroTrailerControlsReady = state.controlsReady(),
                        heroTrailerMuted = state.muted,
                        // The viewport control fixture provides readiness inputs, never starts media playback.
                        heroTrailerPlayWhenReady = { false },
                        onHeroTrailerMuteToggle = state::toggle,
                    )
                }
            }
        }
        compose.verifyControlStates(state, "phone")
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w1024dp-h768dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabletDetailHeroControlVisualTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun currentOutputAndRouteControlTheActualTabletHeroMuteAction() {
        val state = ControlFixtureState()
        val meta = MetaDetails("tt841002", "movie", "Example film")
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag(FIXTURE_TAG)) {
                    TabletDetailHero(
                        meta = meta,
                        showOverview = true,
                        showOverallRatings = true,
                        isMdbListActive = false,
                        horizontalPadding = 24.dp,
                        viewportHeight = 600.dp,
                        heroTrailerSourceUrl = LOCAL_TRAILER,
                        heroTrailerReady = state.legacyReady,
                        heroTrailerControlsReady = state.controlsReady(),
                        heroTrailerMuted = state.muted,
                        onHeroTrailerMuteToggle = state::toggle,
                        onHeightChanged = {},
                        actions = null,
                    )
                }
            }
        }
        compose.verifyControlStates(state, "tablet")
    }
}
