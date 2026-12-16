package com.nuvio.app.features.settings

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [34],
    application = Application::class,
    qualifiers = "w360dp-h800dp",
)
class DebugLogsSettingsLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    @AfterTest
    fun clearLogs() {
        InAppLogger.clear()
    }

    @Test
    fun phoneViewerWrapsLongLogLinesInsideTheAvailableWidth() {
        InAppLogger.clear()
        val message = (1..18).joinToString(" ") { index ->
            "metadata-field-$index contains diagnostic information"
        }
        InAppLogger.info("Metadata/TMDB", message)
        val completeLogLine = InAppLogger.entries.value.single().line

        compose.setContent {
            NuvioTheme {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .fillMaxSize()
                        .testTag("debug_logs_phone_root"),
                ) {
                    NuvioScreen(modifier = Modifier.fillMaxSize()) {
                        debugLogsSettingsContent(isTablet = false)
                    }
                }
            }
        }

        val logNode = compose.onNodeWithText(completeLogLine)
        val layoutResults = mutableListOf<TextLayoutResult>()
        logNode.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
            action(layoutResults)
        }
        val logBounds = logNode.fetchSemanticsNode().boundsInRoot
        val phoneBounds = compose.onNodeWithTag("debug_logs_phone_root").fetchSemanticsNode().boundsInRoot
        val layoutResult = layoutResults.single()

        compose.runOnIdle {
            assertTrue(
                layoutResult.layoutInput.softWrap,
                "Phone debug log text must enable soft wrapping.",
            )
            assertTrue(
                layoutResult.layoutInput.constraints.maxWidth < Int.MAX_VALUE,
                "Phone debug log text must receive a bounded width. constraints=${layoutResult.layoutInput.constraints}.",
            )
            assertTrue(
                layoutResult.lineCount > 1,
                "Long phone debug log lines must wrap within the available width. " +
                    "lines=${layoutResult.lineCount}, size=${layoutResult.size}, " +
                    "constraints=${layoutResult.layoutInput.constraints}.",
            )
            assertTrue(
                logBounds.left >= phoneBounds.left - 1f && logBounds.right <= phoneBounds.right + 1f,
                "Phone debug log text must stay inside the available viewport instead of overflowing beyond the screen.",
            )
        }
    }
}