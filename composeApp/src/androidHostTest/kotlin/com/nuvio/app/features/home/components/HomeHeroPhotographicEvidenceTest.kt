package com.nuvio.app.features.home.components

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.BackdropFocusCache
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.home.HomeHeroStyle
import com.nuvio.app.features.home.MetaPreview
import java.io.File
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Real, attributed CC0 photographic fixtures using the app's actual Home hero,
 * typography, and local image loader. These are photos, not movie artwork:
 * their names/facts are solely illustrative fixture content. No remote URL,
 * provider, account, trailer, AI image or private user screenshot is involved.
 * The captures qualify visual composition, not physical-device performance.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeHeroPhotographicEvidenceTest {
    @get:Rule val compose = createComposeRule()
    private val files = mutableListOf<File>()
    private var opened: String? = null

    @After
    fun removeFixtureCopies() { files.forEach { it.delete() } }

    @Test
    fun nightStreetBackdropPreservesTheSceneAndReadableHomeHierarchy() {
        val tokyo = localPhoto("tokyo.jpg", TOKYO_SHA256)
        val bright = localPhoto("bright.jpg", BRIGHT_SHA256)
        val first = series("night", "Tokyo street study").copy(banner = tokyo)
        val second = series("bright", "Window portrait study").copy(banner = bright)
        show(listOf(first, second), 390, 844, HomeHeroStyle.FULL_BLEED)
        awaitSettledPhoto(tokyo, "night-street-phone390")
        assertFacts()
        assertTitleOpens(first)
        compose.onNodeWithText(second.name).assertDoesNotExist()
        assertFirstShelf()
    }

    @Test
    @Config(qualifiers = "en-rUS-w430dp-h932dp")
    fun brightPortraitBackdropPreservesReadableMetadataAndTitleAction() {
        val bright = localPhoto("bright.jpg", BRIGHT_SHA256)
        val tokyo = localPhoto("tokyo.jpg", TOKYO_SHA256)
        val first = series("bright", "Window portrait study").copy(banner = bright)
        val second = series("night", "Tokyo street study").copy(banner = tokyo)
        show(listOf(first, second), 430, 932, HomeHeroStyle.FULL_BLEED)
        awaitSettledPhoto(bright, "bright-profile-phone430")
        assertFacts()
        assertTitleOpens(first)
        compose.onNodeWithText(second.name).assertDoesNotExist()
        assertFirstShelf()
    }

    @Test
    fun photographicPosterCardKeepsItsShapeAndAccessibleAction() {
        val portrait = localPhoto("portrait.jpg", PORTRAIT_SHA256)
        val item = series("portrait", "Monochrome portrait study").copy(poster = portrait)
        show(listOf(item), 390, 844, HomeHeroStyle.CARD)
        awaitSettledPhoto(portrait, "portrait-card-phone390")
        assertTitleOpens(item)
        assertFirstShelf()
    }

    private fun series(id: String, title: String) = MetaPreview(
        id = "photo-fixture-$id", type = "series", name = title,
        releaseInfo = "2026", runtime = "45 min", genres = listOf("Drama"),
        imdbRating = "7.8", ageRating = "TV-MA", status = "Ended", language = "en",
    )

    private fun localPhoto(name: String, expectedSha256: String): String {
        val bytes = assertNotNull(javaClass.getResourceAsStream("/hero-photographic/$name"),
            "Missing host-only photographic resource: $name").use { it.readBytes() }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals(expectedSha256, digest, "Unexpected photographic fixture bytes: $name")
        val file = File.createTempFile("hero-photo-", ".jpg", RuntimeEnvironment.getApplication().cacheDir)
        files += file
        file.writeBytes(bytes)
        return Uri.fromFile(file).toString()
    }

    private fun show(items: List<MetaPreview>, widthDp: Int, viewportDp: Int, style: HomeHeroStyle) {
        compose.setContent {
            NuvioTheme {
                // Capture a stable selected page, independently of autoplay.
                // Pager motion and optics retain their separately qualified fixtures.
                CompositionLocalProvider(LocalScreenActive provides false) {
                    BoxWithConstraints(Modifier.width(widthDp.dp).height(viewportDp.dp)
                        .background(MaterialTheme.colorScheme.background).testTag(FIXTURE)) {
                        val measuredViewport = maxHeight
                        Column {
                            HomeHeroSection(
                                items = items, viewportHeight = measuredViewport, heroStyle = style,
                                mobileBelowSectionHeightHint = 120.dp,
                                trailerPlaybackEnabled = false,
                                modifier = Modifier.fillMaxWidth().testTag(HERO),
                                onItemClick = { opened = it.id },
                            )
                            // Representative first-shelf card, not the full catalog/navigation flow.
                            Text("First shelf", style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onBackground)
                            Spacer(Modifier.height(4.dp))
                            Box(Modifier.width(140.dp).height(72.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant).testTag(SHELF_CARD)) {
                                Text("Continue watching", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(8.dp))
                            }
                        }
                    }
                }
            }
        }
        compose.onNodeWithTag(HERO).assertIsDisplayed()
    }

    private fun awaitSettledPhoto(url: String, evidenceName: String) {
        // Wait for the actual decoded local image's saliency profile; a blank
        // theme background or an in-progress focus pan is not photographic proof.
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.runOnIdle { BackdropFocusCache.get(url) != null }
        }
        compose.mainClock.advanceTimeBy(600L)
        compose.waitForIdle()
        // Save before asserting layout/texture so rejected compositions remain reviewable.
        capture(evidenceName)
        val bitmap = compose.onNodeWithTag(HERO).captureToImage().asAndroidBitmap()
        try {
            // Only a smoke predicate for these three fixed photographs, not a
            // general image quality metric: the known textured upper scene must
            // contain meaningful dark and bright pixels. Human review of saved
            // whole frames decides composition, not an arbitrary chroma score.
            var low = 255
            var high = 0
            for (y in 1..8) for (x in 1..9) {
                val pixel = bitmap.getPixel(bitmap.width * x / 10, bitmap.height * y / 20)
                val r = (pixel ushr 16) and 255
                val g = (pixel ushr 8) and 255
                val b = pixel and 255
                val luma = (r * 299 + g * 587 + b * 114) / 1000
                low = min(low, luma)
                high = max(high, luma)
            }
            assertTrue(high - low >= 70, "Decoded photograph not visibly textured: $low..$high")
        } finally { bitmap.recycle() }
    }

    private fun assertFacts() {
        val bounds = compose.onNodeWithTag(HERO).fetchSemanticsNode().boundsInRoot
        listOf("Series", "45m", "2026", "TV-MA", "ENDED", "7.8", "EN").forEach { label ->
            val node = compose.onNodeWithText(label).assertIsDisplayed().fetchSemanticsNode()
            assertInside(node.boundsInRoot, bounds, label)
            assertEquals(node.size.width.toFloat(), node.boundsInRoot.width, 1f, "$label is horizontally clipped")
            assertEquals(node.size.height.toFloat(), node.boundsInRoot.height, 1f, "$label is vertically clipped")
        }
        val genre = compose.onNode(hasText("Drama", ignoreCase = true)).assertIsDisplayed().fetchSemanticsNode()
        assertInside(genre.boundsInRoot, bounds, "Drama")
        assertEquals(genre.size.width.toFloat(), genre.boundsInRoot.width, 1f)
        assertEquals(genre.size.height.toFloat(), genre.boundsInRoot.height, 1f)
    }

    private fun assertTitleOpens(item: MetaPreview) {
        val action = (hasText(item.name) or hasContentDescription(item.name)) and hasClickAction()
        val node = compose.onNode(action).assertIsDisplayed()
        val title = node.fetchSemanticsNode()
        assertInside(title.boundsInRoot,
            compose.onNodeWithTag(HERO).fetchSemanticsNode().boundsInRoot, item.name)
        assertEquals(title.size.width.toFloat(), title.boundsInRoot.width, 1f)
        assertEquals(title.size.height.toFloat(), title.boundsInRoot.height, 1f)
        node.performClick()
        compose.runOnIdle { assertEquals(item.id, opened) }
    }

    private fun assertFirstShelf() {
        val parent = compose.onNodeWithTag(FIXTURE).fetchSemanticsNode().boundsInRoot
        val shelf = compose.onNodeWithText("First shelf").assertIsDisplayed().fetchSemanticsNode()
        val card = compose.onNodeWithTag(SHELF_CARD).assertIsDisplayed().fetchSemanticsNode()
        assertInside(shelf.boundsInRoot, parent, "First shelf")
        assertInside(card.boundsInRoot, parent, "First shelf card")
        assertEquals(shelf.size.height.toFloat(), shelf.boundsInRoot.height, 1f)
        assertEquals(card.size.height.toFloat(), card.boundsInRoot.height, 1f)
    }

    private fun assertInside(bounds: Rect, parent: Rect, label: String) {
        assertTrue(bounds.width > 0f && bounds.height > 0f, "$label has empty bounds: $bounds")
        assertTrue(bounds.left >= parent.left - 1f && bounds.right <= parent.right + 1f &&
            bounds.top >= parent.top - 1f && bounds.bottom <= parent.bottom + 1f,
            "$label is clipped: $bounds outside $parent")
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "home-hero-photo-$name.png").outputStream().use { stream ->
            val image = compose.onNodeWithTag(FIXTURE).captureToImage().asAndroidBitmap()
            try { check(image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream)) }
            finally { image.recycle() }
        }
    }

    private companion object {
        const val FIXTURE = "photographic-hero-fixture"
        const val HERO = "photographic-hero-content"
        const val SHELF_CARD = "photographic-hero-first-shelf"
        const val TOKYO_SHA256 = "89c9402d3cd400acd870f7ab89d4628be7753e15039083cd13f7b2bfcdbb16e8"
        const val BRIGHT_SHA256 = "ad1ccabb670fc50582bae9fc3d0dafc306874285f3898da2e6bb7501aa32a22d"
        const val PORTRAIT_SHA256 = "4b704f2472e55a8c22101b9e5de2439f45f62bb83399d5a8f41347c7a5da4ce9"
    }
}
