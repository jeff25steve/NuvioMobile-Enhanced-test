package com.nuvio.app.features.settings

import android.app.Application
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassSurfacesSettings
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LiquidGlassLibraryPreviewHostTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun completedCloudPreviewRefreshDoesNotReplayAfterStateRestoration() {
        compose.mainClock.autoAdvance = false
        val restorationTester = StateRestorationTester(compose)

        restorationTester.setContent {
            NuvioTheme {
                LiquidGlassLibraryPreview(
                    settings = LiquidGlassSurfacesSettings(),
                    selectedSurface = LiquidGlassSurface.LIBRARY,
                    onSelectSurface = {},
                )
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.scheduler.runCurrent()

        compose.onNodeWithText("Cloud").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.scheduler.runCurrent()
        compose.onNodeWithContentDescription("Refresh cloud library").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.scheduler.runCurrent()
        compose.onNodeWithContentDescription("Refresh cloud library").assertIsNotEnabled()

        compose.mainClock.advanceTimeBy(420 + 16)
        compose.mainClock.scheduler.runCurrent()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.scheduler.runCurrent()
        compose.onNodeWithContentDescription("Refresh cloud library").assertIsEnabled()

        restorationTester.emulateSavedInstanceStateRestore()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.scheduler.runCurrent()
        compose.onNodeWithContentDescription("Refresh cloud library").assertIsEnabled()
    }
}
