package com.nuvio.app.features.details.components

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.PosterCardStyleUiState
import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.home.MetaPreview
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DetailRailPosterInteractionTest {
    @get:Rule val compose = createComposeRule()
    private val files = mutableListOf<File>()
    @After fun removeFiles() { files.forEach { it.delete() } }

    private fun localArtwork(): String {
        val file = File.createTempFile("detail-rail-art", ".png", RuntimeEnvironment.getApplication().cacheDir)
        files += file
        val bitmap = Bitmap.createBitmap(20, 12, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(0xFF305080.toInt())
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { bitmap.recycle() }
        return Uri.fromFile(file).toString()
    }

    private fun titleAction(item: MetaPreview) = compose.onNode(
        hasClickAction() and (hasText(item.name) or hasContentDescription(item.name)),
    )

    private fun artworkSample(): Int {
        val bitmap = compose.onNodeWithTag("poster-fixture").captureToImage().asAndroidBitmap()
        return try { bitmap.getPixel(bitmap.width / 2, bitmap.height / 4) } finally { bitmap.recycle() }
    }

    @Test
    fun opensOriginalItemWhileOptionalArtworkIsPendingAndAfterLookupFinishes() {
        val item = MetaPreview(id = "tmdb:123", type = "movie", name = "Fixture title")
        val response = CompletableDeferred<String?>()
        val began = AtomicInteger()
        val opened = mutableListOf<MetaPreview>()
        val owner = MetadataAccessOwner(Any()) { action -> action(); true }
        compose.setContent {
            NuvioTheme {
                Box(Modifier.testTag("poster-fixture")) {
                    DetailRailPoster(
                        item = item, landscape = true,
                        posterCardStyle = PosterCardStyleUiState(), isWatched = true,
                        language = "en", localizedBackdropEnabled = true, owner = owner,
                        onPosterClick = { opened += it },
                        loadLocalizedBackdrop = { _, _, _ -> began.incrementAndGet(); response.await() },
                    )
                }
            }
        }
        compose.waitUntil(5_000) { began.get() == 1 }
        val before = compose.onNodeWithTag("poster-fixture").fetchSemanticsNode().size
        compose.onNodeWithText(item.name).assertIsDisplayed()
        titleAction(item).assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(1, opened.size)
            assertSame(item, opened.single())
            response.complete(null)
        }
        compose.waitForIdle()
        assertEquals(before, compose.onNodeWithTag("poster-fixture").fetchSemanticsNode().size)
        compose.onNodeWithText(item.name).assertIsDisplayed()
        titleAction(item).assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(2, opened.size)
            assertSame(item, opened.last())
            assertEquals(1, began.get())
        }
    }

    @Test
    fun revocationDiscardsLateArtworkWithoutRestartingTheOldOwner() {
        val original = MetaPreview(
            id = "tmdb:123", type = "movie", name = "Fixture title",
            banner = localArtwork(),
        )
        val ownerCurrent = mutableStateOf(true)
        val owner = MetadataAccessOwner(Any()) { action ->
            if (ownerCurrent.value) { action(); true } else false
        }
        val response = CompletableDeferred<String?>()
        val began = AtomicInteger()
        val opened = mutableListOf<MetaPreview>()
        compose.setContent {
            NuvioTheme {
                Box(Modifier.testTag("poster-fixture")) {
                    DetailRailPoster(
                        item = original, landscape = true,
                        posterCardStyle = PosterCardStyleUiState(), isWatched = false,
                        language = "en", localizedBackdropEnabled = ownerCurrent.value,
                        owner = owner, onPosterClick = { opened += it },
                        loadLocalizedBackdrop = { _, _, _ ->
                            began.incrementAndGet()
                            withContext(NonCancellable) { response.await() }
                        },
                    )
                }
            }
        }
        compose.waitUntil(5_000) { began.get() == 1 }
        val fallbackPixel = artworkSample()
        assertNotEquals(0xFF305080.toInt(), fallbackPixel)
        titleAction(original).performClick()
        compose.runOnIdle {
            assertSame(original, opened.single())
            ownerCurrent.value = false
            // Both the original base and late replacement are real local art,
            // but neither may be rendered once the source owner is revoked.
            response.complete(localArtwork())
        }
        compose.waitForIdle()
        compose.onNodeWithText(original.name).assertIsDisplayed()
        assertEquals(fallbackPixel, artworkSample())
        compose.onNode(hasClickAction()).assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, began.get()) }
    }

    @Test
    fun successfulLookupChangesOnlyDisplayedArtworkAndPreservesOriginalClickAndSize() {
        val original = MetaPreview(id = "tmdb:123", type = "movie", name = "Fixture title")
        val response = CompletableDeferred<String?>()
        val owner = MetadataAccessOwner(Any()) { action -> action(); true }
        val opened = mutableListOf<MetaPreview>()
        compose.setContent {
            NuvioTheme {
                Box(Modifier.testTag("poster-fixture")) {
                    DetailRailPoster(
                        item = original, landscape = true,
                        posterCardStyle = PosterCardStyleUiState(), isWatched = false,
                        language = "en", localizedBackdropEnabled = true, owner = owner,
                        onPosterClick = { opened += it },
                        loadLocalizedBackdrop = { _, _, _ -> response.await() },
                    )
                }
            }
        }
        val before = compose.onNodeWithTag("poster-fixture").fetchSemanticsNode().size
        assertNotEquals(0xFF305080.toInt(), artworkSample())
        // Local fixture URL: no remote request. Wait for actual decoded color,
        // not only the image's title semantics shared by the fallback.
        compose.runOnIdle { response.complete(localArtwork()) }
        compose.waitUntil(5_000) { artworkSample() == 0xFF305080.toInt() }
        assertEquals(before, compose.onNodeWithTag("poster-fixture").fetchSemanticsNode().size)
        titleAction(original).assertIsDisplayed().performClick()
        compose.runOnIdle { assertSame(original, opened.single()) }
    }

    @Test
    fun hiddenLabelsStillGiveThePendingArtworkActionItsFullTitle() {
        val item = MetaPreview(id = "tmdb:123", type = "movie", name = "Fixture title")
        val response = CompletableDeferred<String?>()
        val owner = MetadataAccessOwner(Any()) { action -> action(); true }
        val opened = mutableListOf<MetaPreview>()
        compose.setContent {
            NuvioTheme {
                Box(Modifier.testTag("poster-fixture")) {
                    DetailRailPoster(
                        item = item, landscape = true,
                        posterCardStyle = PosterCardStyleUiState(hideLabelsEnabled = true),
                        isWatched = false, language = "en", localizedBackdropEnabled = true,
                        owner = owner, onPosterClick = { opened += it },
                        loadLocalizedBackdrop = { _, _, _ -> response.await() },
                    )
                }
            }
        }
        val before = compose.onNodeWithTag("poster-fixture").fetchSemanticsNode().size
        titleAction(item).assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertSame(item, opened.single())
            response.complete(null)
        }
        compose.waitForIdle()
        assertEquals(before, compose.onNodeWithTag("poster-fixture").fetchSemanticsNode().size)
        titleAction(item).assertIsDisplayed()
    }

}
