package com.nuvio.app.features.search

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w320dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecentCatalogMatchesSectionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun compactMatchListOpensExactRouteAndDoesNotClutterEmptySearch() {
        val matches = (1..6).map { index ->
            MetaPreview(id = "movie-$index", type = "movie", name = "Example $index",
                releaseInfo = "2024", catalogMetaProviderKey = "provider-$index")
        }
        val visible = mutableStateOf(matches)
        var opened: MetaPreview? = null
        compose.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RecentCatalogMatchesSection(visible.value, { opened = it })
                    if (visible.value.isNotEmpty()) SearchProviderResultsHeading()
                }
            }
        }
        val header = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        compose.onNode(hasText("Recently loaded matches") and header).assertIsDisplayed()
        compose.onNode(hasText("Provider search") and header).assertIsDisplayed()
        compose.onNodeWithText("Example 4").assertDoesNotExist()
        compose.onNode(hasText("Example 3") and hasClickAction()).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(matches[2], opened) }
        compose.runOnIdle { visible.value = emptyList() }
        compose.onNodeWithText("Example 3").assertDoesNotExist()
        compose.onNodeWithText("Recently loaded matches").assertDoesNotExist()
        compose.onNodeWithText("Provider search").assertDoesNotExist()
    }

    @Test
    fun largeTextPreservesOneReadableActionAndMinimumTarget() {
        val title = "A remarkably long film title that must wrap naturally on a compact phone"
        val item = MetaPreview(id = "series-1", type = "series", name = title,
            releaseInfo = "2024", catalogMetaProviderKey = "exact-provider")
        var opened: MetaPreview? = null
        var pxPerDp = 1f
        compose.setContent {
            val density = LocalDensity.current
            pxPerDp = density.density
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                MaterialTheme {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        RecentCatalogMatchesSection(listOf(item), { opened = it })
                    }
                }
            }
        }
        val action = hasText(title) and hasClickAction()
        assertEquals(1, compose.onAllNodes(action).fetchSemanticsNodes().size)
        val node = compose.onNode(action).performScrollTo().assertIsDisplayed()
        assertTrue(node.fetchSemanticsNode().boundsInRoot.height >= 56f * pxPerDp)
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(title, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertTrue(layout.lineCount > 3)
        assertTrue(!layout.didOverflowHeight && !layout.didOverflowWidth)
        node.performClick()
        compose.runOnIdle { assertEquals(item, opened) }
    }
}
