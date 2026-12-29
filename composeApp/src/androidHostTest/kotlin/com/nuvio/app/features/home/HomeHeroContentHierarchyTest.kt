package com.nuvio.app.features.home

import android.app.Application
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.home.components.HomeHeroSection
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h844dp")
class HomeHeroContentHierarchyTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun synopsisHydrationDoesNotMoveTitleOrClutterHomeAndDetailsRemainReachable() {
        var item by mutableStateOf(
            MetaPreview(id = "hero-hierarchy", type = "movie", name = "Cinematic Hero",
                genres = listOf("Action"))
        )
        var opened: String? = null
        compose.setContent {
            MaterialTheme {
                HomeHeroSection(items = listOf(item), modifier = Modifier.width(390.dp),
                    onItemClick = { opened = it.id })
            }
        }
        val title = compose.onNodeWithText("Cinematic Hero").assertIsDisplayed()
        compose.onNodeWithText("Action").assertIsDisplayed()
        val before = title.fetchSemanticsNode().boundsInRoot
        compose.runOnIdle {
            item = item.copy(description = "This synopsis belongs in Details, not the Home carousel.")
        }
        compose.waitForIdle()
        compose.onNodeWithText("This synopsis belongs in Details, not the Home carousel.").assertDoesNotExist()
        val after = title.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(before, after)
        title.performClick()
        compose.runOnIdle { assertEquals("hero-hierarchy", opened) }
    }
}
