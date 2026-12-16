package com.nuvio.app.features.settings

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.logging.InAppLogger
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

        compose.setContent {
            NuvioTheme {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .fillMaxSize(),
                ) {
                    LazyColumn {
                        debugLogsSettingsContent(isTablet = false)
                    }
                }
            }
        }

        val layoutResults = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(completeLogLine)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
                action(layoutResults)
            }

        compose.runOnIdle {
            assertTrue(
                layoutResults.single().lineCount > 1,
                "Phone debug logs must wrap to the available width instead of remaining one horizontally scrollable line.",
            )
        }
    }
}
