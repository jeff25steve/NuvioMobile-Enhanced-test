package com.nuvio.app.features.details.components

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.MetaDetails
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.details_origin_country
import org.jetbrains.compose.resources.stringResource
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h640dp-port")
class DetailAdditionalInfoReadabilityTest {
    @get:Rule val compose = createComposeRule()

    private var countryLabel = ""

    @Test
    fun narrowLargeTextShowsCompleteAdmittedFactsWithoutOverlappingLabels() {
        val country = "United Kingdom · United States · New Zealand · Czech Republic · South Korea · South Africa"
        val certification = "Rated PG-13 for sustained sequences of intense action and language"
        val language = "Portuguese (Brazil)"
        show(
            MetaDetails("fixture", "movie", "Fixture", country = country, ageRating = certification, language = language),
            width = 272.dp,
            fontScale = 2f,
        )
        val countryNode = readable(country)
        val label = compose.onNodeWithText(countryLabel, useUnmergedTree = true)
        val labelBounds = label.getUnclippedBoundsInRoot()
        val valueBounds = countryNode.getUnclippedBoundsInRoot()
        assertTrue(labelBounds.bottom <= valueBounds.top, "Long value should reflow below its label")
        capture("country-phone320-font200")
        readable(certification)
        capture("certification-phone320-font200")
        readable(language.uppercase())
    }

    @Test
    @Config(qualifiers = "en-rUS-w800dp-h600dp-land")
    fun shortFactsRetainCompactTwoColumnLayout() {
        show(
            MetaDetails("fixture", "movie", "Fixture", country = "Ireland", language = "en"),
            width = 680.dp,
            fontScale = 1f,
        )
        val value = readable("Ireland").getUnclippedBoundsInRoot()
        val label = compose.onNodeWithText(countryLabel, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(label.right <= value.left, "Compact label and value should not overlap")
        assertTrue(label.top < value.bottom && value.top < label.bottom, "Short facts should remain in the same row")
        readable("EN")
        capture("compact-tablet800")
    }

    @Test
    fun shortFactsStayCompactOnOrdinaryPhone() {
        show(
            MetaDetails("fixture", "movie", "Fixture", country = "Ireland"),
            width = 272.dp,
            fontScale = 1f,
        )
        val value = readable("Ireland").getUnclippedBoundsInRoot()
        val label = compose.onNodeWithText(countryLabel, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(label.right <= value.left)
        assertTrue(label.top < value.bottom && value.top < label.bottom)
    }

    @Test
    fun pathologicalProviderValueRetainsExistingBoundedPresentation() {
        val raw = "country ".repeat(140)
        show(
            MetaDetails("fixture", "movie", "Fixture", country = raw),
            width = 272.dp,
            fontScale = 2f,
        )
        val node = compose.onNodeWithText(raw, useUnmergedTree = true)
        node.performScrollTo().assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.single().lineCount <= 2, "Unbounded provider value must not expand the section")
    }

    @Test
    fun shortRawValueWithManyLineBreaksCannotCreateUnboundedVisualHeight() {
        val raw = "country\n".repeat(120)
        assertTrue(raw.length <= 1_024)
        show(
            MetaDetails("fixture", "movie", "Fixture", country = raw),
            width = 272.dp,
            fontScale = 2f,
        )
        val node = compose.onNodeWithText(raw, useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.single().lineCount <= 24, "Explicit line breaks must not expand the section without a visual bound")
    }

    private fun show(meta: MetaDetails, width: Dp, fontScale: Float) {
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                val country = stringResource(Res.string.details_origin_country)
                SideEffect { countryLabel = country }
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                    NuvioScreen {
                        item(key = "details") {
                            Box(Modifier.width(width)) {
                                DetailAdditionalInfoSection(meta)
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun readable(value: String): SemanticsNodeInteraction {
        val node = compose.onNodeWithText(value, useUnmergedTree = true)
        node.performScrollTo().assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertTrue(!layout.hasVisualOverflow, "Exact fact clipped: layout=${layout.size}, lines=${layout.lineCount}, constraints=${layout.layoutInput.constraints}")
        return node
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        try {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            File(dir, "detail-additional-info-$name.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { image.recycle() }
    }
}
