package com.nuvio.app.features.home.components

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
class AccessibleHeroPageIndicatorTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun oneLargeAdjustableControlKeepsAllDirectTapsAndAccessibleActions() {
        val selected = mutableIntStateOf(0)
        show(selected)
        val node = compose.onNodeWithTag("hero-indicator").assertIsDisplayed()
        val bounds = node.fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.height >= with(compose.density) { 48.dp.toPx() } - 1f)
        assertEquals("Featured items", node.fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single())
        assertEquals("Page 1 of 8", node.fetchSemanticsNode().config[SemanticsProperties.StateDescription])

        node.performTouchInput { click(Offset(width * 0.97f, height / 2f)) }
        compose.runOnIdle { assertEquals(7, selected.intValue) }
        assertEquals("Page 8 of 8", node.fetchSemanticsNode().config[SemanticsProperties.StateDescription])

        val actions = node.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Previous", "Next"), actions.map { it.label })
        compose.runOnIdle { assertTrue(actions.last().action()) }
        compose.runOnIdle { assertEquals(0, selected.intValue) }

        node.performSemanticsAction(SemanticsActions.SetProgress) { action -> assertTrue(action(3f)) }
        compose.runOnIdle { assertEquals(3, selected.intValue) }
        assertEquals("Page 4 of 8", node.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
    }

    @Test
    fun mirroredDirectTapsSelectLogicalPagesWithoutChangingPresentationOrder() {
        val selected = mutableIntStateOf(0)
        show(selected, LayoutDirection.Rtl)
        val node = compose.onNodeWithTag("hero-indicator")
        node.performTouchInput { click(Offset(width * 0.03f, height / 2f)) }
        compose.runOnIdle { assertEquals(7, selected.intValue) }
        node.performTouchInput { click(Offset(width * 0.97f, height / 2f)) }
        compose.runOnIdle { assertEquals(0, selected.intValue) }
    }

    @Test
    fun aPillMovingDuringPressDoesNotRetargetAndCancelledPressDoesNotNavigate() {
        val selected = mutableIntStateOf(0)
        show(selected)
        val node = compose.onNodeWithTag("hero-indicator")
        node.performTouchInput { down(Offset(width * 0.243f, height / 2f)) }
        compose.runOnIdle { selected.intValue = 7 }
        // The same physical point is on a different painted dot now.
        node.performTouchInput { up() }
        compose.runOnIdle { assertEquals(0, selected.intValue) }

        compose.runOnIdle { selected.intValue = 7 }
        node.performTouchInput { down(Offset(width * 0.03f, height / 2f)) }
        node.performTouchInput { cancel() }
        compose.runOnIdle { assertEquals(7, selected.intValue) }
    }

    @Test
    fun reducedMotionUsesTheSameSettledFrameForVisualsAndPhysicalTaps() {
        val selected = mutableIntStateOf(0)
        // The animated pager reports a different page; reduced motion uses the
        // settled selection for both drawing and hit testing.
        show(selected, framePage = { 7 }, reduceMotion = true)
        val node = compose.onNodeWithTag("hero-indicator")
        node.performTouchInput { click(Offset(width * (44f / 144f), height / 2f)) }
        compose.runOnIdle { assertEquals(1, selected.intValue) }
    }

    private fun show(
        selected: androidx.compose.runtime.MutableIntState,
        direction: LayoutDirection = LayoutDirection.Ltr,
        framePage: () -> Int = { selected.intValue },
        reduceMotion: Boolean = false,
    ) {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    AccessibleHeroPageIndicator(
                        itemCount = 8,
                        selectedIndex = selected.intValue,
                        currentPage = framePage,
                        currentOffset = { 0f },
                        contentLabel = "Featured items",
                        positionLabel = "Page ${selected.intValue + 1} of 8",
                        previousLabel = "Previous",
                        nextLabel = "Next",
                        onSelect = { selected.intValue = it },
                        modifier = Modifier.testTag("hero-indicator"),
                        reduceMotion = reduceMotion,
                    )
                }
            }
        }
    }
}
