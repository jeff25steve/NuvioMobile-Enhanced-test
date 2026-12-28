package com.nuvio.app.features.details.components

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DetailSupplementalFactsVisualTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "en-rUS-w390dp-h844dp")
    fun phoneRevealsAllSuppliedGenresAwardsAndExplicitSafeWebsite() {
        verify(wide = false, name = "phone")
    }

    @Test
    @Config(qualifiers = "en-rUS-w1024dp-h768dp")
    fun tabletShowsSupplementalFactsAndDoesNotAutomaticallyOpenWebsite() {
        verify(wide = true, name = "tablet")
    }

    private fun verify(wide: Boolean, name: String) {
        val safeWebsite = "https://example.org/title"
        val genreNames = listOf("Drama", "Science Fiction", "Crime", "Mystery", "Thriller", "Adventure")
        val genres = genreNames.joinToString(" • ")
        val awards = "Two major awards and five nominations worldwide. " +
            "Audience recognition across several independent film festivals. " +
            "Additional verified award nomination information supplied by the selected provider."
        val base = MetaDetails("tt1234567", "movie", "Example film", releaseInfo = "2024")
        val meta = mutableStateOf(base)
        val showWebsite = mutableStateOf(true)
        val canOpenWebsite = mutableStateOf(true)
        val opened = mutableListOf<String>()
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalUriHandler provides object : UriHandler {
                    override fun openUri(uri: String) { opened += uri }
                }) {
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                        .padding(if (wide) 32.dp else 16.dp).verticalScroll(rememberScrollState()).testTag("fixture")) {
                        DetailAdditionalInfoSection(meta.value, showWebsite = showWebsite.value,
                            canOpenWebsite = { canOpenWebsite.value })
                    }
                }
            }
        }
        compose.onNodeWithText("Genre").assertDoesNotExist()
        compose.onNodeWithText("Awards").assertDoesNotExist()
        compose.onNodeWithText("Website").assertDoesNotExist()
        capture("$name-before")
        compose.runOnIdle {
            meta.value = base.copy(genres = genreNames, awards = awards, website = safeWebsite)
        }
        compose.onNodeWithText("Genre").assertIsDisplayed()
        compose.onNodeWithText(genres).assertIsDisplayed()
        compose.onNodeWithText("Awards").assertIsDisplayed()
        compose.onNodeWithText(awards).assertIsDisplayed()
        compose.onNodeWithText("Website").assertIsDisplayed()
        compose.onNodeWithText("example.org").assertIsDisplayed()
        compose.runOnIdle { assertEquals(emptyList(), opened) }
        capture("$name-after")
        compose.onNodeWithText("example.org").performClick()
        compose.runOnIdle { assertEquals(listOf(safeWebsite), opened) }
        compose.runOnIdle { canOpenWebsite.value = false }
        compose.onNodeWithText("example.org").performClick()
        compose.runOnIdle { assertEquals(listOf(safeWebsite), opened) }
        compose.runOnIdle { showWebsite.value = false }
        compose.onNodeWithText("Website").assertDoesNotExist()
        compose.runOnIdle { showWebsite.value = true }
        if (!wide) {
            compose.onNodeWithText(awards).performClick()
            compose.onNodeWithText("Show Less").assertIsDisplayed()
            capture("$name-expanded")
        }
        compose.runOnIdle { meta.value = base.copy(website = "https://user:password@example.org/title") }
        compose.onNodeWithText("Website").assertDoesNotExist()
        compose.onNodeWithText("example.org").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(safeWebsite), opened) }
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "detail-supplemental-$name.png").outputStream().use { stream ->
            val image = compose.onNodeWithTag("fixture").captureToImage().asAndroidBitmap()
            check(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }
}
