package com.nuvio.app.features.home.components

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.home.HomeHeroStyle
import com.nuvio.app.features.home.MetaPreview
import java.io.File
import org.junit.After
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeHeroAccessibleTitleTest {
    @get:Rule val compose = createComposeRule()
    private var artworkFile: File? = null

    @After
    fun cleanup() { artworkFile?.delete() }

    @Test
    fun fullBleedHasOneNamedTitleActionAfterArtworkLoads() {
        var opened: String? = null
        show(HomeHeroStyle.FULL_BLEED) { opened = it.id }
        awaitDecodedArtwork()
        val title = hasText(TITLE) or hasContentDescription(TITLE)
        assertEquals(1, compose.onAllNodes(title).fetchSemanticsNodes().size)
        compose.onNode(title and hasClickAction()).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("synthetic", opened) }
    }

    @Test
    fun cardHasOneNamedTitleActionAfterArtworkLoads() {
        var opened: String? = null
        show(HomeHeroStyle.CARD) { opened = it.id }
        awaitDecodedArtwork()
        val title = hasText(TITLE) or hasContentDescription(TITLE)
        assertEquals(1, compose.onAllNodes(title).fetchSemanticsNodes().size)
        compose.onNode(title and hasClickAction()).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("synthetic", opened) }
    }

    @Test
    fun cardWithoutNavigationStillExposesItsTitle() {
        show(HomeHeroStyle.CARD, null)
        awaitDecodedArtwork()
        val title = hasText(TITLE) or hasContentDescription(TITLE)
        assertEquals(1, compose.onAllNodes(title).fetchSemanticsNodes().size)
        compose.onNode(title).assertIsDisplayed()
    }

    private fun show(style: HomeHeroStyle, onClick: ((MetaPreview) -> Unit)?) {
        val artwork = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
        val file = File.createTempFile("accessible-hero-", ".png", RuntimeEnvironment.getApplication().cacheDir)
        artworkFile = file
        try {
            artwork.eraseColor(Color.rgb(20, 180, 90))
            file.outputStream().use { check(artwork.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { artwork.recycle() }
        val url = Uri.fromFile(file).toString()
        compose.setContent {
            MaterialTheme {
                HomeHeroSection(
                    items = listOf(MetaPreview(id = "synthetic", type = "movie", name = TITLE, poster = url, banner = url)),
                    viewportHeight = 844.dp, mobileBelowSectionHeightHint = 120.dp, heroStyle = style,
                    trailerPlaybackEnabled = false, onItemClick = onClick,
                    modifier = Modifier.testTag(HERO),
                )
            }
        }
        compose.onNodeWithTag(HERO).assertIsDisplayed()
    }

    private fun awaitDecodedArtwork() {
        // The known green synthetic bitmap must actually render. A title
        // fallback during loading would not prove its duplicate image label gone.
        compose.waitUntil(timeoutMillis = 10_000) {
            val bitmap = compose.onNodeWithTag(HERO).captureToImage().asAndroidBitmap()
            try {
                listOf(0.25f, 0.5f, 0.75f).any { x ->
                    listOf(0.15f, 0.25f, 0.4f).any { y ->
                        val pixel = bitmap.getPixel((bitmap.width * x).toInt(), (bitmap.height * y).toInt())
                        Color.green(pixel) - Color.red(pixel) > 40 && Color.green(pixel) - Color.blue(pixel) > 30
                    }
                }
            } finally { bitmap.recycle() }
        }
    }

    private companion object {
        const val HERO = "accessible-hero"
        const val TITLE = "Synthetic accessible feature"
    }
}
