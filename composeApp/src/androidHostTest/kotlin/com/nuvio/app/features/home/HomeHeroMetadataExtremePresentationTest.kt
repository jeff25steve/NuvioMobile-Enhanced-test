package com.nuvio.app.features.home

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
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
import java.io.File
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

    private lateinit var fixtureTextMeasurer: TextMeasurer

    @Test
    fun threeExternalRatingsKeepEverySourceAndValueVisibleAtLargeText() {
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    val measurer = rememberTextMeasurer(cacheSize = 0)
                    SideEffect { fixtureTextMeasurer = measurer }
                    Box(Modifier.width(272.dp).background(MaterialTheme.colorScheme.background).testTag("narrowHeroMetadata")) {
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
        capture("external-ratings")
        listOf("Movie", "Action", "2h 35m", "2021").forEach { label -> assertReadableText(label) }
        listOf("IMDb", "Rotten Tomatoes", "Audience Score").forEach { label ->
            assertUnclipped(compose.onNode(hasContentDescription(label) or hasText(label)))
        }
        listOf("8.1", "100%", "99%").forEach { label ->
            assertReadableText(label, requireSingleLine = true)
        }
    }

    @Test
    fun keylessAddonCriticsKeepNativeImdbAndAllSourceLabelsVisibleAtLargeText() {
        val details = com.nuvio.app.features.details.MetaDetailsParser.parse(
            """{"meta":{"id":"tt1","type":"movie","name":"Fixture","app_extras":{"ratings":[
                {"source":"imdb","scale":10,"value":7.1},
                {"source":"tomatoes","scale":100,"value":92},
                {"source":"tomatoesAudience","scale":100,"value":95}
            ]}}}""",
        )
        val item = MetaPreview(
            id = "tt1", type = "movie", name = "Fixture", imdbRating = "8.2",
            genres = listOf("Action"), runtime = "155 min", releaseInfo = "2021",
            ageRating = "PG-13", status = "released", language = "en",
        ).withHeroMeta(HomeHeroMeta(details = details), false,
            setOf(PROVIDER_IMDB, PROVIDER_TOMATOES, PROVIDER_AUDIENCE))
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    val measurer = rememberTextMeasurer(cacheSize = 0)
                    SideEffect { fixtureTextMeasurer = measurer }
                    Box(Modifier.width(272.dp).background(MaterialTheme.colorScheme.background).testTag("narrowHeroMetadata")) {
                        HomeHeroMetaRows(
                            item = item, isTablet = false, compact = true,
                            showImdbRating = true, showMdbListRatings = false,
                            ratingOrder = listOf(PROVIDER_IMDB, PROVIDER_TOMATOES, PROVIDER_AUDIENCE),
                        )
                    }
                }
            }
        }
        capture("keyless-addon-ratings")
        listOf("Movie", "Action", "2h 35m", "2021", "PG-13", "RELEASED", "EN").forEach { label -> assertReadableText(label) }
        listOf("IMDb", "Rotten Tomatoes", "Audience Score").forEach { label ->
            assertUnclipped(compose.onNode(hasContentDescription(label) or hasText(label)))
        }
        listOf("8.2", "92%", "95%").forEach { label -> assertReadableText(label, requireSingleLine = true) }
        compose.onNodeWithText("7.1").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "fr-rFR-w320dp-h640dp")
    fun localizedStatusAndAgeBadgeRemainFullyReadableAtLargeText() {
        var localizedStatus = ""
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    val status = localizedMediaStatusLabel("post production", isSeries = true).uppercase()
                    val measurer = rememberTextMeasurer(cacheSize = 0)
                    SideEffect {
                        localizedStatus = status
                        fixtureTextMeasurer = measurer
                    }
                    Box(Modifier.width(272.dp).background(MaterialTheme.colorScheme.background).testTag("narrowHeroMetadata")) {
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
        capture("localized-status")
        // Check a real localized resource, never an invented fake status string.
        assertEquals("EN POST-PRODUCTION", localizedStatus)
        listOf("Séries", "45 min", "2026", "TV-MA", "7.8", "FR").forEach { label ->
            assertReadableText(label)
        }
        assertReadableText(localizedStatus, requireCenteredLines = true)
        val parent = compose.onNodeWithTag("narrowHeroMetadata").fetchSemanticsNode().boundsInRoot
        val age = compose.onNodeWithText("TV-MA").fetchSemanticsNode().boundsInRoot
        assertTrue(abs(age.center.x - parent.center.x) <= 1f, "Split age chip should be centered on phones")
    }

    private fun assertReadableText(
        label: String,
        requireSingleLine: Boolean = false,
        requireCenteredLines: Boolean = false,
    ) {
        val node = compose.onNodeWithText(label)
        val visibleSize = assertUnclipped(node)
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> action(layouts) }
        val semantic = layouts.single()
        val input = semantic.layoutInput
        assertEquals(label, input.text.text)

        // Compose's String Text semantics reconstructs a MultiParagraph at the
        // original parent maximum constraints but retains the actual smaller
        // layout size. A short fully visible word can therefore report
        // didOverflowWidth from that unrelated wider paragraph. Re-measure the
        // same real text input at its actual visible pixel box, inheriting the
        // very same composition locale and resolver. This still fails on any
        // genuine missing glyph, overflow, ellipsis or split numeric badge.
        val text = compose.runOnIdle {
            fixtureTextMeasurer.measure(
                text = input.text,
                style = input.style,
                overflow = input.overflow,
                softWrap = input.softWrap,
                maxLines = input.maxLines,
                placeholders = input.placeholders,
                constraints = Constraints(maxWidth = visibleSize.width, maxHeight = visibleSize.height),
                layoutDirection = input.layoutDirection,
                density = input.density,
                fontFamilyResolver = input.fontFamilyResolver,
                skipCache = true,
            )
        }
        val diagnostic = "$label: semanticSize=${semantic.size}, semanticParagraph=" +
            "${semantic.multiParagraph.width}x${semantic.multiParagraph.height}, " +
            "semanticOverflow=${semantic.didOverflowWidth}/${semantic.didOverflowHeight}, " +
            "visible=$visibleSize, measured=${text.size}, paragraph=" +
            "${text.multiParagraph.width}x${text.multiParagraph.height}, lines=${text.lineCount}"
        println("Nuvio extreme metadata: $diagnostic")
        assertTrue(!text.didOverflowWidth && !text.didOverflowHeight, "Hidden text: $diagnostic")
        assertTrue(text.lineCount > 0, "Empty text: $diagnostic")
        assertTrue((0 until text.lineCount).none(text::isLineEllipsized), "Ellipsized text: $diagnostic")
        assertEquals(label.length, text.getLineEnd(text.lineCount - 1, visibleEnd = true),
            "Not all text is visible: $diagnostic")
        for (line in 0 until text.lineCount) {
            assertTrue(text.getLineLeft(line) >= -1f && text.getLineRight(line) <= visibleSize.width + 1f &&
                text.getLineTop(line) >= -1f && text.getLineBottom(line) <= visibleSize.height + 1f,
                "Glyph line outside its rendered pixel bounds: $diagnostic")
            if (requireCenteredLines) {
                val center = (text.getLineLeft(line) + text.getLineRight(line)) / 2f
                assertTrue(abs(center - visibleSize.width / 2f) <= 1f,
                    "Split status line not centered: $diagnostic")
            }
        }
        if (requireSingleLine) assertEquals(1, text.lineCount, "Rating value split across lines: $diagnostic")
    }

    private fun assertUnclipped(interaction: SemanticsNodeInteraction): IntSize {
        val parent = compose.onNodeWithTag("narrowHeroMetadata").fetchSemanticsNode().boundsInRoot
        val node = interaction.assertIsDisplayed().fetchSemanticsNode()
        val bounds = node.boundsInRoot
        assertTrue(bounds.width > 0f && bounds.height > 0f && bounds.left >= parent.left - 1f &&
            bounds.right <= parent.right + 1f && bounds.top >= parent.top - 1f &&
            bounds.bottom <= parent.bottom + 1f, "Clipped fact/source bounds: $bounds outside $parent")
        assertTrue(abs(bounds.width - node.size.width) <= 1f && abs(bounds.height - node.size.height) <= 1f,
            "Fact/source was partially clipped: $bounds")
        return node.size
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "home-hero-metadata-extreme-$name.png").outputStream().use { stream ->
            val image = compose.onNodeWithTag("narrowHeroMetadata").captureToImage().asAndroidBitmap()
            try {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
            } finally {
                image.recycle()
            }
        }
    }
}
