package com.nuvio.app.features.details.components

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.MetaDetails
import java.io.File
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w1024dp-h768dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabletDetailCrewVisualTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun tabletShowsBothCrewRolesIndependentlyAndRespectsOverviewSetting() {
        val meta = mutableStateOf(MetaDetails("tt1234567", "movie", "Example film",
            director = listOf("Director One")))
        val showOverview = mutableStateOf(true)
        compose.setContent {
            NuvioTheme {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag("fixture")) {
                    TabletDetailHero(meta.value, showOverview = showOverview.value,
                        showOverallRatings = true, isMdbListActive = false,
                        horizontalPadding = 24.dp, viewportHeight = 320.dp,
                        heroTrailerSourceUrl = null, heroTrailerReady = false, heroTrailerMuted = true,
                        onHeroTrailerMuteToggle = {}, onHeightChanged = {}, actions = null)
                }
            }
        }
        compose.onNodeWithText("Director One").assertIsDisplayed()
        compose.onNodeWithText("Writer One, Writer Two").assertDoesNotExist()
        capture("director-only")
        compose.runOnIdle { meta.value = meta.value.copy(writer = listOf("Writer One", "Writer Two")) }
        compose.onNodeWithText("Director One").assertIsDisplayed()
        compose.onNodeWithText("Writer One, Writer Two").assertIsDisplayed()
        capture("both")
        compose.runOnIdle { meta.value = meta.value.copy(director = emptyList()) }
        compose.onNodeWithText("Director One").assertDoesNotExist()
        compose.onNodeWithText("Writer One, Writer Two").assertIsDisplayed()
        compose.runOnIdle { showOverview.value = false }
        compose.onNodeWithText("Writer One, Writer Two").assertDoesNotExist()
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "tablet-detail-crew-$name.png").outputStream().use { stream ->
            val image = compose.onNodeWithTag("fixture").captureToImage().asAndroidBitmap()
            check(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }
}
