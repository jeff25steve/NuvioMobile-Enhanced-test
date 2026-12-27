package com.nuvio.app.features.settings

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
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
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsSwitchAccessibilityTest {
    @get:Rule val compose = createComposeRule()

    @BeforeTest
    fun initializeTheme() {
        ThemeSettingsStorage.initialize(RuntimeEnvironment.getApplication())
        ThemeSettingsRepository.clearLocalState()
        ThemeSettingsRepository.ensureLoaded()
    }

    @AfterTest
    fun cleanupTheme() {
        ThemeSettingsRepository.clearLocalState()
    }

    @Test
    fun wholeRowIsOneLabeledToggleAndDisabledRowCannotChange() {
        val checked = mutableStateOf(false)
        var changes = 0
        var disabledChanges = 0
        val title = "Allow mobile data"
        val description = "Download when Wi-Fi is unavailable"
        val disabledTitle = "Unavailable setting"
        compose.setContent {
            NuvioTheme {
                Column {
                    SettingsSwitchRow(
                        title = title,
                        description = description,
                        checked = checked.value,
                        isTablet = false,
                        onCheckedChange = { next ->
                            changes++
                            checked.value = next
                        },
                    )
                    SettingsSwitchRow(
                        title = disabledTitle,
                        checked = true,
                        enabled = false,
                        isTablet = false,
                        onCheckedChange = { disabledChanges++ },
                    )
                }
            }
        }
        val switchRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)
        val toggleState = SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState)
        val active = compose.onNodeWithText(title)
        active.assert(switchRole).assert(hasText(description)).assertIsOff().assertHeightIsAtLeast(48.dp)
        compose.onAllNodes(hasClickAction() and isEnabled(), useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodes(toggleState, useUnmergedTree = true).assertCountEquals(2)
        captureHostedVisualEvidence("off")

        // The label action and a touch in the visible switch region each toggle exactly once.
        active.performClick()
        active.assertIsOn()
        compose.runOnIdle { assertEquals(1, changes) }
        active.performTouchInput { click(Offset(width * 0.9f, height * 0.5f)) }
        active.assertIsOff()
        compose.runOnIdle { assertEquals(2, changes) }

        val disabled = compose.onNodeWithText(disabledTitle)
        disabled.assert(switchRole).assertIsOn().assertIsNotEnabled()
        disabled.performTouchInput { click(center) }
        disabled.assertIsOn()
        compose.runOnIdle { assertEquals(0, disabledChanges) }
        captureHostedVisualEvidence("disabled")
    }

    private fun captureHostedVisualEvidence(state: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "settings-switch-accessibility-$state.png").outputStream().use { stream ->
            check(compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }
}
