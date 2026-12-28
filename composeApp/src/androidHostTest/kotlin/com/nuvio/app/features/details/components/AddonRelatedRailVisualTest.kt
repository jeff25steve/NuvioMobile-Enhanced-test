package com.nuvio.app.features.details.components

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.CardDepthStyleRepository
import com.nuvio.app.core.ui.CardDepthStyleStorage
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.PosterCardStyleRepository
import com.nuvio.app.core.ui.PosterCardStyleStorage
import com.nuvio.app.features.details.MoreLikeThisSource
import com.nuvio.app.features.details.canOpenExactAddonRelatedCard
import com.nuvio.app.features.details.shouldOfferRelatedViewAll
import com.nuvio.app.features.details.shouldShowRelatedRail
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.features.settings.ThemeSettingsStorage
import java.io.File
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AddonRelatedRailVisualTest {
    @get:Rule val compose = createComposeRule()

    @BeforeTest
    fun initializeThemeAndPosterStyle() {
        val app = RuntimeEnvironment.getApplication()
        ThemeSettingsStorage.initialize(app)
        ThemeSettingsRepository.clearLocalState()
        ThemeSettingsRepository.ensureLoaded()
        PosterCardStyleStorage.initialize(app)
        PosterCardStyleRepository.clearLocalState()
        PosterCardStyleRepository.ensureLoaded()
        PosterCardStyleRepository.setHideLabelsEnabled(false)
        CardDepthStyleStorage.initialize(app)
        CardDepthStyleRepository.clearLocalState()
        CardDepthStyleRepository.ensureLoaded()
    }

    @AfterTest
    fun cleanupThemeAndPosterStyle() {
        CardDepthStyleRepository.clearLocalState()
        PosterCardStyleRepository.clearLocalState()
        ThemeSettingsRepository.clearLocalState()
    }

    @Test
    @Config(qualifiers = "en-rUS-w390dp-h844dp")
    fun phoneCurrentAddonRailOpensExactPinnedCardWithoutViewAll() = verify("phone")

    @Test
    @Config(qualifiers = "en-rUS-w1024dp-h768dp")
    fun tabletAddonRailDisappearsWhenCurrentPermissionRetired() = verify("tablet")

    private fun verify(name: String) {
        val current = mutableStateOf(false)
        val movie = MetaPreview("tmdb:123", "movie", "Related movie", posterShape = PosterShape.Landscape,
            preferredMetaProviderKey = "verified-provider")
        val show = MetaPreview("tmdb:123", "series", "Related series", posterShape = PosterShape.Landscape,
            preferredMetaProviderKey = "verified-provider")
        val items = listOf(movie, show)
        val opened = mutableListOf<MetaPreview>()
        var pages = 0

        compose.setContent {
            NuvioTheme {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                    .padding(16.dp).testTag("fixture")) {
                    Text("Example film", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
                    Spacer(Modifier.height(16.dp))
                    if (shouldShowRelatedRail(MoreLikeThisSource.ADDON, items.isNotEmpty(), current.value)) {
                        DetailPosterRailSection(
                            title = "More Like This",
                            items = items,
                            watchedKeys = emptySet(),
                            sourceLabel = null,
                            onViewAllClick = if (shouldOfferRelatedViewAll(MoreLikeThisSource.ADDON, true)) { { pages++ } } else null,
                            onPosterClick = { card ->
                                if (canOpenExactAddonRelatedCard(items, card) { current.value }) opened += card
                            },
                            allowLocalizedBackdrop = false,
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("More Like This").assertDoesNotExist()
        capture("$name-before")
        compose.runOnIdle { current.value = true }
        compose.onNodeWithText("More Like This").assertIsDisplayed()
        val movieLabel = compose.onNodeWithText("Related movie").assertIsDisplayed()
        compose.onNodeWithContentDescription("View All", ignoreCase = true).assertDoesNotExist()
        // The title below a NuvioPosterCard is not its click target. Identify the
        // actual artwork Box immediately above this exact label, and touch it.
        val labelBounds = movieLabel.fetchSemanticsNode().boundsInRoot
        val artworkNodes = compose.onAllNodes(hasClickAction())
        val movieArtwork = artworkNodes.fetchSemanticsNodes().withIndex().single { (_, node) ->
            val bounds = node.boundsInRoot
            bounds.left <= labelBounds.center.x && bounds.right >= labelBounds.center.x &&
                bounds.bottom <= labelBounds.top
        }.index
        capture("$name-after")
        artworkNodes[movieArtwork].assertIsDisplayed().performTouchInput { click(center) }
        compose.runOnIdle {
            assertEquals(1, opened.size)
            assertSame(movie, opened.single())
            assertEquals("verified-provider", opened.single().preferredMetaProviderKey)
            assertEquals(0, pages)
            current.value = false
        }
        compose.onNodeWithText("More Like This").assertDoesNotExist()
        compose.onNodeWithText("Related movie").assertDoesNotExist()
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "addon-related-rail-$name.png").outputStream().use { stream ->
            val image = compose.onNodeWithTag("fixture").captureToImage().asAndroidBitmap()
            check(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }
}
