package com.nuvio.app.features.home

import android.app.Application
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.systemReduceMotionEnabled
import com.nuvio.app.features.home.components.HomeHeroSection
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertFalse

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
class HomeHeroLiveMotionPreferenceTest {
    private val scale = mutableFloatStateOf(1f)
    private val motionDurationScale = object : MotionDurationScale {
        override val scaleFactor: Float get() = scale.floatValue
    }

    @get:Rule
    val compose = createComposeRule(effectContext = motionDurationScale)

    @Test
    fun liveScaleChangesPauseAndRearmDwellWithoutDisablingManualSelection() {
        // The injected Compose scale is the only changing input; the platform
        // fallback must not itself suppress normal cycling in this fixture.
        assertFalse(systemReduceMotionEnabled)
        val items = List(8) { index ->
            MetaPreview(id = "hero-$index", type = "movie", name = "Hero $index")
        }
        compose.setContent {
            MaterialTheme {
                HomeHeroSection(
                    items = items,
                    modifier = Modifier.width(390.dp).testTag("hero"),
                    trailerPlaybackEnabled = false,
                )
            }
        }
        fun assertSelected(index: Int) {
            compose.onNodeWithContentDescription("Featured titles").assert(
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "${index + 1} of 8"),
            )
            compose.onNodeWithText("Hero $index").assertIsDisplayed()
        }
        fun commitFrame() {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        fun setScale(value: Float) {
            compose.runOnIdle { scale.floatValue = value }
            commitFrame()
        }

        assertSelected(0)
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(7_500L)
        setScale(0f)
        compose.mainClock.advanceTimeBy(10_000L)
        assertSelected(0)

        // A nonzero scale is not a request to disable carousel movement.
        // Re-enable while completely idle, without a feed/route/touch update.
        setScale(0.5f)
        compose.mainClock.advanceTimeBy(7_000L)
        assertSelected(0)
        compose.mainClock.advanceTimeBy(2_000L)
        assertSelected(1)

        setScale(0f)
        val hero = compose.onNodeWithTag("hero")
        hero.performTouchInput {
            swipe(Offset(width * 0.8f, height * 0.2f), Offset(width * 0.2f, height * 0.2f))
        }
        commitFrame()
        compose.mainClock.advanceTimeBy(500L)
        assertSelected(2)

        // A newly enabled animation scale must not trump an ongoing
        // touch hold, and a cancellation must release the dwell normally.
        hero.performTouchInput { down(Offset(width * 0.5f, height * 0.2f)) }
        commitFrame()
        setScale(1f)
        compose.mainClock.advanceTimeBy(10_000L)
        assertSelected(2)
        hero.performTouchInput { cancel() }
        commitFrame()
        compose.mainClock.advanceTimeBy(7_000L)
        assertSelected(2)
        compose.mainClock.advanceTimeBy(2_000L)
        assertSelected(3)
    }
}
