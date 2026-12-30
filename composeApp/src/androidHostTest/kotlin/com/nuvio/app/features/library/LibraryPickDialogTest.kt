package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w393dp-h852dp-port")
class LibraryPickDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun anotherPickNeverOpensDetailsAndConfirmOpensOnlyChosenTitle() {
        val one = LibraryItem("one", "movie", "First saved title", savedAtEpochMs = 1)
        val two = LibraryItem("two", "series", "Second saved title", savedAtEpochMs = 1)
        val batch = LibraryPickBatch(listOf(one, two)) { true }
        val visible = mutableStateOf(true)
        val opened = mutableListOf<LibraryItem>()
        compose.setContent {
            NuvioTheme {
                if (visible.value) LibraryPickDialog(batch, { opened.add(it) }, { visible.value = false })
            }
        }
        compose.onNodeWithText("First saved title").assertIsDisplayed()
        compose.onNodeWithTag("library_pick_another").performClick()
        compose.onNodeWithText("Second saved title").assertIsDisplayed()
        compose.onNodeWithTag("library_pick_another").assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList(), opened) }
        compose.onNodeWithTag("library_pick_open").performClick()
        compose.runOnIdle { assertEquals(listOf(two), opened) }
        compose.onNodeWithTag("library_pick_dialog").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-port")
    fun largeTextDialogKeepsExplicitActionsAndRejectsRetiredScope() {
        val item = LibraryItem("one", "movie", "A long saved title that needs multiple lines on small phones", savedAtEpochMs = 1)
        var current = true
        val batch = LibraryPickBatch(listOf(item)) { current }
        val visible = mutableStateOf(true)
        val opened = mutableListOf<LibraryItem>()
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    if (visible.value) LibraryPickDialog(batch, { opened.add(it) }, { visible.value = false })
                }
            }
        }
        compose.onNodeWithTag("library_pick_open").assertIsDisplayed()
        compose.onNodeWithText("Close").assertIsDisplayed()
        compose.runOnIdle { current = false }
        compose.onNodeWithTag("library_pick_open").performClick()
        compose.runOnIdle { assertEquals(emptyList(), opened) }
        compose.onNodeWithTag("library_pick_dialog").assertDoesNotExist()
    }
}
