package com.nuvio.app.features.catalog

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.CardDepthStyleRepository
import com.nuvio.app.core.ui.CardDepthStyleStorage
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
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h720dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CatalogPaginationRetryContentTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var originalLocale: Locale

    @BeforeTest
    fun initializeTheme() {
        originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
        ThemeSettingsStorage.initialize(RuntimeEnvironment.getApplication())
        ThemeSettingsRepository.clearLocalState()
        ThemeSettingsRepository.ensureLoaded()
        PosterCardStyleStorage.initialize(RuntimeEnvironment.getApplication())
        PosterCardStyleRepository.clearLocalState()
        PosterCardStyleRepository.ensureLoaded()
        PosterCardStyleRepository.setHideLabelsEnabled(false)
        CardDepthStyleStorage.initialize(RuntimeEnvironment.getApplication())
        CardDepthStyleRepository.clearLocalState()
        CardDepthStyleRepository.ensureLoaded()
    }

    @AfterTest
    fun cleanupTheme() {
        CardDepthStyleRepository.clearLocalState()
        PosterCardStyleRepository.clearLocalState()
        ThemeSettingsRepository.clearLocalState()
        Locale.setDefault(originalLocale)
    }

    @Test
    fun retainedProductionTileAndExplicitRetryFooterAreBothVisibleAfterContinuationFailure() {
        val poster = MetaPreview("fixture-title", "movie", "Retained title")
        val failure = CatalogUiState(
            items = listOf(poster),
            nextSkip = 40,
            errorMessage = "Could not load catalog",
        )
        // Exact old failure-state projection: loaded items are retained but the
        // cursor is erased, so the existing nonempty grid has no recovery footer.
        var state by mutableStateOf(failure.copy(nextSkip = null))
        var retries = 0

        compose.setContent {
            NuvioTheme {
                LazyVerticalGrid(columns = GridCells.Fixed(3), modifier = Modifier.fillMaxSize()) {
                    items(state.items, key = { it.id }, contentType = { "poster" }) { item ->
                        CatalogPosterTile(item, cornerRadiusDp = 12, hideLabels = false, isWatched = false)
                    }
                    catalogPaginationFooter(state, NetworkCondition.Online) { retries++ }
                }
            }
        }

        compose.onNodeWithText("Retained title").assertIsDisplayed()
        compose.onNodeWithText("Retry").assertDoesNotExist()
        captureHostedVisualEvidence("catalog-pagination-before.png")

        compose.runOnIdle { state = failure }
        compose.onNodeWithText("Retained title").assertIsDisplayed()
        compose.onNodeWithText("Retry").assertIsDisplayed()
        captureHostedVisualEvidence("catalog-pagination-after.png")
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    private fun captureHostedVisualEvidence(filename: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, filename).outputStream().use { stream ->
            check(compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }
}
