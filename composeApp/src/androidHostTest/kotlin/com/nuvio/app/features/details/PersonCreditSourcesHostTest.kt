package com.nuvio.app.features.details

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
class PersonCreditSourcesHostTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = "en-rUS-w390dp-h844dp")
    fun phoneAttributionAppearsOnlyWithVerifiedMazeIdAndLinksExactSource() {
        verifyAttribution(wide = false, name = "phone")
    }

    @Test
    @Config(qualifiers = "en-rUS-w1024dp-h768dp")
    fun wideAttributionAppearsOnlyWithVerifiedMazeIdAndLinksExactSource() {
        verifyAttribution(wide = true, name = "wide")
    }

    private fun verifyAttribution(wide: Boolean, name: String) {
        val personId = mutableStateOf<Int?>(null)
        val opened = mutableListOf<String>()
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalUriHandler provides object : UriHandler {
                    override fun openUri(uri: String) { opened += uri }
                }) {
                    val fixture = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag("fixture")
                    if (wide) {
                        Row(fixture.padding(top = 34.dp)) {
                            IdentityFixture(Modifier.width(392.dp))
                            Column(Modifier.weight(1f).padding(start = 40.dp)) {
                                CreditsFixture()
                                PersonCreditSources(personId.value)
                            }
                        }
                    } else {
                        Column(fixture.padding(top = 48.dp)) {
                            IdentityFixture(Modifier.padding(horizontal = 20.dp))
                            Spacer(Modifier.height(24.dp))
                            CreditsFixture(Modifier.padding(horizontal = 20.dp))
                            PersonCreditSources(personId.value, Modifier.padding(horizontal = 12.dp))
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("TVmaze").assertDoesNotExist()
        capture("$name-before")
        compose.runOnIdle { personId.value = 123 }
        compose.onNodeWithText("TVmaze").assertIsDisplayed()
        compose.onNodeWithText("CC BY-SA 4.0").assertIsDisplayed()
        capture("$name-after")
        compose.onNodeWithText("TVmaze").performClick()
        compose.onNodeWithText("CC BY-SA 4.0").performClick()
        compose.runOnIdle {
            assertEquals(
                listOf("https://www.tvmaze.com/people/123", "https://creativecommons.org/licenses/by-sa/4.0/"),
                opened,
            )
        }
    }

    // Synthetic identity/credit context avoids metadata or artwork network access while
    // using the production footer and compact/wide placement geometry.
    @Composable
    private fun IdentityFixture(modifier: Modifier) {
        Column(modifier.padding(12.dp)) {
            Text("Example person", style = MaterialTheme.typography.headlineSmall)
            Text("Actor", style = MaterialTheme.typography.bodyMedium)
        }
    }

    @Composable
    private fun CreditsFixture(modifier: Modifier = Modifier) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Credits", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) { index ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.size(80.dp, 120.dp).background(MaterialTheme.colorScheme.surfaceVariant))
                        Text("Credit ${index + 1}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "person-credit-$name.png").outputStream().use { stream ->
            val image = compose.onNodeWithTag("fixture").captureToImage().asAndroidBitmap()
            check(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }
}
