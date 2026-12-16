package com.nuvio.app.features.settings

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontFamily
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
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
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
        val plainWrapProbe = "plain-text-wrapping-control ".repeat(40)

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
                    Box(
                        modifier = Modifier
                            .width(296.dp)
                            .alpha(0f)
                            .testTag("debug_logs_wrap_probe"),
                    ) {
                        Text(
                            text = plainWrapProbe,
                            modifier = Modifier.fillMaxSize().testTag("debug_logs_wrap_probe_text"),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            softWrap = true,
                        )
                    }
                }
            }
        }

        val logNode = compose.onNodeWithText(completeLogLine)
        val layoutResults = mutableListOf<TextLayoutResult>()
        logNode.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
            action(layoutResults)
        }
        val probeNode = compose.onNodeWithTag("debug_logs_wrap_probe_text")
        val probeLayoutResults = mutableListOf<TextLayoutResult>()
        probeNode.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
            action(probeLayoutResults)
        }
        val logBounds = logNode.fetchSemanticsNode().boundsInRoot
        val phoneBounds = compose.onNodeWithTag("debug_logs_phone_root").fetchSemanticsNode().boundsInRoot

        val layoutResult = layoutResults.single()
        compose.runOnIdle {
            assertTrue(
                layoutResult.lineCount > 1,
                "Phone debug logs must wrap to the available width instead of remaining one horizontally scrollable line. " +
                    "lines=${layoutResult.lineCount}, size=${layoutResult.size}, " +
                    "constraints=${layoutResult.layoutInput.constraints}, " +
                    "softWrap=${layoutResult.layoutInput.softWrap}, maxLines=${layoutResult.layoutInput.maxLines}, " +
                    "textLength=${completeLogLine.length}, spaces=${layoutResult.layoutInput.text.text.count { it == ' ' }}, " +
                    "sample=${layoutResult.layoutInput.text.text.take(100)}, style=${layoutResult.layoutInput.style}, " +
                    "probeLines=${probeLayoutResults.single().lineCount}, " +
                    "probeConstraints=${probeLayoutResults.single().layoutInput.constraints}, " +
                    "phoneBounds=$phoneBounds, logBounds=$logBounds.",
            )
            assertTrue(
                logBounds.left >= phoneBounds.left - 1f && logBounds.right <= phoneBounds.right + 1f,
                "Phone debug log text must stay inside the available viewport instead of overflowing beyond the screen.",
            )
        }
    }
}
