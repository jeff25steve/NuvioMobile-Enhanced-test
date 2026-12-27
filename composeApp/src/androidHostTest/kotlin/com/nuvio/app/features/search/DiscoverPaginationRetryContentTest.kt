package com.nuvio.app.features.search

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.PosterCardStyleRepository
import com.nuvio.app.core.ui.PosterCardStyleStorage
import com.nuvio.app.features.home.MetaPreview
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
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h720dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DiscoverPaginationRetryContentTest {
    @get:Rule val compose = createComposeRule()

    @BeforeTest
    fun initializeTheme() {
        ThemeSettingsStorage.initialize(RuntimeEnvironment.getApplication())
        ThemeSettingsRepository.clearLocalState()
        ThemeSettingsRepository.ensureLoaded()
        PosterCardStyleStorage.initialize(RuntimeEnvironment.getApplication())
        PosterCardStyleRepository.clearLocalState()
        PosterCardStyleRepository.ensureLoaded()
        PosterCardStyleRepository.setHideLabelsEnabled(false)
    }

    @AfterTest
    fun cleanupTheme() {
        PosterCardStyleRepository.clearLocalState()
        ThemeSettingsRepository.clearLocalState()
    }

    @Test
    fun retainedPosterAndExplicitRetryAreBothVisibleAfterPageFailure() {
        val poster = MetaPreview("fixture-title", "movie", "Retained title")
        val state = DiscoverUiState(items = listOf(poster), nextSkip = 40, isLoading = true)
            .withPageFailure(reset = false, requestedSkip = 40, message = "Synthetic request interrupted")
        var retries = 0

        compose.setContent {
            NuvioTheme {
                LazyColumn(Modifier.fillMaxSize()) {
                    discoverContent(
                        state = state,
                        isSourceLoading = false,
                        columns = 3,
                        networkCondition = NetworkCondition.Online,
                        onTypeSelected = {},
                        onCatalogSelected = {},
                        onGenreSelected = {},
                        onRetry = { retries++ },
                        onPosterClick = {},
                    )
                }
            }
        }

        compose.onNodeWithTag("poster_grid_title_${poster.id}").assertIsDisplayed()
        compose.onNodeWithText("Retry").assertIsDisplayed()
        captureHostedVisualEvidence()
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    private fun captureHostedVisualEvidence() {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "discover-pagination-retry.png").outputStream().use { stream ->
            check(compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }
}
