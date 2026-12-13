package com.nuvio.app.core.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NuvioShelfSectionHeaderTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun libraryShelfHeaderShowsCountAndInvokesSeeAll() {
        var opened = false
        compose.setContent {
            NuvioTheme {
                Box {
                    NuvioShelfSection(
                        title = "Movies",
                        entries = listOf("Poster"),
                        itemCountLabel = "128 items",
                        viewAllTextLabel = "See All",
                        onViewAllClick = { opened = true },
                    ) { title ->
                        Text(title)
                    }
                }
            }
        }

        compose.onNodeWithText("Movies").assertIsDisplayed()
        compose.onNodeWithText("128 items").assertIsDisplayed()
        compose.onNodeWithText("See All").performClick()
        compose.runOnIdle {
            assertTrue(opened)
        }
    }

    @Test
    fun textSeeAllIsHiddenWhenTheShelfHasNoViewAllAction() {
        compose.setContent {
            NuvioTheme {
                Box {
                    NuvioShelfSection(
                        title = "Series",
                        entries = listOf("Poster"),
                        itemCountLabel = "54 items",
                        viewAllTextLabel = "See All",
                        onViewAllClick = null,
                    ) { title ->
                        Text(title)
                    }
                }
            }
        }

        compose.onNodeWithText("54 items").assertIsDisplayed()
        compose.onAllNodesWithText("See All").assertCountEquals(0)
    }
}
