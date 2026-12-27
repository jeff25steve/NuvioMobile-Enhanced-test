package com.nuvio.app.features.settings

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.player.NightMode
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsStorage
import com.nuvio.app.features.player.androidNightMode
import com.nuvio.app.features.profiles.ProfileRepository
import java.io.File
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AndroidNightModeSettingsTest {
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
    fun legacyMediumMigratesAndSelectionRemainsProfileLocalAcrossReloadAndQuickToggle() {
        val prefs = RuntimeEnvironment.getApplication()
            .getSharedPreferences("nuvio_player_settings", Context.MODE_PRIVATE)
        val profile = ProfileRepository.activeProfileId
        val otherKey = ProfileScopedKey.of("android_night_mode_strength", profile + 1_000_000)
        prefs.edit()
            .putBoolean(ProfileScopedKey.of("night_mode_enabled", profile), true)
            .putString(otherKey, NightMode.LIGHT.name)
            .commit()
        PlayerSettingsRepository.ensureLoaded()
        assertEquals(NightMode.MEDIUM, PlayerSettingsRepository.uiState.value.androidNightMode)
        compose.setContent {
            val settings by PlayerSettingsRepository.uiState.collectAsState()
            NuvioTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    PlaybackAudioSettings(isTablet = false, settings = settings)
                }
            }
        }
        compose.onNodeWithText("Night Mode Strength").performScrollTo()
        captureHostedVisualEvidence("medium")
        openStrengthDialog()
        for (choice in listOf("Off", "Light", "Medium", "Strong")) {
            compose.onNode(hasText(choice) and hasAnyAncestor(isDialog())).assertExists()
        }
        captureHostedVisualEvidence("choices", dialog = true)
        compose.onNode(hasText("Strong") and hasAnyAncestor(isDialog())).assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertEquals(NightMode.STRONG, PlayerSettingsRepository.uiState.value.androidNightMode)
            assertEquals("STRONG", PlayerSettingsStorage.loadAndroidNightModeStrength())
            assertEquals(true, PlayerSettingsStorage.loadNightModeEnabled())
            assertEquals("LIGHT", prefs.getString(otherKey, null))
        }
        captureHostedVisualEvidence("strong")
        openStrengthDialog()
        compose.onNode(hasText("Off") and hasAnyAncestor(isDialog())).assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertEquals(NightMode.OFF, PlayerSettingsRepository.uiState.value.androidNightMode)
            assertEquals("STRONG", PlayerSettingsStorage.loadAndroidNightModeStrength())
        }
        captureHostedVisualEvidence("off")
        compose.runOnIdle {
            PlayerSettingsRepository.onProfileChanged()
            assertEquals(NightMode.OFF, PlayerSettingsRepository.uiState.value.androidNightMode)
            PlayerSettingsRepository.setNightModeEnabled(true)
            assertEquals(NightMode.STRONG, PlayerSettingsRepository.uiState.value.androidNightMode)
            PlayerSettingsRepository.setNightModeButtonEnabled(false)
            assertEquals(NightMode.OFF, PlayerSettingsRepository.uiState.value.androidNightMode)
            PlayerSettingsRepository.setNightModeButtonEnabled(true)
            assertEquals(NightMode.STRONG, PlayerSettingsRepository.uiState.value.androidNightMode)
        }
    }

    private fun openStrengthDialog() {
        compose.onNodeWithText("Night Mode Strength")
            .performScrollTo()
            .assertIsEnabled()
            .assertHasClickAction()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(isDialog()).assertExists()
    }

    private fun captureHostedVisualEvidence(state: String, dialog: Boolean = false) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "night-mode-$state.png").outputStream().use { stream ->
            val node = if (dialog) compose.onNode(isDialog()) else compose.onRoot()
            check(node.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }
}
