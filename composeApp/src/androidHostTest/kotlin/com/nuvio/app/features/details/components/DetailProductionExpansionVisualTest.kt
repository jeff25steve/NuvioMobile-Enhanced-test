package com.nuvio.app.features.details.components

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.MetaCompany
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
class DetailProductionExpansionVisualTest {
    @get:Rule val compose = createComposeRule()

    private val companies = List(15) { n -> MetaCompany("Studio ${n + 1}", tmdbId = n + 101, wikiId = "Q${n + 1}") }
    private val networks = List(12) { n -> MetaCompany("Network ${n + 1}", tmdbId = n + 201, wikiId = "Q${n + 101}") }
    private val meta = mutableStateOf(MetaDetails("tt1234567", "series", "Example", productionCompanies = companies, networks = networks))
    private var clicked: Pair<MetaCompany, String>? = null

    @Test
    @Config(qualifiers = "en-rUS-w390dp-h844dp")
    fun phoneRevealsAllCompaniesAndNetworksWithExactOriginalClickIdentity() {
        show()
        compose.onNodeWithText("Studio 1").assertIsDisplayed()
        compose.onNodeWithText("Network 1").assertIsDisplayed()
        compose.onNodeWithText("Studio 7").assertDoesNotExist()
        compose.onNodeWithText("Network 7").assertDoesNotExist()
        capture("phone-compact")

        compose.onNodeWithTag("production-more-company").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Studio 7").assertIsDisplayed()
        compose.onNodeWithTag("production-overflow-company").performScrollToIndex(8)
        compose.onNodeWithText("Studio 15").performClick()
        compose.runOnIdle { assertEquals(companies.last() to "company", clicked) }
        capture("phone-company-expanded")
        compose.onNodeWithTag("production-more-company").performClick()
        compose.onNodeWithText("Studio 7").assertDoesNotExist()

        compose.onNodeWithTag("production-more-network").performClick()
        compose.onNodeWithTag("production-overflow-network").performScrollToIndex(5)
        compose.onNodeWithText("Network 12").performClick()
        compose.runOnIdle { assertEquals(networks.last() to "network", clicked) }
        capture("phone-network-expanded")
    }

    @Test
    @Config(qualifiers = "en-rUS-w768dp-h1024dp")
    fun tabletExpansionIsIndependentAndResetsForAnotherDetailIdentity() {
        show()
        compose.onNodeWithTag("production-more-network").performClick()
        compose.onNodeWithText("Network 7").assertIsDisplayed()
        compose.onNodeWithText("Studio 7").assertDoesNotExist()
        capture("tablet-expanded")

        compose.runOnIdle { meta.value = meta.value.copy(id = "tt7654321") }
        compose.onNodeWithText("Network 7").assertDoesNotExist()
        compose.onNodeWithTag("production-overflow-network").assertDoesNotExist()
        compose.onNodeWithTag("production-more-company").assertIsDisplayed()
        capture("tablet-new-detail")
    }

    private fun show() {
        compose.setContent {
            NuvioTheme {
                Column(Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).testTag("fixture")) {
                    DetailProductionSection(meta.value, onCompanyClick = { company, kind -> clicked = company to kind })
                }
            }
        }
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "production-$name.png").outputStream().use { stream ->
            val image = compose.onNodeWithTag("fixture").captureToImage().asAndroidBitmap()
            check(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }
}
