package com.nuvio.app.features.settings

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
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
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.logging.InAppLogger
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w320dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DebugLogKeywordControlsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun searchIsContextualBoundedAndCloseClearsTransientTextAtLargeFont() {
        val hasWindow = mutableStateOf(false)
        val expanded = mutableStateOf(false)
        val query = mutableStateOf("")
        val openLabel = "Find in visible logs"
        val closeLabel = "Close text search"
        var densityPx = 0f

        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    densityPx = LocalDensity.current.density
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    ) {
                        DebugLogKeywordControls(
                            hasVisibleWindow = hasWindow.value,
                            expanded = expanded.value,
                            keyword = query.value,
                            onExpandedChange = { open ->
                                expanded.value = open
                                if (!open) query.value = ""
                                true
                            },
                            onKeywordChange = { query.value = it },
                        )
                    }
                }
            }
        }
        compose.onNodeWithText(openLabel).assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.runOnIdle { hasWindow.value = true }

        fun assertReadableAction(label: String) {
            val action = compose.onNode(hasText(label) and hasClickAction())
                .performScrollTo().assertIsDisplayed()
            val bounds = action.fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.height >= 48f * densityPx, "$label: target height ${bounds.height}")
            assertTrue(bounds.width >= 48f * densityPx, "$label: target width ${bounds.width}")
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertEquals(2f, layout.layoutInput.density.fontScale)
            assertTrue(
                !layout.hasVisualOverflow,
                "$label: size=${layout.size}, constraints=${layout.layoutInput.constraints}, " +
                    "lines=${layout.lineCount}, horizontalOverflow=${layout.didOverflowWidth}, " +
                    "verticalOverflow=${layout.didOverflowHeight}",
            )
        }
        assertReadableAction(openLabel)
        compose.onNode(hasText(openLabel) and hasClickAction()).performClick()
        assertReadableAction(closeLabel)
        val field = compose.onNode(hasSetTextAction()).performScrollTo().assertIsDisplayed()
        field.performTextReplacement("401")
        compose.runOnIdle { assertEquals("401", query.value) }

        val bitmap = field.captureToImage().asAndroidBitmap()
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.isDirectory || dir.mkdirs())
        File(dir, "debug-log-keyword-field-320-200.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        field.performTextReplacement("a".repeat(500))
        compose.runOnIdle { assertEquals(128, query.value.length) }
        compose.onNode(hasText(closeLabel) and hasClickAction()).performScrollTo().performClick()
        compose.runOnIdle { assertEquals("", query.value) }
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        assertReadableAction(openLabel)
    }

    @Test
    fun viewerClearsTransientKeywordOnCoverAndExplicitCloseThenAcceptsFreshInput() {
        val active = mutableStateOf(true)
        val openLabel = "Find in visible logs"
        val closeLabel = "Close text search"
        InAppLogger.clear()
        InAppLogger.info("App", "viewer-fixture")
        try {
            compose.setContent {
                NuvioTheme {
                    CompositionLocalProvider(LocalScreenActive provides active.value) {
                        LazyColumn(Modifier.fillMaxSize()) {
                            debugLogsSettingsContent(isTablet = false)
                        }
                    }
                }
            }
            fun openButton() = compose.onNode(hasText(openLabel) and hasClickAction()).performScrollTo()
            fun closeButton() = compose.onNode(hasText(closeLabel) and hasClickAction()).performScrollTo()
            fun field() = compose.onNode(hasSetTextAction()).performScrollTo()
            fun text() = field().fetchSemanticsNode().config[SemanticsProperties.EditableText].text

            val originalOpenId = openButton().fetchSemanticsNode().id
            openButton().performClick()
            val originalFieldId = field().fetchSemanticsNode().id
            field().performTextReplacement("before-cover")
            assertEquals("before-cover", text())
            compose.runOnIdle { active.value = false }
            compose.onNode(hasSetTextAction()).assertDoesNotExist()
            compose.runOnIdle { active.value = true }
            openButton().assertIsDisplayed()
            assertNotEquals(originalOpenId, openButton().fetchSemanticsNode().id)

            openButton().performClick()
            val resumedFieldId = field().fetchSemanticsNode().id
            assertNotEquals(originalFieldId, resumedFieldId)
            assertEquals("", text())
            field().performTextReplacement("before-close")
            assertEquals("before-close", text())
            val closeId = closeButton().fetchSemanticsNode().id
            closeButton().performClick()
            compose.onNode(hasSetTextAction()).assertDoesNotExist()
            assertNotEquals(closeId, openButton().fetchSemanticsNode().id)
            openButton().performClick()
            assertNotEquals(resumedFieldId, field().fetchSemanticsNode().id)
            assertEquals("", text())
            field().performTextReplacement("fresh")
            assertEquals("fresh", text())
        } finally {
            InAppLogger.clear()
        }
    }
}
