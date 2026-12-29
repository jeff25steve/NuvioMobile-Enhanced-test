package com.nuvio.app.features.home

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.i18n.localizedMediaStatusLabel
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.home.components.HomeHeroMetaRows
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_AUDIENCE
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_IMDB
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TOMATOES
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Stress the actual Home metadata content width for a 320dp mobile viewport
 * (24dp horizontal hero padding on either side), not the unconstrained Details row.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w320dp-h640dp")
class HomeHeroMetadataExtremePresentationTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun threeExternalRatingsKeepEverySourceAndValueVisibleAtLargeText() {
        compose.setContent {
            MaterialTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    Box(Modifier.width(272.dp).testTag("narrowHeroMetadata")) {
                        HomeHeroMetaRows(
                            item = MetaPreview(
                                id = "tt1", type = "movie", name = "Fixture",
                                genres = listOf("Action"), runtime = "155 min", releaseInfo = "2021",
                                externalRatings = listOf(
                                    MetaExternalRating(PROVIDER_IMDB, 8.1),
                                    MetaExternalRating(PROVIDER_TOMATOES, 100.0),
                                    MetaExternalRating(PROVIDER_AUDIENCE, 99.0),
                                ),
                            ),
                            isTablet = false, compact = true, showImdbRating = true,
                            showMdbListRatings = true,
                            ratingOrder = listOf(PROVIDER_IMDB, PROVIDER_TOMATOES, PROVIDER_AUDIENCE),
                        )
                    }
                }
            }
        }
        listOf("Movie", "Action", "2h 35m", "2021").forEach { label -> assertReadableText(label) }
        listOf("IMDb", "Rotten Tomatoes", "Audience Score").forEach { label ->
            assertUnclipped(compose.onNode(hasContentDescription(label) or hasText(label)))
        }
        listOf("8.1", "100%", "99%").forEach { label ->
            assertReadableText(label, requireSingleLine = true)
        }
    }

    @Test
    @Config(qualifiers = "fr-rFR-w320dp-h640dp")
    fun localizedStatusAndAgeBadgeRemainFullyReadableAtLargeText() {
        var localizedStatus = ""
        compose.setContent {
            MaterialTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    val status = localizedMediaStatusLabel("post production", isSeries = true).uppercase()
                    SideEffect { localizedStatus = status }
                    Box(Modifier.width(272.dp).testTag("narrowHeroMetadata")) {
                        HomeHeroMetaRows(
                            item = MetaPreview(
                                id = "series-1", type = "series", name = "Fixture",
                                runtime = "45 min", releaseInfo = "2026",
                                ageRating = "TV-MA", status = "post production", language = "fr",
                                imdbRating = "7.8",
                            ),
                            isTablet = false, compact = true, showImdbRating = true,
                            showMdbListRatings = false,
                        )
                    }
                }
            }
        }
        // Check a real localized resource, never an invented fake status string.
        assertEquals("EN POST-PRODUCTION", localizedStatus)
        listOf("Séries", "45 min", "2026", "TV-MA", localizedStatus, "7.8", "FR").forEach { label ->
            assertReadableText(label)
        }
    }

    private fun assertReadableText(label: String, requireSingleLine: Boolean = false) {
        val node = compose.onNodeWithText(label)
        assertUnclipped(node)
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> action(layouts) }
        val text = layouts.single()
        assertTrue(!text.didOverflowWidth && !text.didOverflowHeight, "Hidden text: $label")
        assertTrue((0 until text.lineCount).none(text::isLineEllipsized), "Ellipsized text: $label")
        if (requireSingleLine) assertEquals(1, text.lineCount, "Rating value split across lines: $label")
    }

    private fun assertUnclipped(interaction: SemanticsNodeInteraction) {
        val parent = compose.onNodeWithTag("narrowHeroMetadata").fetchSemanticsNode().boundsInRoot
        val node = interaction.assertIsDisplayed().fetchSemanticsNode()
        val bounds = node.boundsInRoot
        assertTrue(bounds.width > 0f && bounds.height > 0f && bounds.left >= parent.left - 1f &&
            bounds.right <= parent.right + 1f && bounds.top >= parent.top - 1f &&
            bounds.bottom <= parent.bottom + 1f, "Clipped fact/source bounds: $bounds outside $parent")
        assertTrue(abs(bounds.width - node.size.width) <= 1f && abs(bounds.height - node.size.height) <= 1f,
            "Fact/source was partially clipped: $bounds")
    }
}
