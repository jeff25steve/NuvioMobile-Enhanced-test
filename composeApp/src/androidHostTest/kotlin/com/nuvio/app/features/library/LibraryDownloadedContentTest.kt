package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LibraryDownloadedContentTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun summaryShowsOfflineCountUnfinishedCountAndDeviceLocation() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxWidth()) {
                    LibraryDownloadedSummary(
                        completedTitleCount = 3,
                        unfinishedTitleCount = 2,
                    )
                }
            }
        }

        compose.onNodeWithText("Offline library").assertExists()
        compose.onNodeWithText("3 ready offline · 2 with unfinished downloads").assertExists()
        compose.onNodeWithText("This device").assertExists()
    }
}
