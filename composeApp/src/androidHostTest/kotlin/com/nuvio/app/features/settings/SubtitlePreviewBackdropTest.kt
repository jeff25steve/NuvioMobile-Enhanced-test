package com.nuvio.app.features.settings

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.player.PlayerSettingsStorage
import com.nuvio.app.features.player.SubtitleStyleState
import java.io.File
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h740dp-port")
class SubtitlePreviewBackdropTest {
    @get:Rule val compose = createComposeRule()

    @BeforeTest
    fun initialize() { PlayerSettingsStorage.initialize(RuntimeEnvironment.getApplication()) }

    @Test
    fun phoneLargeTextActualPreviewChangesBackdropWithoutChangingSubtitleStyle() {
        exercisePreview(isTablet = false, window = "phone")
    }

    @Test
    @Config(qualifiers = "en-rUS-w900dp-h580dp-land")
    fun tabletLargeTextActualPreviewChangesBackdropWithoutChangingSubtitleStyle() {
        exercisePreview(isTablet = true, window = "tablet")
    }

    private fun exercisePreview(isTablet: Boolean, window: String) {
        val style = SubtitleStyleState(
            textColor = Color.White, backgroundColor = Color.Transparent, outlineEnabled = false,
        )
        var styleWrites = 0
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        SubtitleAppearanceSettings(style, isTablet = isTablet, onStyleChanged = { styleWrites++ })
                    }
                }
            }
        }
        compose.onNodeWithText("Preview").assertIsDisplayed()
        assertPreviewHeader("Bright scene")
        val dark = captureBackdrop("$window-dark")
        compose.onNodeWithText("Bright scene").performClick()
        assertPreviewHeader("Dark scene")
        val bright = captureBackdrop("$window-bright")
        compose.onNodeWithText("Dark scene").performClick()
        assertPreviewHeader("Bright scene")
        val restored = captureBackdrop("$window-restored")
        assertTrue(bright > dark, "the native preview's actual backdrop pixels must become brighter")
        assertEquals(dark, restored, "return restores the exact original backdrop pixels")
        compose.runOnIdle { assertEquals(0, styleWrites, "preview never writes subtitle preferences") }
    }

    private fun assertPreviewHeader(action: String) {
        val button = compose.onNodeWithText(action)
        button.assertIsDisplayed()
        assertTrue(button.getUnclippedBoundsInRoot().height >= 48.dp)
        for (text in listOf("Preview", action)) {
            val node = compose.onNodeWithText(text, useUnmergedTree = true)
            val layout = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
            assertFalse(layout.single().hasVisualOverflow, "$text must remain readable at large font")
        }
    }

    private fun captureBackdrop(name: String): Int {
        val bitmap = compose.onNodeWithTag("subtitle-appearance-preview").captureToImage().asAndroidBitmap()
        try {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            File(dir, "subtitle-preview-$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            // Sample the central vertical edge, inside rounded artwork and outside the
            // inset header/title text and the centered real subtitle glyphs.
            val x = bitmap.width / 64
            val y = bitmap.height / 2
            val pixel = bitmap.getPixel(x, y)
            return android.graphics.Color.red(pixel) + android.graphics.Color.green(pixel) + android.graphics.Color.blue(pixel)
        } finally {
            bitmap.recycle()
        }
    }
}
