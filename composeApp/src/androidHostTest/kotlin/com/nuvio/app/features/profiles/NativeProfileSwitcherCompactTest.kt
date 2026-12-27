package com.nuvio.app.features.profiles

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.features.settings.ThemeSettingsStorage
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
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w640dp-h320dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeProfileSwitcherCompactTest {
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
    fun compactBodyScrollsBothAxesAndKeepsPinActionsReachable() {
        val profiles = List(MAX_PROFILES) { index ->
            NuvioProfile(
                id = "fixture-$index",
                profileIndex = index + 1,
                name = "Profile ${index + 1}",
                pinEnabled = index == MAX_PROFILES - 1,
            )
        }
        val selected = mutableStateOf<NuvioProfile?>(null)
        val verified = mutableStateOf<NuvioProfile?>(null)
        var cancelled = 0
        var attempted = 0
        compose.setContent {
            NuvioTheme {
                val tokens = MaterialTheme.nuvio
                Box(
                    Modifier.fillMaxSize().background(tokens.colors.background),
                    contentAlignment = Alignment.Center,
                ) {
                    // Reproduce the actual popup's sheet surface and padding while keeping
                    // the same constrained body, without repositories or window positioning.
                    Box(
                        Modifier.background(tokens.colors.surfaceSheet, tokens.shapes.sheet)
                            .padding(tokens.spacing.sheetPadding)
                            .size(260.dp, 220.dp)
                            .clipToBounds(),
                    ) {
                        NativeProfileSwitcherPopupContent(
                            profiles = profiles,
                            avatars = emptyList(),
                            activeProfileIndex = 1,
                            pinProfile = selected.value,
                            onProfileClick = { selected.value = it },
                            onAddProfileRequested = { error("Full profile row must not offer add") },
                            onPinVerified = {
                                verified.value = it
                                selected.value = null
                            },
                            onPinCancelled = {
                                cancelled++
                                selected.value = null
                            },
                            verifyPin = { profile, pin ->
                                assertEquals(profiles.last(), profile)
                                assertEquals("1234", pin)
                                attempted++
                                PinVerifyResult(unlocked = true)
                            },
                        )
                    }
                }
            }
        }
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)).assertExists()
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).assertExists()

        val lastProfile = "Profile ${MAX_PROFILES}"
        compose.onNodeWithText(lastProfile).performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(profiles.last(), selected.value) }
        compose.onNodeWithText("Cancel").performScrollTo().assertIsDisplayed()
        captureHostedVisualEvidence("pin-cancel-visible")
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle {
            assertEquals(1, cancelled)
            assertNull(selected.value)
            assertEquals(0, attempted)
        }

        compose.onNodeWithText(lastProfile).performScrollTo().assertIsDisplayed().performClick()
        for (digit in listOf("1", "2", "3")) {
            compose.onNodeWithText(digit).performScrollTo().assertIsDisplayed().performClick()
        }
        compose.onNodeWithText("4").performScrollTo().assertIsDisplayed()
        captureHostedVisualEvidence("pin-keypad-reachable")
        compose.onNodeWithText("4").performClick()
        compose.runOnIdle {
            assertEquals(1, attempted)
            assertEquals(profiles.last(), verified.value)
            assertNull(selected.value)
        }
    }

    /** Real compact popup-body fixture evidence, not platform popup positioning or a device claim. */
    private fun captureHostedVisualEvidence(state: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "profile-switcher-compact-$state.png").outputStream().use { stream ->
            check(compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }
}
