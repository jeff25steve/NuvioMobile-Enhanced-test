package com.nuvio.app.features.home.components

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.home.MetaPreview
import java.io.File
import kotlin.math.abs
import org.junit.After
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Actual static HomeHeroSection with deterministic local synthetic artwork.
 * No remote resources, provider, playback, account or fake navigation bar.
 * The captures qualify visual hierarchy, not device performance or TalkBack.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeHeroWholeVisualEvidenceTest {
    @get:Rule val compose = createComposeRule()
    private val files = mutableListOf<File>()
    private var opened: String? = null

    @After
    fun removeSyntheticArtwork() {
        files.forEach { it.delete() }
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp")
    fun narrowPhoneLargeTextKeepsKnownFactsAndDetailsReachable() {
        val item = series("A rather long synthetic science fiction title").copy(poster = artwork(540, 810))
        show(listOf(item), 320, 640, 2f)
        assertFacts()
        assertTitleOpens(item)
        assertFirstShelf()
        capture("phone320-font200-portrait-no-logo", item)
    }

    @Test
    fun regularPhoneWithWideTitleLogoAndBrightBackdrop() {
        val item = series("Synthetic classic").copy(banner = artwork(960, 540), logo = logo(640, 160))
        show(listOf(item), 390, 844, 1f)
        assertFacts()
        awaitLoadedLogo(item)
        assertTitleOpens(item)
        assertFirstShelf()
        capture("phone390-font100-wide-logo", item, checkSoftSceneSeam = true)
    }

    @Test
    @Config(qualifiers = "en-rUS-w430dp-h932dp")
    fun largePhoneWithPanoramicArtworkAndTallLogo() {
        val item = series("Synthetic panorama").copy(banner = artwork(1200, 360), logo = logo(360, 400))
        show(listOf(item), 430, 932, 1.3f)
        assertFacts()
        awaitLoadedLogo(item)
        assertTitleOpens(item)
        assertFirstShelf()
        capture("phone430-font130-panoramic-tall-logo", item, checkSoftSceneSeam = true)
    }

    @Test
    @Config(qualifiers = "en-rUS-w900dp-h1000dp")
    fun tabletPreservesReadableFactsAndUnstretchedArtworkContext() {
        val item = series("Synthetic tablet feature").copy(banner = artwork(960, 540))
        show(listOf(item), 900, 1000, 1.3f)
        assertFacts()
        assertTitleOpens(item)
        assertFirstShelf()
        capture("tablet900-font130", item)
    }

    @Test
    // Robolectric's API 26–34 native graphics uses an older Skia runtime that
    // cannot compile RuntimeShader child .eval() (upstream issue #9691).
    // API 35 uses the supported native implementation; do not bypass the lens.
    @Config(sdk = [35], qualifiers = "en-rUS-w390dp-h844dp")
    fun settledPageShowsOnlyActiveTitleAndLeavesFirstShelfVisible() {
        val first = series("Synthetic first title").copy(banner = artwork(960, 540))
        show(listOf(first, first.copy(id = "second", name = "Synthetic second title")), 390, 844, 1f)
        compose.onNodeWithText(first.name).assertIsDisplayed()
        compose.onNodeWithText("Synthetic second title").assertDoesNotExist()
        assertFacts()
        assertFirstShelf()
        capture("phone390-settled-page-with-dots", first, checkSoftSceneSeam = true)
        compose.onNodeWithText(first.name).assertIsDisplayed()
        compose.onNodeWithText("Synthetic second title").assertDoesNotExist()
    }

    private fun series(title: String) = MetaPreview(
        id = "synthetic-visual", type = "series", name = title,
        releaseInfo = "2026", runtime = "45 min", genres = listOf("Drama"),
        imdbRating = "7.8", ageRating = "TV-MA", status = "Ended", language = "en",
    )

    private fun show(items: List<MetaPreview>, widthDp: Int, viewportDp: Int, fontScale: Float) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    BoxWithConstraints(Modifier.width(widthDp.dp).height(viewportDp.dp)
                        .background(MaterialTheme.colorScheme.background).testTag(FIXTURE)) {
                        val measuredViewport = maxHeight
                        Column {
                            HomeHeroSection(
                                items = items, viewportHeight = measuredViewport,
                                mobileBelowSectionHeightHint = 120.dp,
                                trailerPlaybackEnabled = false,
                                modifier = Modifier.fillMaxWidth().testTag(HERO),
                                onItemClick = { opened = it.id },
                            )
                            // Representative local shelf card, not a mock navigation bar
                            // or a claim that the actual Continue Watching flow was tested.
                            Text("First shelf", style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onBackground)
                            Spacer(Modifier.height(4.dp))
                            Box(Modifier.width(140.dp).height(72.dp)
                                .background(Color(0xFF23496C)).testTag(SHELF_CARD)) {
                                Text("Continue watching", style = MaterialTheme.typography.labelSmall,
                                    color = Color.White, modifier = Modifier.padding(8.dp))
                            }
                        }
                    }
                }
            }
        }
        compose.onNodeWithTag(HERO).assertIsDisplayed()
    }

    private fun assertFacts() {
        val hero = compose.onNodeWithTag(HERO).fetchSemanticsNode().boundsInRoot
        // Tablet may present genre in the separate uppercase title eyebrow.
        listOf("Series", "45m", "2026", "TV-MA", "ENDED", "7.8", "EN").forEach { fact ->
            assertInside(compose.onNodeWithText(fact).assertIsDisplayed().fetchSemanticsNode().boundsInRoot, hero, fact)
        }
        val genre = compose.onNode(hasText("Drama", ignoreCase = true)).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertInside(genre, hero, "Drama")
    }

    private fun awaitLoadedLogo(item: MetaPreview) {
        // A text fallback is useful while Coil decodes, but is not evidence
        // of the fitted logo. Wait for the actual clickable image semantics.
        val logoAction = hasContentDescription(item.name) and hasClickAction()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodes(logoAction).fetchSemanticsNodes().size == 1 &&
                compose.onAllNodes(hasText(item.name), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
        compose.onNode(logoAction).assertIsDisplayed()
    }

    private fun assertTitleOpens(item: MetaPreview) {
        val titledAction = (hasText(item.name) or hasContentDescription(item.name)) and hasClickAction()
        val title = compose.onNode(titledAction).assertIsDisplayed()
        assertInside(title.fetchSemanticsNode().boundsInRoot, compose.onNodeWithTag(HERO).fetchSemanticsNode().boundsInRoot, item.name)
        title.performClick()
        compose.runOnIdle { assertEquals(item.id, opened) }
    }

    private fun assertFirstShelf() {
        val shelf = compose.onNodeWithText("First shelf").assertIsDisplayed().fetchSemanticsNode()
        assertInside(shelf.boundsInRoot, compose.onNodeWithTag(FIXTURE).fetchSemanticsNode().boundsInRoot, "First shelf")
        assertEquals(shelf.size.height.toFloat(), shelf.boundsInRoot.height, 1f, "First shelf is vertically clipped")
        val card = compose.onNodeWithTag(SHELF_CARD).assertIsDisplayed().fetchSemanticsNode()
        assertInside(card.boundsInRoot, compose.onNodeWithTag(FIXTURE).fetchSemanticsNode().boundsInRoot, "First shelf card")
        assertEquals(card.size.height.toFloat(), card.boundsInRoot.height, 1f, "First shelf card is vertically clipped")
    }

    private fun assertInside(bounds: Rect, parent: Rect, label: String) {
        assertTrue(bounds.width > 0f && bounds.height > 0f, "$label has empty bounds: $bounds")
        assertTrue(
            bounds.left >= parent.left - 1f && bounds.right <= parent.right + 1f &&
                bounds.top >= parent.top - 1f && bounds.bottom <= parent.bottom + 1f,
            "$label is clipped by hero: $bounds outside $parent",
        )
    }

    private fun artwork(width: Int, height: Int): String {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = AndroidCanvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            canvas.drawColor(AndroidColor.rgb(224, 206, 75))
            paint.color = AndroidColor.rgb(15, 75, 120)
            canvas.drawRect(0f, 0f, width * 0.3f, height.toFloat(), paint)
            paint.color = AndroidColor.rgb(225, 75, 120)
            canvas.drawCircle(width * 0.7f, height * 0.32f, minOf(width, height) * 0.22f, paint)
            paint.color = AndroidColor.rgb(16, 20, 32)
            canvas.drawRect(0f, height * 0.78f, width.toFloat(), height.toFloat(), paint)
            save(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    private fun logo(width: Int, height: Int): String {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = AndroidCanvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.WHITE
                typeface = Typeface.DEFAULT_BOLD
                textSize = 100f
                textAlign = Paint.Align.CENTER
            }
            // Meaningful synthetic ink, not a tiny word centered in a mostly
            // transparent file. Tall marks use two rows; wide marks use one.
            val rows = if (height > width) listOf("TE", "ST") else listOf("TEST")
            val bounds = android.graphics.Rect()
            var inkWidth = 0f
            var inkTop = 0
            var inkBottom = 0
            rows.forEach { row ->
                paint.getTextBounds(row, 0, row.length, bounds)
                inkWidth = maxOf(inkWidth, bounds.width().toFloat())
                inkTop = minOf(inkTop, bounds.top)
                inkBottom = maxOf(inkBottom, bounds.bottom)
            }
            val inkHeight = (inkBottom - inkTop).toFloat()
            val linePitch = inkHeight * 1.12f
            val groupHeight = inkHeight + (rows.size - 1) * linePitch
            check(inkWidth > 0f && groupHeight > 0f)
            canvas.save()
            canvas.translate(width / 2f, height / 2f)
            canvas.scale(width * 0.82f / inkWidth, height * 0.78f / groupHeight)
            rows.forEachIndexed { index, row ->
                canvas.drawText(row, 0f, -groupHeight / 2f - inkTop + index * linePitch, paint)
            }
            canvas.restore()
            save(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    private fun save(bitmap: Bitmap): String {
        val file = File.createTempFile("hero-visual-", ".png", RuntimeEnvironment.getApplication().cacheDir)
        files += file
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        return Uri.fromFile(file).toString()
    }

    private fun capture(name: String, item: MetaPreview, checkSoftSceneSeam: Boolean = false) {
        // A decoded synthetic artwork has strong chroma in the upper frame;
        // fail evidence capture rather than silently save a blank loading state.
        compose.waitUntil(timeoutMillis = 10_000) {
            val bitmap = compose.onNodeWithTag(HERO).captureToImage().asAndroidBitmap()
            try {
                listOf(0.18f, 0.35f, 0.65f, 0.82f).any { x ->
                    listOf(0.15f, 0.24f).any { y ->
                        val pixel = bitmap.getPixel((bitmap.width * x).toInt(), (bitmap.height * y).toInt())
                        val channels = listOf(AndroidColor.red(pixel), AndroidColor.green(pixel), AndroidColor.blue(pixel))
                        channels.max() - channels.min() > 55
                    }
                }
            } finally {
                bitmap.recycle()
            }
        }
        // Persist the actual rendered fixture before gap/seam assertions so
        // a rejected candidate retains the visual evidence for diagnosis.
        if (System.getenv("GITHUB_ACTIONS") == "true") {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            File(dir, "home-hero-whole-$name.png").outputStream().use { stream ->
                val image = compose.onNodeWithTag(FIXTURE).captureToImage().asAndroidBitmap()
                try {
                    check(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
                } finally {
                    image.recycle()
                }
            }
        }
        // The synthetic artwork has a known high-chroma upper region and a
        // deliberately dark lower 22%. Allow a generous transition/scrim band,
        // but reject an empty region larger than one third of the entire hero
        // between its last visible scene color and the title slot.
        // This is a local synthetic-artwork predicate, never a real-media heuristic.
        val heroBounds = compose.onNodeWithTag(HERO).fetchSemanticsNode().boundsInRoot
        val title = compose.onNode((hasText(item.name) or hasContentDescription(item.name)) and hasClickAction())
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val visual = compose.onNodeWithTag(HERO).captureToImage().asAndroidBitmap()
        try {
            val titleTop = (title.top - heroBounds.top).toInt().coerceIn(0, visual.height)
            var lastSceneColor = -1
            var longestInternalGap = 0
            for (y in 0 until titleTop) {
                if (listOf(0.18f, 0.35f, 0.65f, 0.82f).count { x ->
                    val pixel = visual.getPixel((visual.width * x).toInt(), y)
                    val channels = listOf(AndroidColor.red(pixel), AndroidColor.green(pixel), AndroidColor.blue(pixel))
                    channels.max() - channels.min() > 35
                } >= 2) {
                    if (lastSceneColor >= 0) longestInternalGap = maxOf(longestInternalGap, y - lastSceneColor - 1)
                    lastSceneColor = y
                }
            }
            assertTrue(lastSceneColor >= 0, "Synthetic scene must be visibly colored before the title")
            // A colored continuation separated from the known bright scene by
            // a large blank seam is not a continuous composition.
            assertTrue(longestInternalGap <= visual.height / 10 + 1,
                "Detached synthetic artwork continuation: ${longestInternalGap}px internal gap of ${visual.height}px hero")
            assertTrue(titleTop - lastSceneColor <= visual.height / 3 + 1,
                "Excessive blank artwork-to-title region: ${titleTop - lastSceneColor}px of ${visual.height}px hero")
            if (checkSoftSceneSeam) {
                val xs = listOf(0.18f, 0.35f, 0.65f, 0.82f).map { (visual.width * it).toInt() }
                var largestRowJump = 0f
                for (y in maxOf(1, visual.height / 5) until titleTop) {
                    val changes = xs.map { x ->
                        val a = visual.getPixel(x, y - 1)
                        val b = visual.getPixel(x, y)
                        (abs(AndroidColor.red(a) - AndroidColor.red(b)) +
                            abs(AndroidColor.green(a) - AndroidColor.green(b)) +
                            abs(AndroidColor.blue(a) - AndroidColor.blue(b))) / 3f
                    }.sorted()
                    // Median across the known synthetic side/center positions:
                    // a single natural circle edge does not define a scene seam.
                    largestRowJump = maxOf(largestRowJump, (changes[1] + changes[2]) / 2f)
                }
                println("HERO-SYNTHETIC-SEAM $name maximum median adjacent-row RGB delta=$largestRowJump")
                // The prior wide/panoramic captures exhibited hard row jumps
                // >50. This bound is only for these fixed synthetic fixtures,
                // to qualify a smoother transition, never arbitrary film art.
                assertTrue(largestRowJump <= 45f, "Hard synthetic artwork-to-background seam: $largestRowJump")
            }
        } finally { visual.recycle() }
    }

    private companion object {
        const val FIXTURE = "whole-hero-visual-fixture"
        const val HERO = "whole-hero-content"
        const val SHELF_CARD = "whole-hero-first-shelf-card"
    }
}
