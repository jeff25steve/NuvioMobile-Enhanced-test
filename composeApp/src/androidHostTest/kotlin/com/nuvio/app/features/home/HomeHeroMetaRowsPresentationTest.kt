package com.nuvio.app.features.home

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.home.components.HomeHeroMetaRows
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
class HomeHeroMetaRowsPresentationTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun compactRatingStaysWithPrimaryFactsWhenSecondaryFactsArrive() {
        val item = mutableStateOf(
            MetaPreview(id = "movie-1", type = "movie", name = "Fixture", imdbRating = "8.0",
                genres = listOf("Action"), runtime = "155 min", releaseInfo = "2021")
        )
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(390.dp)) {
                    HomeHeroMetaRows(item.value, isTablet = false, compact = true,
                        showImdbRating = true, showMdbListRatings = false)
                }
            }
        }
        assertPrimaryRating()
        compose.runOnIdle {
            item.value = item.value.copy(ageRating = "PG-13", language = "en")
        }
        assertPrimaryRating()
        compose.onNodeWithText("PG-13").assertIsDisplayed()
        compose.onNodeWithText("EN").assertIsDisplayed()
        assertTrue(centerY("PG-13") > centerY("8.0"))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // Legacy ShadowLineBreaker reports one line regardless of width.
    fun longFactCanWrapAtAccessibilityScaleInsteadOfSingleLineEllipsis() {
        val genre = "Historical documentary anthology"
        var intrinsicWidthPx = 0
        compose.setContent {
            MaterialTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    // Calibrate against the actual host typeface/font scale rather than
                    // assuming this label has a fixed pixel width across renderers.
                    val measuredWidth = rememberTextMeasurer().measure(
                        text = AnnotatedString(genre),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        softWrap = false, maxLines = 1,
                    ).size.width
                    SideEffect { intrinsicWidthPx = measuredWidth }
                    val narrowWidth = with(LocalDensity.current) {
                        (measuredWidth * 0.68f).roundToInt().toDp() + 4.dp
                    }
                    Box(Modifier.width(narrowWidth)) {
                        HomeHeroMetaRows(
                            MetaPreview(id = "series-1", type = "series", name = "Fixture", genres = listOf(genre)),
                            isTablet = false, showImdbRating = true, showMdbListRatings = false, compact = true,
                        )
                    }
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(genre).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> action(layouts) }
        val layout = layouts.single()
        assertTrue(intrinsicWidthPx > layout.size.width,
            "Fixture must actually constrain the genre below its measured unwrapped width")
        assertTrue(layout.lineCount >= 2,
            "Constrained fact should wrap without clipping: intrinsic=$intrinsicWidthPx, layout=${layout.size}, lines=${layout.lineCount}")
        assertTrue(!layout.didOverflowWidth && !layout.didOverflowHeight, "Fact should fit its layout")
        assertTrue((0 until layout.lineCount).none(layout::isLineEllipsized), "Fact should remain readable")
    }

    private fun assertPrimaryRating() {
        compose.onNodeWithText("Movie").assertIsDisplayed()
        compose.onNodeWithText("8.0").assertIsDisplayed()
        assertTrue(abs(centerY("Movie") - centerY("8.0")) <= 2f, "Rating moved away from primary facts")
    }

    private fun centerY(text: String): Float =
        compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.center.y
}
