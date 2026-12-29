package com.nuvio.app.features.home

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.details.MetaDetailsParser
import com.nuvio.app.features.home.components.HomeHeroMetaRows
import com.nuvio.app.features.home.components.heroMetaExtraSpacing
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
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

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun enlargedCompactFactsSpendSparePixelsOnDotSpacingWithoutAnotherRow() {
        var expectedGap = 0f
        compose.setContent {
            MaterialTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 1.3f)) {
                    val gap = with(LocalDensity.current) {
                        (2.dp.roundToPx() + 2 * (3.dp.roundToPx() + 1.dp.roundToPx())).toFloat()
                    }
                    SideEffect { expectedGap = gap }
                    Box(Modifier.width(320.dp)) {
                        HomeHeroMetaRows(
                            MetaPreview(id = "movie-1", type = "movie", name = "Fixture",
                                genres = listOf("Action"), runtime = "45 min", releaseInfo = "2021"),
                            isTablet = false, compact = true, showImdbRating = false, showMdbListRatings = false,
                        )
                    }
                }
            }
        }
        val nodes = listOf("Movie", "Action", "45m", "2021")
            .map { compose.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode() }
        val bounds = nodes.map { it.boundsInRoot }
        nodes.forEach { node ->
            assertEquals(node.size.width.toFloat(), node.boundsInRoot.width, 1f)
            assertEquals(node.size.height.toFloat(), node.boundsInRoot.height, 1f)
        }
        assertTrue(expectedGap > 0f)
        bounds.zipWithNext().forEach { (previous, next) ->
            assertTrue(abs(previous.center.y - next.center.y) <= 2f, "Gap expansion added a row")
            assertEquals(expectedGap, next.left - previous.right, 1f, "Measured optical dot gap")
        }
    }

    @Test
    fun optionalGapExpansionNeverConsumesMoreThanExistingSpareWidth() {
        assertEquals(0, heroMetaExtraSpacing(250, 250, 4, 1))
        assertEquals(0, heroMetaExtraSpacing(250, 247, 4, 1))
        assertEquals(1, heroMetaExtraSpacing(250, 246, 4, 1))
        assertEquals(0, heroMetaExtraSpacing(250, 200, 0, 1))
        assertEquals(0, heroMetaExtraSpacing(250, 200, 4, 0))
        for (rowWidth in 0..250) {
            for (gaps in 0..8) {
                val extra = heroMetaExtraSpacing(250, rowWidth, gaps, 2)
                assertTrue(extra in 0..2 && rowWidth + gaps * extra <= 250)
            }
        }
    }


    @Test
    @Config(qualifiers = "fr-rFR-w320dp-h640dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun completedSeriesRangeKeepsLocalizedFactsFullyVisibleAtLargeText() {
        val preview = HomeCatalogParser.parseCatalogResponse(
            """{"metas":[{"id":"series-a","type":"series","name":"Fixture","releaseInfo":"2018","released":"2018-01-01"}]}""",
        ).items.single()
        val details = MetaDetailsParser.parse(
            """{"meta":{"id":"series-a","type":"series","name":"Fixture","releaseInfo":"2018","status":"Ended","lastAirDate":"2024-12-31T23:59:59-05:00","genres":["Documentaire"],"runtime":"45 min","ageRating":"TV-MA","language":"fr","imdbRating":"8.1"}}""",
        )
        val resolved = preview.withHeroMeta(HomeHeroMeta(details = details), useOriginalTitle = false)
        lateinit var measurer: TextMeasurer
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    val textMeasurer = rememberTextMeasurer(cacheSize = 0)
                    SideEffect { measurer = textMeasurer }
                    // Real content width of a 320dp mobile hero after the
                    // production 24dp horizontal padding on each side.
                    Box(Modifier.width(272.dp)
                        .background(MaterialTheme.colorScheme.background)
                        .testTag("ended-hero-meta")) {
                        HomeHeroMetaRows(
                            resolved, isTablet = false, compact = true,
                            showImdbRating = true, showMdbListRatings = false,
                        )
                    }
                }
            }
        }
        val parent = compose.onNodeWithTag("ended-hero-meta")
        val parentNode = parent.fetchSemanticsNode()
        assertEquals(with(compose.density) { 272.dp.roundToPx() }, parentNode.size.width)
        if (System.getenv("GITHUB_ACTIONS") == "true") {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            val bitmap = parent.captureToImage().asAndroidBitmap()
            try {
                File(dir, "home-hero-metadata-ended-range-font200.png").outputStream().use {
                    check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                }
            } finally { bitmap.recycle() }
        }
        val labels = listOf("Séries", "Documentaire", "45 min", "2018 - 2024", "TV-MA", "TERMINÉE", "8.1", "FR")
        val bounds = labels.map { label ->
            val interaction = compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed()
            val node = interaction.fetchSemanticsNode()
            val area = node.boundsInRoot
            val outer = parentNode.boundsInRoot
            assertEquals(node.size.width.toFloat(), area.width, 1f, "$label clipped horizontally")
            assertEquals(node.size.height.toFloat(), area.height, 1f, "$label clipped vertically")
            assertTrue(area.left >= outer.left - 1f && area.right <= outer.right + 1f &&
                area.top >= outer.top - 1f && area.bottom <= outer.bottom + 1f, "$label outside metadata")
            val layouts = mutableListOf<TextLayoutResult>()
            interaction.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> action(layouts) }
            val input = layouts.single().layoutInput
            assertEquals(label, input.text.text)
            // Same real native text-measurement oracle as the existing
            // extreme-metadata fixture: exact semantic input and pixel node
            // bounds, not legacy shadow line breaking or inferred widths.
            val rendered = compose.runOnIdle {
                measurer.measure(
                    text = input.text, style = input.style, overflow = input.overflow,
                    softWrap = input.softWrap, maxLines = input.maxLines, placeholders = input.placeholders,
                    constraints = Constraints(maxWidth = node.size.width, maxHeight = node.size.height),
                    layoutDirection = input.layoutDirection, density = input.density,
                    fontFamilyResolver = input.fontFamilyResolver, skipCache = true,
                )
            }
            assertTrue(!rendered.didOverflowWidth && !rendered.didOverflowHeight, "Hidden text: $label")
            assertTrue(rendered.lineCount > 0 && (0 until rendered.lineCount).none(rendered::isLineEllipsized),
                "Ellipsized $label")
            assertEquals(label.length, rendered.getLineEnd(rendered.lineCount - 1, visibleEnd = true), "Incomplete $label")
            for (line in 0 until rendered.lineCount) {
                assertTrue(rendered.getLineLeft(line) >= -1f && rendered.getLineRight(line) <= node.size.width + 1f &&
                    rendered.getLineTop(line) >= -1f && rendered.getLineBottom(line) <= node.size.height + 1f,
                    "$label line outside measured node")
            }
            area
        }
        bounds.forEachIndexed { index, first ->
            bounds.drop(index + 1).forEach { second ->
                val overlapWidth = minOf(first.right, second.right) - maxOf(first.left, second.left)
                val overlapHeight = minOf(first.bottom, second.bottom) - maxOf(first.top, second.top)
                assertTrue(overlapWidth <= 1f || overlapHeight <= 1f, "Overlapping facts: $first / $second")
            }
        }
        compose.onNodeWithText("2018").assertDoesNotExist()
    }

    private fun assertPrimaryRating() {
        compose.onNodeWithText("Movie").assertIsDisplayed()
        compose.onNodeWithText("8.0").assertIsDisplayed()
        assertTrue(abs(centerY("Movie") - centerY("8.0")) <= 2f, "Rating moved away from primary facts")
    }

    private fun centerY(text: String): Float =
        compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.center.y
}
