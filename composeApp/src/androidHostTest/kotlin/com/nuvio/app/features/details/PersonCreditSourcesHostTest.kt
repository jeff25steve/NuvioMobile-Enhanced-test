package com.nuvio.app.features.details

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PersonCreditSourcesHostTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun attributionAppearsOnlyWithVerifiedMazeIdAndLinksExactSource() {
        val personId = mutableStateOf<Int?>(null)
        val opened = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalUriHandler provides object : UriHandler {
                    override fun openUri(uri: String) { opened += uri }
                }) {
                    PersonCreditSources(personId.value)
                }
            }
        }
        compose.onNodeWithText("TVmaze").assertDoesNotExist()
        compose.runOnIdle { personId.value = 123 }
        compose.onNodeWithText("TVmaze").assertIsDisplayed().performClick()
        compose.onNodeWithText("CC BY-SA 4.0").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(
                listOf("https://www.tvmaze.com/people/123", "https://creativecommons.org/licenses/by-sa/4.0/"),
                opened,
            )
        }
    }
}
