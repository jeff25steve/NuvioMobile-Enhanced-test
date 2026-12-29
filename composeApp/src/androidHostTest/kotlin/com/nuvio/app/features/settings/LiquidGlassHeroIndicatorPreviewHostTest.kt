package com.nuvio.app.features.settings

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.systemReduceMotionEnabled
import com.nuvio.app.core.ui.glass.LiquidGlassSettings
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceOverrides
import com.nuvio.app.core.ui.glass.LiquidGlassSurfacesSettings
import com.nuvio.app.core.ui.glass.LocalLiquidGlassPreviewSettings
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidRefractionSupported
import java.io.File
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
// SDK35 native graphics avoids the older Robolectric shader-compiler limitation.
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiquidGlassHeroIndicatorPreviewHostTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun editorPreviewChangesItsOwnGlassWithoutResettingPageOrMutatingLiveSettings() {
        val surface = LiquidGlassSurface.HOME_HERO_INDICATOR
        val preview = mutableStateOf(
            LiquidGlassSurfacesSettings().withSurface(surface, LiquidGlassSurfaceOverrides(enabled = false)),
        )
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalLiquidGlassPreviewSettings provides preview.value) {
                    Box(Modifier.width(320.dp).height(120.dp).testTag("hero-glass-preview")) {
                        LiquidGlassHeroIndicatorPreview()
                    }
                }
            }
        }

        val control = compose.onNodeWithContentDescription("Featured titles")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
        assertEquals("1 of 8", control.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        val liveSettings = compose.runOnIdle { LiquidGlassSettings.surfaceOverrides }
        val liveMaster = compose.runOnIdle { LiquidGlassSettings.enabled }

        control.performTouchInput { click(Offset(width * 0.97f, height / 2f)) }
        assertEquals("8 of 8", control.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        capture("disabled")
        compose.runOnIdle {
            preview.value = preview.value.withSurface(
                surface,
                LiquidGlassSurfaceOverrides(
                    enabled = true, cornerRadiusPercent = 25f, blurRadiusDp = 4f,
                    refractionHeightDp = 2f, refractionAmountDp = 5f, tintOpacity = 0.45f,
                ),
            )
        }
        compose.waitForIdle()
        assertEquals("8 of 8", control.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        compose.runOnIdle {
            assertEquals(liveSettings, LiquidGlassSettings.surfaceOverrides)
            assertEquals(liveMaster, LiquidGlassSettings.enabled)
        }
        // Availability describes the host API, not proof of actual GPU refraction.
        println("Hero glass editor: rendererAvailable=${isLiquidGlassAvailable()}, refractionAvailable=${isLiquidRefractionSupported()}, reducedMotion=$systemReduceMotionEnabled; captures qualify the preview, not physical-device shader quality.")
        capture("enabled-custom-requested-glass")

        val next = control.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "Next" }
        compose.runOnIdle { assertTrue(next.action()) }
        assertEquals("1 of 8", control.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        compose.runOnIdle {
            assertEquals(liveSettings, LiquidGlassSettings.surfaceOverrides)
            assertEquals(liveMaster, LiquidGlassSettings.enabled)
        }

        // If the host's motion setting allows animation, preserve an adjacent
        // moving-pill frame in addition to the settled requested-glass state.
        // Do not call a reduced-motion or fallback capture proof of refraction.
        if (!systemReduceMotionEnabled) {
            compose.mainClock.autoAdvance = false
            try {
                val adjacent = control.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "Next" }
                compose.runOnIdle { assertTrue(adjacent.action()) }
                compose.mainClock.advanceTimeByFrame()
                compose.mainClock.advanceTimeBy(150L)
                capture("enabled-custom-requested-glass-during-adjacent")
                compose.mainClock.advanceTimeBy(350L)
            } finally {
                compose.mainClock.autoAdvance = true
            }
            assertEquals("2 of 8", control.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        }
    }

    private fun capture(state: String) {
        val image = compose.onNodeWithTag("hero-glass-preview").captureToImage().asAndroidBitmap()
        try {
            assertTrue(image.width > 0 && image.height > 0)
            if (System.getenv("GITHUB_ACTIONS") != "true") return
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            File(dir, "home-hero-glass-editor-$state.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            image.recycle()
        }
    }
}
