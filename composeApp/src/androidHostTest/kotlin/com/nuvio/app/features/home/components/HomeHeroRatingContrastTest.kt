package com.nuvio.app.features.home.components

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.LocalDynamicArtworkBackgroundColor
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.details.components.ratingTextContrastRatio
import com.nuvio.app.features.details.components.ratingValueColorForContrast
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_IMDB
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_MAL
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TRAKT
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Actual Home rating text on a measured local wash, not a claim about every photo. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeHeroRatingContrastTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var palette: Palette

    @Test
    fun darkHomeKeepsImdbGoldAndImprovesDeficientTraktAndMalValues() {
        // RGB57,52,33 is a previously captured native portrait metadata
        // background reference. Paint that exact wash and measure its pixels.
        show(dark = true, requestedWash = Color(0xFF393421), external = true)
        val bitmap = capture("dark-provider-wash")
        try {
            listOf("IMDb", "Trakt", "MyAnimeList").forEach { source ->
                compose.onNode(hasContentDescription(source) or hasText(source)).assertIsDisplayed()
            }
            val imdb = assertActualValue(bitmap, "8.1", Color(0xFFF5C518))
            val trakt = assertActualValue(bitmap, "78", Color(0xFFED1C24))
            val mal = assertActualValue(bitmap, "7.8", Color(0xFF2E51A2))
            assertEquals(Color(0xFFF5C518).toArgb(), imdb.toArgb())
            assertNotEquals(Color(0xFFED1C24).toArgb(), trakt.toArgb())
            assertNotEquals(Color(0xFF2E51A2).toArgb(), mal.toArgb())
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun syntheticLightMetadataReferenceKeepsStandaloneImdbReadable() {
        // The shipping theme is dark; this synthetic light reference exercises
        // the contrast guard, not a newly introduced light application theme.
        show(dark = false, requestedWash = null, external = false)
        val bitmap = capture("synthetic-light-imdb")
        try {
            compose.onNode(hasContentDescription("IMDb") or hasText("IMDb")).assertIsDisplayed()
            val chosen = assertActualValue(bitmap, "8.0", Color(0xFFF5C518))
            assertNotEquals(Color(0xFFF5C518).toArgb(), chosen.toArgb())
        } finally {
            bitmap.recycle()
        }
    }

    private fun show(dark: Boolean, requestedWash: Color?, external: Boolean) {
        compose.setContent {
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 1.3f)) {
                    val background = MaterialTheme.colorScheme.background
                    val onBackground = MaterialTheme.colorScheme.onBackground
                    val wash = requestedWash ?: background
                    val washState = remember(wash) { mutableStateOf(wash) }
                    SideEffect { palette = Palette(background, wash, onBackground) }
                    CompositionLocalProvider(LocalDynamicArtworkBackgroundColor provides washState) {
                        Box(Modifier.width(360.dp).testTag(FIXTURE).background(wash).padding(6.dp)) {
                            HomeHeroMetaRows(
                                item = MetaPreview(
                                    id = "tt1", type = "movie", name = "Fixture",
                                    genres = listOf("Action"), runtime = "155 min", releaseInfo = "2021",
                                    imdbRating = "8.0",
                                    externalRatings = if (external) listOf(
                                        MetaExternalRating(PROVIDER_IMDB, 8.1),
                                        MetaExternalRating(PROVIDER_TRAKT, 78.0),
                                        MetaExternalRating(PROVIDER_MAL, 7.8),
                                    ) else emptyList(),
                                ),
                                isTablet = false, showImdbRating = true, showMdbListRatings = external,
                                ratingOrder = listOf(PROVIDER_IMDB, PROVIDER_TRAKT, PROVIDER_MAL),
                            )
                        }
                    }
                }
            }
        }
        compose.onNodeWithTag(FIXTURE).assertIsDisplayed()
    }

    private fun capture(name: String): Bitmap {
        val bitmap = compose.onNodeWithTag(FIXTURE).captureToImage().asAndroidBitmap()
        if (System.getenv("GITHUB_ACTIONS") == "true") {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            File(dir, "home-hero-metadata-contrast-$name.png").outputStream().use { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            }
        }
        return bitmap
    }

    private fun assertActualValue(bitmap: Bitmap, value: String, preferred: Color): Color {
        val fixture = compose.onNodeWithTag(FIXTURE).fetchSemanticsNode().boundsInRoot
        val node = compose.onNodeWithText(value).assertIsDisplayed().fetchSemanticsNode()
        val bounds = node.boundsInRoot
        assertEquals(node.size.width.toFloat(), bounds.width, 1f, "$value clipped horizontally")
        assertEquals(node.size.height.toFloat(), bounds.height, 1f, "$value clipped vertically")
        assertTrue(bounds.left >= fixture.left && bounds.right <= fixture.right &&
            bounds.top >= fixture.top && bounds.bottom <= fixture.bottom)

        val measuredWash = Color(bitmap.getPixel(0, 0))
        assertEquals(palette.wash.toArgb(), measuredWash.toArgb(), "Measure actual opaque background pixels")
        val expected = ratingValueColorForContrast(preferred, palette.background, measuredWash, palette.onBackground)
        val rendered = Color(expected.toArgb())
        val contrast = ratingTextContrastRatio(rendered, measuredWash)
        assertTrue(contrast >= 4.5f, "$value contrast=$contrast")
        val expectedArgb = rendered.toArgb()
        var matchingPixels = 0
        val left = floor(bounds.left - fixture.left).toInt().coerceIn(0, bitmap.width)
        val right = ceil(bounds.right - fixture.left).toInt().coerceIn(left, bitmap.width)
        val top = floor(bounds.top - fixture.top).toInt().coerceIn(0, bitmap.height)
        val bottom = ceil(bounds.bottom - fixture.top).toInt().coerceIn(top, bitmap.height)
        for (y in top until bottom) for (x in left until right) {
            val pixel = bitmap.getPixel(x, y)
            if (abs(android.graphics.Color.red(pixel) - android.graphics.Color.red(expectedArgb)) <= 1 &&
                abs(android.graphics.Color.green(pixel) - android.graphics.Color.green(expectedArgb)) <= 1 &&
                abs(android.graphics.Color.blue(pixel) - android.graphics.Color.blue(expectedArgb)) <= 1
            ) {
                // Count real full-ink pixels that also meet the contrast target;
                // near-color antialias edges alone cannot satisfy the oracle.
                if (ratingTextContrastRatio(Color(pixel), measuredWash) >= 4.5f) matchingPixels++
            }
        }
        assertTrue(matchingPixels > 0, "No actual numeric ink pixels of chosen color for $value")
        println("HERO-RATING-CONTRAST $value wash=${measuredWash.toArgb()} chosen=$expectedArgb ratio=$contrast ink=$matchingPixels")
        return rendered
    }

    private data class Palette(val background: Color, val wash: Color, val onBackground: Color)
    private companion object {
        const val FIXTURE = "hero-rating-contrast-fixture"
    }
}
