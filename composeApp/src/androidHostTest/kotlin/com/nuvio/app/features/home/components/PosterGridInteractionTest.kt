package com.nuvio.app.features.home.components

import android.app.Application
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.home.MetaPreview
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PosterGridInteractionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun tappingTitleBelowPosterOpensTheSameMediaItem() {
        val item = MetaPreview(
            id = "tt-title-tap",
            type = "movie",
            name = "A title beneath its poster",
            poster = null,
        )
        var openedId: String? = null

        compose.setContent {
            NuvioTheme {
                PosterGridRow(
                    items = listOf(item),
                    columns = 1,
                    onPosterClick = { openedId = it.id },
                )
            }
        }

        compose.onAllNodesWithText(item.name)
            .onLast()
            .assert(hasClickAction())
            .performClick()

        compose.runOnIdle {
            assertEquals(item.id, openedId)
        }
    }
}
