package com.nuvio.app.features.settings

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.home.HomeHeroStyle
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h720dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HeroStyleOptionsHostTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun narrowLargeTextStylesAreFullyReadableWithExactRadioSelection() =
        verifyOptions(fontScale = 2f, tablet = false, stacked = true, rtl = false, captureName = "phone-font200")

    @Test
    fun ordinaryPhoneKeepsCompactSideBySideStyleCards() =
        verifyOptions(fontScale = 1f, tablet = false, stacked = false, rtl = false, captureName = "phone-default")

    @Test
    @Config(qualifiers = "en-rUS-w900dp-h720dp")
    fun wideLargeTextRtlStylesRemainReadableAndIndependent() =
        verifyOptions(fontScale = 2f, tablet = true, stacked = false, rtl = true, captureName = "tablet-rtl-font200")

    private fun verifyOptions(fontScale: Float, tablet: Boolean, stacked: Boolean, rtl: Boolean, captureName: String) {
        val selected = mutableStateOf(HomeHeroStyle.FULL_BLEED)
        val requested = mutableListOf<HomeHeroStyle>()
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fontScale),
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    Box(Modifier.fillMaxWidth().testTag("hero-style-fixture")) {
                        HeroStyleOptions(
                            isTablet = tablet,
                            selectedStyle = selected.value,
                            onStyleSelected = {
                                requested += it
                                selected.value = it
                            },
                        )
                    }
                }
            }
        }
        val role = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        val full = compose.onNode(hasText("Full-bleed") and role)
        val card = compose.onNode(hasText("Card") and role)
        full.assertIsDisplayed().assertHasClickAction().assertIsSelected()
        card.assertIsDisplayed().assertHasClickAction().assertIsNotSelected()
        val a = full.getUnclippedBoundsInRoot()
        val b = card.getUnclippedBoundsInRoot()
        val outer = compose.onNodeWithTag("hero-style-fixture").getUnclippedBoundsInRoot()
        for (bounds in listOf(a, b)) {
            assertTrue(bounds.bottom - bounds.top >= 48.dp && bounds.right - bounds.left >= 48.dp)
            assertTrue(bounds.left >= outer.left - 1.dp && bounds.right <= outer.right + 1.dp)
        }
        assertTrue(kotlin.math.abs(((a.right - a.left) - (b.right - b.left)).value) <= 1f)
        if (stacked) {
            assertTrue(a.bottom <= b.top + 0.5.dp, "Expected independent vertical style targets")
        } else {
            assertTrue(a.right <= b.left + 0.5.dp || b.right <= a.left + 0.5.dp,
                "Expected independent side-by-side style targets")
        }
        for (label in listOf("Hero Style", "Full-bleed", "Card",
            "How the featured artwork is framed at the top of the home screen.",
            "Nuvio Default. Artwork fills the width of the screen.",
            "A clean rounded shaped card.")) {
            val node = compose.onNodeWithText(label, useUnmergedTree = true)
            node.assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertTrue(layouts.isNotEmpty(), "Missing actual text layout: $label")
            assertTrue(layouts.all { it.layoutInput.density.fontScale == fontScale },
                "Expected actual text scale $fontScale: $label")
            if (fontScale > 1f) {
                assertTrue(layouts.none { it.hasVisualOverflow },
                    "Actual style label clipped: $label; ${layouts.map { "size=${it.size}, constraints=${it.layoutInput.constraints}, lines=${it.lineCount}" }}")
                val geometry = node.fetchSemanticsNode()
                assertTrue(geometry.boundsInRoot.height >= geometry.size.height - 1f)
            }
        }
        if (System.getenv("GITHUB_ACTIONS") == "true") {
            val bitmap = compose.onNodeWithTag("hero-style-fixture").captureToImage().asAndroidBitmap()
            try {
                val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
                val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
                check(dir.mkdirs() || dir.isDirectory)
                File(dir, "hero-style-$captureName.png").outputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            } finally { bitmap.recycle() }
        }
        card.performClick()
        compose.runOnIdle { assertEquals(listOf(HomeHeroStyle.CARD), requested) }
        full.assertIsNotSelected()
        card.assertIsSelected()
        full.performClick()
        compose.runOnIdle { assertEquals(listOf(HomeHeroStyle.CARD, HomeHeroStyle.FULL_BLEED), requested) }
        full.assertIsSelected()
        card.assertIsNotSelected()
    }
}
