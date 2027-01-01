package com.nuvio.app.features.streams

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Research-only actual source filter UI; never reads/writes filter preferences or starts playback. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h720dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SmartDynamicRangeFilterVisualEvidenceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun declaredAndUnlabelledSourceLabelsRemainReadableAndReachableAtLargeText() {
        val state = SmartStreamsState(
            result = null,
            settings = SmartStreamSettings(),
            device = SmartDeviceProfile(
                screen = SmartScreenInfo(
                    longSidePx = 2400, shortSidePx = 1080, hdrFormats = emptySet(),
                    hevcHardware = true, av1Hardware = false, decodes4k = false,
                    externalDisplay = false, isTablet = false,
                ),
                onWifi = true, memoryMb = 6144,
            ),
        )
        val fixtureSettings = mutableStateOf(state.settings)
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    Box(Modifier.fillMaxSize()) {
                        SmartStreamControls(state = state.copy(settings = fixtureSettings.value), onPlay = { error("Unexpected playback") })
                    }
                }
            }
        }
        compose.onNodeWithText("Filters").assertIsDisplayed().assertHasClickAction().performClick()
        val message = "Source labels only. Declared SDR requires explicit provider metadata."
        assertReadable(message)
        val labels = listOf("Declared SDR", "Unlabelled")
        for (label in labels) {
            val chip = compose.onNode(hasText(label) and isToggleable() and
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            chip.performScrollTo().assertIsDisplayed().assertHasClickAction().assertIsOff()
            val bounds = chip.getUnclippedBoundsInRoot()
            assertTrue(bounds.bottom - bounds.top >= 48.dp, "Too short: $label")
            assertTrue(bounds.right - bounds.left >= 48.dp, "Too narrow: $label")
            assertReadable(label)
        }
        val declared = compose.onNode(hasText("Declared SDR") and isToggleable())
        val unlabelled = compose.onNode(hasText("Unlabelled") and isToggleable())
        declared.performScrollTo()
        unlabelled.performScrollTo()
        // Evaluate both laid-out target bounds at the same scroll position.
        declared.assertIsDisplayed()
        unlabelled.assertIsDisplayed()
        val first = declared.getUnclippedBoundsInRoot()
        val second = unlabelled.getUnclippedBoundsInRoot()
        assertTrue(
            first.right <= second.left + 0.5.dp || second.right <= first.left + 0.5.dp ||
                first.bottom <= second.top + 0.5.dp || second.bottom <= first.top + 0.5.dp,
            "Dynamic-range touch targets overlap",
        )
        assertTrue(first.bottom <= second.top + 0.5.dp || second.bottom <= first.top + 0.5.dp,
            "Long labels should occupy independent rows at this actual width/font scale")
        assertTrue(kotlin.math.abs(((first.right - first.left) - (second.right - second.left)).value) <= 1f,
            "Expanded targets should have equal width")
        declared.performScrollTo()
        if (System.getenv("GITHUB_ACTIONS") == "true") {
            val bitmap = compose.onNode(isDialog(), useUnmergedTree = true).captureToImage().asAndroidBitmap()
            try {
                val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
                val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
                check(dir.mkdirs() || dir.isDirectory)
                File(dir, "smart-dynamic-range-filter-phone-font200.png").outputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            } finally { bitmap.recycle() }
        }
        // Verify current selected semantics using a fixture-only state update;
        // never call the real preferences mutation from this visual test.
        compose.runOnIdle {
            fixtureSettings.value = state.settings.copy(
                filters = SmartStreamFilters(hdr = setOf(SmartHdrFilter.DECLARED_SDR)),
            )
        }
        declared.assertIsOn()
        unlabelled.assertIsOff()
    }

    private fun assertReadable(label: String) {
        val node = compose.onNodeWithText(label, useUnmergedTree = true)
        node.performScrollTo().assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.isNotEmpty(), "Expected an actual text layout for $label")
        assertTrue(layouts.all { it.layoutInput.density.fontScale == 2f },
            "Expected actual modal text fontScale=2 for $label; observed ${layouts.map { it.layoutInput.density.fontScale }}")
        assertTrue(layouts.none { it.hasVisualOverflow },
            "Actual filter text clips at 200%: $label; ${layouts.map { "size=${it.size}, constraints=${it.layoutInput.constraints}, lines=${it.lineCount}" }}")
        val geometry = node.fetchSemanticsNode()
        assertTrue(geometry.boundsInRoot.height >= geometry.size.height - 1f, "Clipped text bounds: $label")
    }
}
