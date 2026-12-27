package com.nuvio.app.features.details.components

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.CardDepthStyleRepository
import com.nuvio.app.core.ui.CardDepthStyleStorage
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.MetaTrailer
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.features.settings.ThemeSettingsStorage
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h720dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DetailTrailerDescriptionContentTest {
    @get:Rule val compose = createComposeRule()

    @BeforeTest
    fun initializeTheme() {
        ThemeSettingsStorage.initialize(RuntimeEnvironment.getApplication())
        ThemeSettingsRepository.clearLocalState()
        ThemeSettingsRepository.ensureLoaded()
        CardDepthStyleStorage.initialize(RuntimeEnvironment.getApplication())
        CardDepthStyleRepository.clearLocalState()
        CardDepthStyleRepository.ensureLoaded()
    }

    @AfterTest
    fun cleanupTheme() {
        CardDepthStyleRepository.clearLocalState()
        ThemeSettingsRepository.clearLocalState()
    }

    @Test
    fun cardShowsDescriptionAndPreservesYearFallbackWithoutLoadingRemoteArtwork() {
        val described = MetaTrailer(
            id = "first", key = "first", name = "Official trailer", site = "Direct",
            url = "https://example.invalid/first.mp4", description = "First look\nBehind the scenes",
            publishedAt = "2025-06-07",
        )
        val undesc = MetaTrailer(
            id = "second", key = "second", name = "Another trailer", site = "Direct",
            url = "https://example.invalid/second.mp4", publishedAt = "2024-06-07",
        )
        compose.setContent {
            NuvioTheme {
                Column(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    listOf(described, undesc).forEach { trailer ->
                        TrailerCard(
                            trailer = trailer,
                            fallbackThumbnail = null,
                            cardWidth = 200.dp,
                            cornerRadius = 16.dp,
                            titleFontSize = 12.sp,
                            metaFontSize = 10.sp,
                            onClick = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Official trailer").assertIsDisplayed()
        compose.onNodeWithText("First look • Behind the scenes").assertIsDisplayed()
        compose.onNodeWithText("Another trailer").assertIsDisplayed()
        compose.onNodeWithText("2024").assertIsDisplayed()
        captureHostedVisualEvidence()
    }

    private fun captureHostedVisualEvidence() {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "detail-trailer-description.png").outputStream().use { stream ->
            check(compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }
}
