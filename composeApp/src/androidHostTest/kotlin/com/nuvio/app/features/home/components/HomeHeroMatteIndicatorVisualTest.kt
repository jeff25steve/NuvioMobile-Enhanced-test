package com.nuvio.app.features.home.components

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Native pixel evidence for the actual solid indicator, with no glass or shader dependencies. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeHeroMatteIndicatorVisualTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun darkAndLightMatteIndicatorRetainsContrastAndExactSelectedWidth() {
        val dark = mutableStateOf(true)
        compose.setContent {
            MaterialTheme(colorScheme = if (dark.value) darkColorScheme() else lightColorScheme()) {
                Box(Modifier.width(320.dp).height(96.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.matchParentSize()) {
                        val tile = 3.dp.toPx()
                        val colors = if (dark.value) listOf(Color(0xFF101018), Color(0xFF242430))
                            else listOf(Color(0xFFDDE0E5), Color(0xFFF5F7FA))
                        for (y in 0 until (size.height / tile).toInt() + 1) {
                            for (x in 0 until (size.width / tile).toInt() + 1) {
                                drawRect(colors[(x + y) % 2], Offset(x * tile, y * tile), Size(tile, tile))
                            }
                        }
                    }
                    AccessibleHeroPageIndicator(
                        itemCount = 4, selectedIndex = 1, currentPage = { 1 }, currentOffset = { 0f },
                        contentLabel = "Featured items", positionLabel = "Page 2 of 4",
                        previousLabel = "Previous", nextLabel = "Next", onSelect = {},
                        modifier = Modifier.testTag(INDICATOR),
                    )
                }
            }
        }
        compose.onNodeWithTag(INDICATOR).assertIsDisplayed()
        for (isDark in listOf(true, false)) {
            compose.runOnIdle { dark.value = isDark }
            val bitmap = captureIndicator()
            try {
                val unit = with(compose.density) { 1.dp.toPx() }
                assertTrue(bitmap.height == (48f * unit).roundToInt(), "48dp accessible target")
                assertTrue(bitmap.width == (heroIndicatorSpan(4) * unit).roundToInt(), "exact measured indicator span")
                val lens = checkNotNull(heroIndicatorLensGeometry(4, 1, 0f, bitmap.width.toFloat(), unit, false))
                val neutralXs = mutableListOf<Float>()
                forEachHeroIndicatorDot(4, 1, 0f, bitmap.width.toFloat(), unit, false) { index, left, right, _ ->
                    if (index != 1) neutralXs.add((left + right) / 2f)
                }
                check(neutralXs.size == 3)
                val neutralX = neutralXs.first()
                val centerY = bitmap.height / 2f
                val selectedX = (lens.left + lens.right) / 2f
                val selectedLuma = averageLuma(bitmap, selectedX, centerY, unit * 0.6f)
                val neutralLuma = averageLuma(bitmap, neutralX, centerY, unit * 0.6f)
                val backgroundLuma = averageLuma(bitmap, neutralX, centerY + 6f * unit, unit * 0.6f)
                val upperLuma = averageLuma(bitmap, selectedX, centerY - 3.4f * unit, unit * 0.35f)
                val polarity = if (isDark) 1f else -1f
                val theme = if (isDark) "dark" else "light"
                saveEvidence("$theme-matte", bitmap)
                println("HERO-MATTE $theme/matte luma selected=$selectedLuma neutral=$neutralLuma source=$backgroundLuma upper=$upperLuma")
                // The checker has deliberately small within-theme variation;
                // we require visual ordering on this known source, not a real-media WCAG claim.
                assertTrue((neutralLuma - backgroundLuma) * polarity > 4f, "neutral dot must remain visible")
                assertTrue((selectedLuma - neutralLuma) * polarity > 2f, "selected capsule must stand above neutral dot")
                assertTrue((upperLuma - backgroundLuma) * polarity > 2f, "selected upper edge must remain visible")
                // Actual nontext contrast of every inactive core against the
                // same checker source phase, not arbitrary neighboring art.
                // This is a fixed synthetic theme test, not a real-media WCAG claim.
                val py = centerY.toInt()
                val sourceY = (centerY + 6f * unit).toInt()
                val sx = selectedX.toInt()
                val selectedPixel = bitmap.getPixel(sx, py)
                val selectedSource = bitmap.getPixel(sx, sourceY)
                val selectedContrast = nonTextContrastRatio(selectedPixel, selectedSource)
                val neutralContrast = neutralXs.map { x ->
                    val px = x.toInt()
                    nonTextContrastRatio(bitmap.getPixel(px, py), bitmap.getPixel(px, sourceY))
                }
                println("HERO-MATTE $theme/matte paired core contrast selected=$selectedContrast neutral=$neutralContrast")
                assertTrue(selectedContrast >= 3.0, "selected core must have 3:1 contrast on this synthetic source")
                assertTrue(neutralContrast.all { it >= 3.0 }, "every neutral core must have 3:1 contrast on this synthetic source")
                // Compare selected and neutral cores only when the samples
                // have the identical background tile. The two checker shades
                // otherwise bias visual ordering by source color.
                val sameSourceNeutralXs = neutralXs.filter { x ->
                    bitmap.getPixel(x.toInt(), sourceY) == selectedSource
                }
                assertTrue(sameSourceNeutralXs.isNotEmpty(), "synthetic checker must contain a source-matched neutral")
                for (x in sameSourceNeutralXs) {
                    val selectedCore = averageLuma(bitmap, selectedX, centerY, 0f)
                    val neutralCore = averageLuma(bitmap, x, centerY, 0f)
                    println("HERO-MATTE $theme/matte source-matched selected=$selectedCore neutral=$neutralCore at x=$x")
                    assertTrue((selectedCore - neutralCore) * polarity > 2f,
                        "selected core must still be visually stronger than source-matched neutral")
                }
                // The selected capsule's physical width must match the one
                // pager geometry, not an accidentally nested layout. Test
                // the flat interior excluding rounded ends.
                val left = (lens.left + 4f * unit).toInt().coerceIn(0, bitmap.width - 1)
                val right = (lens.right - 4f * unit).toInt().coerceIn(left + 1, bitmap.width)
                val visible = (left until right).count { px ->
                    val fill = averageLuma(bitmap, px.toFloat(), centerY, 0f)
                    val source = averageLuma(bitmap, px.toFloat(), centerY + 6f * unit, 0f)
                    (fill - source) * polarity > 4f
                }
                println("HERO-MATTE $theme/matte selected interior width support=$visible / ${right - left}")
                assertTrue(visible >= (right - left) * 0.8f,
                    "selected $theme/matte lens must occupy its intended width; $visible / ${right - left}")
            } finally { bitmap.recycle() }
        }
    }

    private fun nonTextContrastRatio(first: Int, second: Int): Double {
        fun luminance(pixel: Int): Double {
            fun linear(channel: Int): Double {
                val value = channel / 255.0
                return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
            }
            return 0.2126 * linear(AndroidColor.red(pixel)) +
                0.7152 * linear(AndroidColor.green(pixel)) +
                0.0722 * linear(AndroidColor.blue(pixel))
        }
        val a = luminance(first)
        val b = luminance(second)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    private fun averageLuma(bitmap: Bitmap, x: Float, y: Float, radius: Float): Float {
        val left = (x - radius).toInt().coerceIn(0, bitmap.width - 1)
        val right = (x + radius).toInt().coerceIn(left, bitmap.width - 1)
        val top = (y - radius).toInt().coerceIn(0, bitmap.height - 1)
        val bottom = (y + radius).toInt().coerceIn(top, bitmap.height - 1)
        var sum = 0f
        var count = 0
        for (py in top..bottom) for (px in left..right) {
            val p = bitmap.getPixel(px, py)
            sum += 0.2126f * AndroidColor.red(p) + 0.7152f * AndroidColor.green(p) + 0.0722f * AndroidColor.blue(p)
            count++
        }
        return sum / count
    }

    private fun captureIndicator(): Bitmap =
        compose.onNodeWithTag(INDICATOR).captureToImage().asAndroidBitmap()

    private fun saveEvidence(frame: String, bitmap: Bitmap) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "home-hero-matte-indicator-$frame.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private companion object {
        const val INDICATOR = "matte-hero-indicator"
    }
}
