package com.nuvio.app.features.details.components

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_IMDB
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TMDB
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TOMATOES
import java.io.File
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DetailAddonRatingVisualTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "en-rUS-w390dp-h844dp")
    fun phoneRevealsAllowedAddonRatingsAndPreservesMdbListPriority() {
        verify(wide = false, name = "phone")
    }

    @Test
    @Config(qualifiers = "en-rUS-w1024dp-h768dp")
    fun tabletRevealsAllowedAddonRatingsAndPreservesMdbListPriority() {
        verify(wide = true, name = "tablet")
    }

    private fun verify(wide: Boolean, name: String) {
        val allowAddon = mutableStateOf(false)
        val activeMdb = mutableStateOf(false)
        val showOverall = mutableStateOf(true)
        val showOverview = mutableStateOf(true)
        val meta = MetaDetails("tt1234567", "movie", "Example film",
            releaseInfo = "2024", runtime = "105 min", imdbRating = "8.5",
            addonRatings = listOf(MetaExternalRating(PROVIDER_IMDB, 7.2),
                MetaExternalRating(PROVIDER_TMDB, 82.0), MetaExternalRating(PROVIDER_TOMATOES, 91.0)),
            externalRatings = listOf(MetaExternalRating(PROVIDER_IMDB, 8.9)))
        val enabled = setOf(PROVIDER_IMDB, PROVIDER_TMDB)
        val order = listOf(PROVIDER_TMDB, PROVIDER_IMDB, PROVIDER_TOMATOES)
        compose.setContent {
            NuvioTheme {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                    .padding(12.dp).testTag("fixture")) {
                    if (wide) {
                        TabletDetailHero(meta, showOverview = showOverview.value, showOverallRatings = showOverall.value,
                            isMdbListActive = activeMdb.value, ratingOrder = order,
                            horizontalPadding = 24.dp, viewportHeight = 320.dp,
                            heroTrailerSourceUrl = null, heroTrailerReady = false, heroTrailerMuted = true,
                            onHeroTrailerMuteToggle = {}, onHeightChanged = {}, actions = null,
                            allowAddonRatings = allowAddon.value, enabledMdbRatingSources = enabled)
                    } else {
                        Text(meta.name, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
                        DetailMetaInfo(meta, showOverallRatings = showOverall.value, isMdbListActive = activeMdb.value,
                            ratingOrder = order, allowAddonRatings = allowAddon.value,
                            enabledMdbRatingSources = enabled)
                    }
                }
            }
        }
        compose.onNodeWithText("8.5").assertIsDisplayed()
        compose.onNodeWithText("82").assertDoesNotExist()
        compose.onNodeWithText("91%").assertDoesNotExist()
        capture("$name-before")
        compose.runOnIdle { allowAddon.value = true }
        compose.onNodeWithText("8.5").assertIsDisplayed()
        compose.onNodeWithText("7.2").assertDoesNotExist()
        compose.onNodeWithText("82").assertIsDisplayed()
        compose.onNodeWithText("91%").assertIsDisplayed()
        assertBefore("82", "91%")
        assertBelow("8.5", "82")
        capture("$name-addon")
        compose.runOnIdle { activeMdb.value = true }
        compose.onNodeWithText("8.9").assertIsDisplayed()
        compose.onNodeWithText("82").assertIsDisplayed()
        compose.onNodeWithText("91%").assertDoesNotExist()
        assertBefore("82", "8.9")
        capture("$name-mdb")
        compose.runOnIdle { showOverall.value = false }
        compose.onNodeWithText("8.9").assertIsDisplayed()
        compose.onNodeWithText("82").assertDoesNotExist()
        if (wide) {
            compose.runOnIdle { showOverview.value = false }
            compose.onNodeWithText("8.9").assertDoesNotExist()
            compose.onNodeWithText("2024").assertDoesNotExist()
        }
    }

    private fun assertBefore(left: String, right: String) {
        val leftBounds = compose.onNodeWithText(left).fetchSemanticsNode().boundsInRoot
        val rightBounds = compose.onNodeWithText(right).fetchSemanticsNode().boundsInRoot
        assertTrue(leftBounds.left < rightBounds.left, "$left should precede $right in the selected rating order")
    }

    private fun assertBelow(upper: String, lower: String) {
        val upperBounds = compose.onNodeWithText(upper).fetchSemanticsNode().boundsInRoot
        val lowerBounds = compose.onNodeWithText(lower).fetchSemanticsNode().boundsInRoot
        assertTrue(lowerBounds.top >= upperBounds.bottom, "$lower should be below $upper, not overlap it")
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "detail-addon-ratings-$name.png").outputStream().use { stream ->
            val image = compose.onNodeWithTag("fixture").captureToImage().asAndroidBitmap()
            check(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }
}
