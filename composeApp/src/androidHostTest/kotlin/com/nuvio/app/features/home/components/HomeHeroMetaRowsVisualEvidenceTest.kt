package com.nuvio.app.features.home.components

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.home.HomeCatalogParser
import com.nuvio.app.features.home.MetaPreview
import java.io.File
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** Actual native-graphics Compose captures using synthetic metadata, not remote artwork. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeHeroMetaRowsVisualEvidenceTest {
    @get:Rule val compose = createComposeRule()

    private val movie = MetaPreview(
        id = "visual-movie", type = "movie", name = "Synthetic movie",
        genres = listOf("Action"), runtime = "109 min", releaseInfo = "2026",
        imdbRating = "7.8",
    )
    private val series = movie.copy(
        id = "visual-series", type = "series", name = "Synthetic series",
        genres = listOf("Drama"), runtime = "45 min",
        ageRating = "TV-MA", status = "Ended", language = "en",
    )

    @Test
    fun regularMovieKeepsInlineRatingAndMetadataInOrder() {
        show(movie, widthDp = 342, compact = false)
        captureBefore("movie-regular")
        assertRegularRow("Movie", "Action", "1h 49m", "2026", "7.8")
        capture("movie-regular")
    }

    @Test
    fun releasedOnlyCatalogueMovieShowsYearWithExistingFacts() {
        val item = HomeCatalogParser.parseCatalogResponse(
            """
            {"metas": [{
              "id": "visual-released-only", "type": "movie", "name": "Synthetic movie",
              "genres": ["Action"], "runtime": "109 min", "imdbRating": "7.8",
              "released": "2027-05-12T00:00:00.000Z"
            }]}
            """.trimIndent(),
        ).items.single()
        show(item, widthDp = 342, compact = false)
        assertRegularRow("Movie", "Action", "1h 49m", "2027", "7.8")
        capture("movie-released-only")
    }

    @Test
    fun regularSeriesKeepsTheTwoMetadataRowsDistinct() {
        show(series, widthDp = 342, compact = false)
        captureBefore("series-regular")
        assertRegularRow("Series", "Drama", "45m", "2026")
        assertRegularRow("TV-MA", "7.8", "EN")
        assertTrue(bounds("ENDED").center.y > bounds("2026").center.y)
        assertTrue(bounds("TV-MA").top >= bounds("2026").bottom - 2f)
        capture("series-regular")
    }

    @Test
    fun compactSeriesPreservesMetadataAtIncreasedFontScale() {
        show(series, widthDp = 250, compact = true, fontScale = 1.3f)
        captureBefore("series-compact-font130")
        // Capture the candidate even if an assertion fails, then report every
        // text layout separately instead of stopping at the first overflow.
        capture("series-compact-font130")
        val all = listOf("Series", "Drama", "45m", "2026", "TV-MA", "ENDED", "7.8", "EN")
        val overflows = mutableListOf<String>()
        all.forEach { text ->
            val position = bounds(text)
            val results = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            val layout = results.single()
            val ellipsized = (0 until layout.lineCount).any(layout::isLineEllipsized)
            // FlowRow measures Text to its intrinsic content size while the
            // paragraph reports the full available constraint width. Check
            // actual character/line extents, not that constraint itself.
            val complete = layout.lineCount > 0 &&
                layout.getLineEnd(layout.lineCount - 1, visibleEnd = true) == text.length
            val boxes = text.indices.map(layout::getBoundingBox)
            val glyphsInside = boxes.all { box ->
                box.left >= -1f && box.right <= layout.size.width + 1f &&
                    box.top >= -1f && box.bottom <= layout.size.height + 1f
            }
            if (!complete || !glyphsInside || layout.didOverflowHeight || layout.multiParagraph.didExceedMaxLines || ellipsized) {
                overflows += "text=$text bounds=$position size=" + layout.size +
                    " paragraph=" + layout.multiParagraph.width + "x" + layout.multiParagraph.height +
                    " complete=$complete glyphsInside=$glyphsInside heightOverflow=" + layout.didOverflowHeight +
                    " exceededLines=" + layout.multiParagraph.didExceedMaxLines + " ellipsized=$ellipsized lines=" + layout.lineCount
            }
        }
        assertTrue(overflows.isEmpty(), "Metadata overflow: ${overflows.joinToString("; ")}")
        assertTrue(bounds("7.8").center.y > bounds("Series").center.y)
    }

    private val showBefore = mutableStateOf(false)

    private fun captureBefore(name: String) {
        compose.runOnIdle { showBefore.value = true }
        capture("before-$name")
        compose.runOnIdle { showBefore.value = false }
    }

    private fun show(item: MetaPreview, widthDp: Int, compact: Boolean, fontScale: Float = 1f) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    Box(
                        Modifier.width(widthDp.dp)
                            .testTag(FIXTURE_TAG)
                            .background(MaterialTheme.colorScheme.background)
                            .padding(vertical = 12.dp),
                    ) {
                        if (showBefore.value) {
                            HomeHeroMetaRowsBeforeEvidence(
                                item = item, isTablet = false, compact = compact,
                                showImdbRating = true, showMdbListRatings = false,
                            )
                        } else {
                            HomeHeroMetaRows(
                                item = item, isTablet = false, compact = compact,
                                showImdbRating = true, showMdbListRatings = false,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun bounds(text: String): Rect {
        val node = compose.onNodeWithText(text).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val fixture = compose.onNodeWithTag(FIXTURE_TAG).fetchSemanticsNode().boundsInRoot
        assertTrue(node.width > 0f && node.height > 0f, "Empty metadata bounds for $text")
        assertTrue(node.left >= fixture.left - 1f && node.right <= fixture.right + 1f, "Horizontal overflow for $text")
        assertTrue(node.top >= fixture.top - 1f && node.bottom <= fixture.bottom + 1f, "Vertical overflow for $text")
        return node
    }

    private fun assertRegularRow(vararg text: String) {
        val cells = text.map(::bounds)
        for (index in cells.indices.drop(1)) {
            val previous = cells[index - 1]
            val next = cells[index]
            assertTrue(abs(previous.center.y - next.center.y) < 3f, "${text[index]} moved to another row")
            assertTrue(previous.right <= next.left + 1f, "${text[index]} overlaps ${text[index - 1]}")
        }
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "home-hero-metadata-$name.png").outputStream().use { stream ->
            val image = compose.onNodeWithTag(FIXTURE_TAG).captureToImage().asAndroidBitmap()
            check(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }

    private companion object {
        const val FIXTURE_TAG = "home-hero-metadata-visual-fixture"
    }
}
