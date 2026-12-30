package com.nuvio.app.features.library

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w393dp-h852dp-port")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryPickDialogTest {
    @get:Rule val compose = createComposeRule()
    private var actualFontScale = 0f
    private var actualDensity = 0f
    private var actualDirection = LayoutDirection.Ltr
    private var primaryInk = 0
    private var secondaryInk = 0

    @Test
    fun anotherPickNeverOpensDetailsAndConfirmOpensOnlyChosenTitle() {
        val one = LibraryItem("one", "movie", "First saved title", savedAtEpochMs = 1)
        val two = LibraryItem("two", "series", "Second saved title", savedAtEpochMs = 1)
        val batch = LibraryPickBatch(listOf(one, two)) { true }
        val visible = mutableStateOf(true)
        val opened = mutableListOf<LibraryItem>()
        compose.setContent {
            FixtureTheme(1f, LayoutDirection.Ltr) {
                if (visible.value) LibraryPickDialog(batch, { opened.add(it) }, { visible.value = false })
            }
        }
        compose.onNodeWithText("First saved title").assertIsDisplayed()
        capture("normal-phone393")
        assertThemeAndReadability(one.name, 1f, LayoutDirection.Ltr, anotherVisible = true)
        compose.onNodeWithTag("library_pick_another").performClick()
        compose.onNodeWithText("Second saved title").assertIsDisplayed()
        compose.onNodeWithTag("library_pick_another").assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList(), opened) }
        compose.onNodeWithTag("library_pick_open").performClick()
        compose.runOnIdle { assertEquals(listOf(two), opened) }
        compose.onNodeWithTag("library_pick_dialog").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-port")
    fun largeTextDialogKeepsExplicitActionsAndRejectsRetiredScope() {
        val item = LibraryItem("one", "movie", "A long saved title that needs multiple lines on small phones", savedAtEpochMs = 1)
        var current = true
        val batch = LibraryPickBatch(listOf(item)) { current }
        val visible = mutableStateOf(true)
        val opened = mutableListOf<LibraryItem>()
        compose.setContent {
            FixtureTheme(2f, LayoutDirection.Rtl) {
                if (visible.value) LibraryPickDialog(batch, { opened.add(it) }, { visible.value = false })
            }
        }
        compose.onNodeWithTag("library_pick_open").assertIsDisplayed()
        compose.onNodeWithText("Close").assertIsDisplayed()
        capture("phone320-font200-rtl")
        assertThemeAndReadability(item.name, 2f, LayoutDirection.Rtl, anotherVisible = false)
        compose.runOnIdle { current = false }
        compose.onNodeWithTag("library_pick_open").performClick()
        compose.runOnIdle { assertEquals(emptyList(), opened) }
        compose.onNodeWithTag("library_pick_dialog").assertDoesNotExist()
    }

    @Composable
    private fun FixtureTheme(fontScale: Float, direction: LayoutDirection, content: @Composable () -> Unit) {
        NuvioTheme {
            val scale = LocalDensity.current.density
            val primary = MaterialTheme.colorScheme.onSurface.toArgb()
            val secondary = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
            CompositionLocalProvider(
                LocalDensity provides Density(scale, fontScale),
                LocalLayoutDirection provides direction,
            ) {
                val density = LocalDensity.current
                val layoutDirection = LocalLayoutDirection.current
                SideEffect {
                    actualFontScale = density.fontScale
                    actualDensity = density.density
                    actualDirection = layoutDirection
                    primaryInk = primary
                    secondaryInk = secondary
                }
                content()
            }
        }
    }

    private fun assertThemeAndReadability(title: String, scale: Float, direction: LayoutDirection, anotherVisible: Boolean) {
        compose.runOnIdle {
            assertEquals(scale, actualFontScale)
            assertEquals(direction, actualDirection)
        }
        val titleNode = compose.onNodeWithText(title, useUnmergedTree = true)
        val noteNode = compose.onNodeWithText("From this view’s plan-to-watch titles.", useUnmergedTree = true)
        val primary = assertInk(titleNode, primaryInk, scale)
        val secondary = assertInk(noteNode, secondaryInk, scale)
        assertTrue(primary > secondary, "Actual selected title should have stronger contrast than its supporting note")
        assertTouchTarget(compose.onNodeWithTag("library_pick_open"))
        assertTouchTarget(compose.onNodeWithText("Close"))
        if (anotherVisible) assertTouchTarget(compose.onNodeWithTag("library_pick_another"))
        for (label in listOf("Open details", "Close") + (if (anotherVisible) listOf("Another pick") else emptyList())) {
            assertTextLayout(compose.onNodeWithText(label, useUnmergedTree = true), scale, scroll = label == "Another pick")
        }
    }

    private fun assertTouchTarget(node: SemanticsNodeInteraction) {
        // This is Compose's actual clipped touch rectangle, not just the
        // smaller painted Material3 button/label geometry.
        val bounds = node.assertIsDisplayed().assertHasClickAction().fetchSemanticsNode().touchBoundsInRoot
        val minimum = (48f * actualDensity).roundToInt()
        assertTrue(bounds.width >= minimum && bounds.height >= minimum,
            "Dialog action touch target must be at least 48dp, actual $bounds at density $actualDensity")
    }

    private fun assertTextLayout(node: SemanticsNodeInteraction, scale: Float, scroll: Boolean = false) {
        val layouts = mutableListOf<TextLayoutResult>()
        if (scroll) node.performScrollTo()
        node.assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.isNotEmpty(), "Actual dialog text layout missing")
        assertTrue(layouts.all { it.layoutInput.density.fontScale == scale }, "Dialog text did not inherit exact fixture fontScale")
        assertFalse(layouts.any { it.hasVisualOverflow }, "Dialog text clips at actual fontScale=$scale")
    }

    private fun assertInk(node: SemanticsNodeInteraction, expectedInk: Int, scale: Float): Double {
        assertTextLayout(node, scale, scroll = true)
        val bitmap = node.captureToImage().asAndroidBitmap()
        try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val actualBackground = pixels.filter { Color.alpha(it) == 255 && it != expectedInk }
                .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
                ?: error("No actual dialog background pixels")
            assertTrue(pixels.any { it == expectedInk }, "Actual dialog text must render its exact theme ink")
            assertTrue(pixels.count { it == actualBackground } >= maxOf(8, pixels.size / 100))
            val foreground = luminance(expectedInk)
            val background = luminance(actualBackground)
            val contrast = (maxOf(foreground, background) + 0.05) / (minOf(foreground, background) + 0.05)
            assertTrue(contrast >= 4.5, "Actual theme text/background contrast=$contrast")
            return contrast
        } finally { bitmap.recycle() }
    }

    private fun luminance(pixel: Int): Double {
        fun linear(channel: Int): Double {
            val component = channel / 255.0
            return if (component <= 0.04045) component / 12.92 else ((component + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear(Color.red(pixel)) + 0.7152 * linear(Color.green(pixel)) +
            0.0722 * linear(Color.blue(pixel))
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val bitmap = compose.onNode(isDialog(), useUnmergedTree = true).assertIsDisplayed().captureToImage().asAndroidBitmap()
        try {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            File(dir, "library-pick-$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }
    }
}
