package com.nuvio.app.features.home.components

import android.app.Application
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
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
    fun activatingTitleBelowPosterOpensTheSameMediaItem() {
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

        // Assert the title exposes a real click action, then invoke that action directly.
        // This verifies the app callback without depending on Robolectric's touch injection.
        compose.onNodeWithTag("poster_grid_title_${item.id}")
            .assertHasClickAction()
            .performSemanticsAction(SemanticsActions.OnClick)

        compose.runOnIdle {
            assertEquals(item.id, openedId)
        }
    }
}
