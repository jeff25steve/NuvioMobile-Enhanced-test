package com.nuvio.app.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import android.app.Application

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HomeShelfHeaderLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun shortShelfTitleKeepsViewAllActionAtTrailingInset() {
        assertViewAllTrailingInset(title = "Disney+")
    }

    @Test
    fun longShelfTitleKeepsViewAllActionAtTrailingInset() {
        assertViewAllTrailingInset(title = "Apple TV+ Original Series")
    }

    private fun assertViewAllTrailingInset(title: String) {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.width(360.dp).testTag("shelf_test_parent")) {
                    NuvioShelfSection(
                        title = title,
                        entries = listOf("Poster"),
                        modifier = Modifier.fillMaxWidth(),
                        headerHorizontalPadding = 16.dp,
                        rowContentPadding = PaddingValues(horizontal = 16.dp),
                        onViewAllClick = {},
                        viewAllPillSize = NuvioViewAllPillSize.Compact,
                    ) { entry ->
                        Text(entry)
                    }
                }
            }
        }

        val parentBounds = compose.onNodeWithTag("shelf_test_parent")
            .fetchSemanticsNode().boundsInRoot
        val actionBounds = compose.onNodeWithContentDescription("View All")
            .fetchSemanticsNode().boundsInRoot
        val trailingInset = with(compose.density) { 16.dp.toPx() }
        val expectedRight = parentBounds.right - trailingInset
        assertTrue(
            abs(actionBounds.right - expectedRight) <= 1f,
            "The $title shelf action should stay 16 dp from the parent's trailing edge; actual right=${actionBounds.right}, expected=$expectedRight",
        )
    }
}
