package com.nuvio.app.features.search

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w320dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchMediaLinkActionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun rejectedLinkIsOnlyALocalReadableHintWithoutActionOrRawInput() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                MaterialTheme { SearchMediaLinkHint(SearchMediaLinkBlock.Unsupported) }
            }
        }
        compose.onNodeWithText("Unsupported media link. Search by title instead.").assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun oneLargeTextActionExplicitlyOpensTypedIdentityWithoutDisplayingRawUrlOrId() {
        val link = SearchMediaLink("series", "tmdb:123")
        var opened: SearchMediaLink? = null
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, 2f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                MaterialTheme {
                    Column { SearchMediaLinkAction(link, { opened = it }) }
                }
            }
        }
        val action = hasText("Open series details") and hasClickAction() and
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
        assertEquals(1, compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().size)
        val node = compose.onNode(action).assertIsDisplayed()
        assertTrue(node.getUnclippedBoundsInRoot().height >= 56.dp)
        compose.onNodeWithText("tmdb:123", substring = true).assertDoesNotExist()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Details depend on your installed sources.", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse(layouts.single().hasVisualOverflow)
        compose.runOnIdle { assertNull(opened) }
        node.performClick()
        compose.runOnIdle { assertEquals(link, opened) }
    }
}
