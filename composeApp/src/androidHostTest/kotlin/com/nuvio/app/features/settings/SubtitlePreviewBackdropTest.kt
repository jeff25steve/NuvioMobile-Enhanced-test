package com.nuvio.app.features.settings

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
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
        var actualFontScale = 0f
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    val scale = LocalDensity.current.fontScale
                    SideEffect { actualFontScale = scale }
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        SubtitleAppearanceSettings(style, isTablet = isTablet, onStyleChanged = { styleWrites++ })
                    }
                }
            }
        }
        compose.runOnIdle { assertEquals(2f, actualFontScale) }
        compose.onNodeWithText("Preview").assertIsDisplayed()
        val dark = captureBackdrop("$window-dark")
        assertPreviewHeader("Bright scene")
        compose.onNodeWithText("Bright scene").performClick()
        val bright = captureBackdrop("$window-bright")
        assertPreviewHeader("Dark scene")
        compose.onNodeWithText("Dark scene").performClick()
        val restored = captureBackdrop("$window-restored")
        assertPreviewHeader("Bright scene")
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
            val layouts = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertFalse(layout.hasVisualOverflow,
                "$text must remain readable at large font: size=${layout.size}, lines=${layout.lineCount}, " +
                    "paragraph=${layout.multiParagraph.width}x${layout.multiParagraph.height}, " +
                    "constraints=${layout.layoutInput.constraints}, widthOverflow=${layout.didOverflowWidth}, " +
                    "heightOverflow=${layout.didOverflowHeight}, bounds=${node.getUnclippedBoundsInRoot()}")
            node.assertIsDisplayed()
        }
        val labelBounds = compose.onNodeWithText("Preview", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(labelBounds.bottom <= button.getUnclippedBoundsInRoot().top,
            "Large text header must reflow without title/action overlap")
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
