package com.nuvio.app.features.settings

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w320dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CustomPosterPatternEditorTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun editorWarningsAreAdvisoryAndDoNotEchoInputAtLargeText() {
        val supported = "https://example.invalid/art/{id}"
        val dynamic = "https://{id}.example.invalid/art?key=synthetic-test-key"
        val unknown = "https://example.invalid/art/{imbd_id}"
        val unknownWarning = "Unknown placeholder. Check the placeholder names before saving."
        val dynamicWarning = "A placeholder in the server address can change where requests and keys are sent. Prefer placeholders in the path or query."
        val draft = mutableStateOf(supported)
        var saved: String? = null
        var observedFontScale = 0f

        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    observedFontScale = LocalDensity.current.fontScale
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    ) {
                        CustomPosterPatternEditor(
                            editingPattern = draft.value,
                            currentPattern = "",
                            onPatternChange = { draft.value = it },
                            onSave = { saved = it },
                        )
                    }
                }
            }
        }
        compose.runOnIdle { assertEquals(2f, observedFontScale) }
        compose.onNodeWithText(unknownWarning).assertDoesNotExist()
        compose.onNodeWithText(dynamicWarning).assertDoesNotExist()

        compose.onNode(hasSetTextAction()).performTextReplacement(unknown)
        compose.onNodeWithText(unknownWarning).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(dynamicWarning).assertDoesNotExist()
        compose.onNodeWithText("Save").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(unknown, saved) }

        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement(dynamic)
        compose.onNodeWithText(unknownWarning).assertDoesNotExist()
        val warning = compose.onNodeWithText(dynamicWarning, useUnmergedTree = true)
            .performScrollTo().assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        warning.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals(2f, layout.layoutInput.density.fontScale)
        assertTrue(layout.lineCount > 1)
        assertTrue(!layout.didOverflowHeight && !layout.didOverflowWidth)
        val bitmap = warning.captureToImage().asAndroidBitmap()
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.isDirectory || dir.mkdirs())
        File(dir, "custom-poster-dynamic-warning-320-200.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        compose.onNodeWithText("Save").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(dynamic, saved) }

        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement(supported)
        compose.onNodeWithText(unknownWarning).assertDoesNotExist()
        compose.onNodeWithText(dynamicWarning).assertDoesNotExist()
    }
}
