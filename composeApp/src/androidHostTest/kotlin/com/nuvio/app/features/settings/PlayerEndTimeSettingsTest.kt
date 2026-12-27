package com.nuvio.app.features.settings

import android.app.Application
import android.graphics.Bitmap
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.player.PlayerEndTimeLabel
import com.nuvio.app.features.player.PlayerLayoutMetrics
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsStorage
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerEndTimeSettingsTest {
    @get:Rule val compose = createComposeRule()

    @BeforeTest
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_player_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("nuvio_subtitle_device_preferences", Context.MODE_PRIVATE).edit().clear().commit()
        PlayerSettingsStorage.initialize(context)
        PlayerSettingsRepository.clearLocalState()
        ThemeSettingsStorage.initialize(context)
        ThemeSettingsRepository.clearLocalState()
        ThemeSettingsRepository.ensureLoaded()
    }

    @AfterTest
    fun cleanup() {
        PlayerSettingsRepository.clearLocalState()
        ThemeSettingsRepository.clearLocalState()
    }

    @Test
    fun endTimeSwitchDefaultsOnAndPersistsAcrossReload() {
        assertNull(PlayerSettingsStorage.loadShowEndTime())
        PlayerSettingsRepository.ensureLoaded()
        assertTrue(PlayerSettingsRepository.uiState.value.showEndTime)
        compose.setContent {
            val settings by PlayerSettingsRepository.uiState.collectAsState()
            NuvioTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    PlaybackInterfaceSettings(isTablet = false, settings = settings)
                }
            }
        }
        compose.onNodeWithText("Show End Time").performScrollTo()
        captureHostedVisualEvidence("enabled")
        compose.onNodeWithText("Show End Time").performClick()
        compose.runOnIdle {
            assertFalse(PlayerSettingsRepository.uiState.value.showEndTime)
            assertEquals(false, PlayerSettingsStorage.loadShowEndTime())
            PlayerSettingsRepository.onProfileChanged()
            assertFalse(PlayerSettingsRepository.uiState.value.showEndTime)
        }
        captureHostedVisualEvidence("disabled")
        compose.onNodeWithText("Show End Time").performScrollTo().performClick()
        compose.runOnIdle {
            assertTrue(PlayerSettingsRepository.uiState.value.showEndTime)
            assertEquals(true, PlayerSettingsStorage.loadShowEndTime())
        }
    }

    /**
     * Save real Compose fixture screenshots in the existing host-test diagnostics.
     * This is visual evidence for the settings switch, not a physical-device screenshot.
     */
    private fun captureHostedVisualEvidence(state: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "player-end-time-$state.png").outputStream().use { stream ->
            val screenshot = compose.onRoot().captureToImage().asAndroidBitmap()
            check(screenshot.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }

    @Test
    fun endTimeLabelIsAbsentWhenDisabledAndReturnsWhenEnabled() {
        val visible = mutableStateOf(false)
        compose.setContent {
            NuvioTheme {
                PlayerEndTimeLabel(
                    positionMs = 0L,
                    durationMs = 120_000L,
                    playbackSpeed = 1f,
                    isPlaying = true,
                    metrics = PlayerLayoutMetrics.fromWidth(411.dp),
                    showEndTime = visible.value,
                )
            }
        }
        compose.onNodeWithText("Ends at", substring = true).assertDoesNotExist()
        compose.runOnIdle { visible.value = true }
        compose.onNodeWithText("Ends at", substring = true).assertIsDisplayed()
        compose.runOnIdle { visible.value = false }
        compose.onNodeWithText("Ends at", substring = true).assertDoesNotExist()
    }
}
