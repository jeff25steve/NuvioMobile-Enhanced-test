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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.BackdropFocusCache
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.PosterCardStyleUiState
import com.nuvio.app.features.watchprogress.ContinueWatchingSectionStyle
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_AUDIENCE
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_IMDB
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TOMATOES
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.home_hero_carousel_label
import nuvio.composeapp.generated.resources.home_hero_carousel_position
import nuvio.composeapp.generated.resources.rating_audience_score
import org.jetbrains.compose.resources.stringResource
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
        try {
            // This fixture qualifies a settled page, not the autonomous dwell.
            // Compose's test clock can advance 8s during asynchronous decode
            // in much less wall time. Keep the selected page deterministic.
            show(listOf(first, first.copy(id = "second", name = "Synthetic second title")),
                390, 844, 1f, staticPage = true)
            val selector = compose.onNodeWithContentDescription("Featured titles")
            selector.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "1 of 2"))
            compose.onNodeWithText(first.name).assertIsDisplayed()
            compose.onNodeWithText("Synthetic second title").assertDoesNotExist()
            assertFacts()
            assertFirstShelf()
            capture("phone390-settled-page-with-dots", first, checkSoftSceneSeam = true)
            selector.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "1 of 2"))
            compose.onNodeWithText(first.name).assertIsDisplayed()
            compose.onNodeWithText("Synthetic second title").assertDoesNotExist()
        } catch (failure: Throwable) {
            // Preserve observed active-layer evidence rather than retrying or
            // accepting an unmerged, invisible title as proof of presentation.
            runCatching {
                println("HERO-SETTLED failure clock=${compose.mainClock.currentTime}ms")
                val witness = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text) or
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)
                for (unmerged in listOf(false, true)) {
                    compose.onAllNodes(witness, useUnmergedTree = unmerged).fetchSemanticsNodes().take(32).forEach { node ->
                        println("HERO-SETTLED unmerged=$unmerged config=${node.config} bounds=${node.boundsInRoot}")
                    }
                }
            }.onFailure(failure::addSuppressed)
            runCatching {
                val bitmap = compose.onNodeWithTag(FIXTURE).captureToImage().asAndroidBitmap()
                try {
                    saveBitmap("home-hero-whole-phone390-settled-page-failure", bitmap)
                } finally { bitmap.recycle() }
            }.onFailure(failure::addSuppressed)
            throw failure
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "fr-rFR-w320dp-h640dp")
    fun narrowCarouselWithLargeTextAndAllKnownMetadataKeepsContentAndShelfReachable() {
        assertCombinedAccessibility(320, 640, "phone320")
    }

    @Test
    @Config(sdk = [35], qualifiers = "fr-rFR-w600dp-h360dp-land")
    fun compactLandscapeLargeTextKeepsContentAndShelfReachable() {
        assertCombinedAccessibility(600, 360, "landscape600")
    }

    private fun assertCombinedAccessibility(widthDp: Int, viewportDp: Int, fixtureName: String) {
        val phasePrefix = if (widthDp == 320) "" else "$fixtureName-"
        val first = series("A rather long synthetic science fiction title").copy(
            poster = artwork(540, 810), genres = listOf("Documentaire"),
            status = "post production", language = "fr",
            externalRatings = listOf(
                MetaExternalRating(PROVIDER_IMDB, 8.1),
                MetaExternalRating(PROVIDER_TOMATOES, 100.0),
                MetaExternalRating(PROVIDER_AUDIENCE, 99.0),
            ),
        )
        // Keep the neighbouring page visually real but its semantics distinct,
        // so the active facts can be resolved unambiguously in the unmerged tree.
        val second = MetaPreview(
            id = "second", type = "movie", name = "Synthetic second title",
            poster = first.poster,
        )
        lateinit var measurer: TextMeasurer
        var statusInsetPx = 0f
        var carouselLabel = ""
        var selectedLabel = ""
        var audienceLabel = ""

        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, 2f),
                // Static combined accessibility fixture; do not time out into another page during decode.
                LocalScreenActive provides false,
            ) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    val textMeasurer = rememberTextMeasurer(cacheSize = 0)
                    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                    val topInsetPx = with(LocalDensity.current) { topInset.toPx() }
                    val carousel = stringResource(Res.string.home_hero_carousel_label)
                    val selection = stringResource(Res.string.home_hero_carousel_position, 1, 2)
                    val audience = stringResource(Res.string.rating_audience_score)
                    SideEffect {
                        measurer = textMeasurer
                        statusInsetPx = topInsetPx
                        carouselLabel = carousel
                        selectedLabel = selection
                        audienceLabel = audience
                    }
                    BoxWithConstraints(Modifier.width(widthDp.dp).height(viewportDp.dp)
                        .background(MaterialTheme.colorScheme.background).testTag(FIXTURE)) {
                        val measuredViewport = maxHeight
                        // HomeScreen reserves the real Continue Watching row plus navigation.
                        // No navigation is rendered in this isolated fixture; reserve its
                        // representative 64dp instead of claiming a measured device inset.
                        val posterStyle = PosterCardStyleUiState()
                        val wideLayout = rememberContinueWatchingLayout(maxWidth.value, posterStyle)
                        val belowHeroReserve = continueWatchingHeroViewportReserveHeight(
                            style = ContinueWatchingSectionStyle.Wide,
                            layout = wideLayout,
                            basePosterWidthDp = posterStyle.widthDp,
                        ) + RepresentativeOverlay
                        val listState = rememberLazyListState()
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().testTag("extreme-hero-scroll"),
                            contentPadding = PaddingValues(bottom = RepresentativeOverlay),
                        ) {
                            item {
                                HomeHeroSection(
                                    items = listOf(first, second),
                                    viewportHeight = measuredViewport,
                                    mobileBelowSectionHeightHint = belowHeroReserve,
                                    listState = listState,
                                    trailerPlaybackEnabled = false,
                                    showImdbRating = true,
                                    showMdbListRatings = true,
                                    ratingOrder = listOf(PROVIDER_IMDB, PROVIDER_TOMATOES, PROVIDER_AUDIENCE),
                                    modifier = Modifier.fillMaxWidth().testTag(HERO),
                                    onItemClick = { opened = it.id },
                                )
                            }
                            item {
                                RepresentativeWideShelf(wideLayout, belowHeroReserve - RepresentativeOverlay)
                            }
                        }
                    }
                }
            }
        }

        // Explicitly verify the test window; fontScale=2 is supplied through
        // LocalDensity, not by doubling physical pixel density or viewport dp.
        val rootSize = compose.onNodeWithTag(FIXTURE).fetchSemanticsNode().size
        assertEquals(with(compose.density) { widthDp.dp.roundToPx() }, rootSize.width,
            "Fixture width must match the requested window")
        assertEquals(with(compose.density) { viewportDp.dp.roundToPx() }, rootSize.height,
            "Fixture height must match the requested window")

        // Independently prove the unique local poster was decoded/analyzed. The
        // small real-reserve hero may have much of its artwork covered by text
        // and scrim, which must not masquerade as an image-loading timeout.
        val localPoster = checkNotNull(first.poster)
        try {
            compose.waitUntil(10_000L) {
                compose.runOnIdle { BackdropFocusCache.get(localPoster) != null }
            }
        } catch (timeout: ComposeTimeoutException) {
            runCatching { reportCombinedFrame("${phasePrefix}decode-timeout", first) }
                .onFailure(timeout::addSuppressed)
            throw timeout
        }
        compose.mainClock.advanceTimeBy(600L)
        compose.waitForIdle()
        reportCombinedFrame("${phasePrefix}decoded", first)
        // Preserve the strict actual artwork chroma/gap oracle. Even if it
        // fails, still exercise actual text/action/shelf checks and report both.
        val artFailure = runCatching {
            capture("$fixtureName-font200-combined-carousel", first, artworkAlreadyDecoded = true)
        }.exceptionOrNull()
        try {
            val initialHero = compose.onNodeWithTag(HERO).fetchSemanticsNode()
            val viewport = compose.onNodeWithTag(FIXTURE).fetchSemanticsNode().boundsInRoot
            val needsScroll = initialHero.size.height > viewport.height + 1f
            // A taller hero remains one coherent scrollable Home item. Test
            // every node fully visible via the real LazyColumn rather than
            // forcing the entire accessible composition into one viewport.
            compose.mainClock.autoAdvance = needsScroll
            val hero = if (needsScroll) Rect(
                0f, 0f, initialHero.size.width.toFloat(), initialHero.size.height.toFloat(),
            ) else initialHero.boundsInRoot
            val title = assertFullHeroText(first.name, hero, measurer, scroll = needsScroll, useActualLayout = true)
            assertTrue(title.top >= hero.top + statusInsetPx - 1f,
                "Accessible title overlaps the actual status inset")
            val dotsInteraction = compose.onNodeWithContentDescription(carouselLabel)
            if (needsScroll) dotsInteraction.performScrollTo()
            val dotsNode = dotsInteraction.assertIsDisplayed()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, selectedLabel))
                .fetchSemanticsNode()
            val dotHeight = with(compose.density) { 48.dp.toPx() }
            assertEquals(dotHeight, dotsNode.size.height.toFloat(), 1f, "Pagination must retain its full 48dp target")
            assertEquals(dotsNode.size.height.toFloat(), dotsNode.boundsInRoot.height, 1f, "Pagination clipped vertically")
            val dots = if (needsScroll) logicalHeroBounds(dotsNode) else dotsNode.boundsInRoot
            assertInside(dots, hero, carouselLabel)
            if (needsScroll) reportCombinedFrame("${phasePrefix}scrolled-pagination", first)
            val primaryAndSecondary = listOf(
                "Séries", "Documentaire", "45 min", "2026", "TV-MA",
                "EN POST-PRODUCTION", "FR",
            )
            val metadata = primaryAndSecondary.map { assertFullHeroText(it, hero, measurer, scroll = needsScroll) } +
                listOf("8.1", "100%", "99%").map { assertFullHeroText(it, hero, measurer, singleLine = true, scroll = needsScroll) }
            val ratingSources = listOf("IMDb", "Rotten Tomatoes", audienceLabel).map { source ->
                val interaction = compose.onNode(hasContentDescription(source) or hasText(source))
                if (needsScroll) interaction.performScrollTo()
                val node = interaction.assertIsDisplayed().fetchSemanticsNode()
                val bounds = if (needsScroll) logicalHeroBounds(node) else node.boundsInRoot
                assertInside(bounds, hero, source)
                assertEquals(node.size.width.toFloat(), node.boundsInRoot.width, 1f, "$source clipped horizontally")
                assertEquals(node.size.height.toFloat(), node.boundsInRoot.height, 1f, "$source clipped vertically")
                bounds
            }
            (metadata + ratingSources).forEach { fact ->
                assertTrue(fact.top >= title.bottom - 1f && fact.bottom <= dots.top + 1f,
                    "Title, metadata, or pagination overlap at accessibility scale: $title / $fact / $dots")
            }
            val allFacts = metadata + ratingSources
            allFacts.forEachIndexed { index, firstFact ->
                allFacts.drop(index + 1).forEach { secondFact ->
                    val overlapWidth = minOf(firstFact.right, secondFact.right) - maxOf(firstFact.left, secondFact.left)
                    val overlapHeight = minOf(firstFact.bottom, secondFact.bottom) - maxOf(firstFact.top, secondFact.top)
                    assertTrue(overlapWidth <= 1f || overlapHeight <= 1f,
                        "Two actual metadata nodes overlap: $firstFact / $secondFact")
                }
            }
            compose.onNodeWithText("7.8").assertDoesNotExist()
            compose.onNodeWithText(second.name).assertDoesNotExist()
            if (needsScroll) compose.onNode((hasText(first.name) or hasContentDescription(first.name)) and hasClickAction()).performScrollTo()
            assertTitleOpens(first)

            // The selected title and its adjacent short neighbour are both
            // naturally measured once. Switching between them must not pump
            // the hero height (and therefore the artwork/decode size).
            compose.mainClock.autoAdvance = true
            for ((index, requested) in listOf(1 to second, 0 to first)) {
                val selector = compose.onNodeWithContentDescription(carouselLabel)
                if (needsScroll) selector.performScrollTo()
                selector.performSemanticsAction(SemanticsActions.SetProgress) { action ->
                    assertTrue(action(index.toFloat()))
                }
                compose.mainClock.advanceTimeBy(1_000L)
                compose.waitForIdle()
                val action = compose.onNode((hasText(requested.name) or hasContentDescription(requested.name)) and hasClickAction())
                if (needsScroll) action.performScrollTo()
                action.assertIsDisplayed()
                assertEquals(initialHero.size.height, compose.onNodeWithTag(HERO).fetchSemanticsNode().size.height,
                    "Adjacent selection changed the naturally reserved hero height")
            }

            // At extreme accessible text, reaching the shelf by normal Home-like
            // scrolling is sufficient; do not demand an impossible first-card
            // viewport fit or trade away full text just to preserve a fixed ratio.
            compose.mainClock.autoAdvance = true
            compose.onNodeWithTag("extreme-hero-scroll").performScrollToIndex(1)
            assertReservedShelf(allowScrolled = true)
        } catch (contentFailure: Throwable) {
            artFailure?.let(contentFailure::addSuppressed)
            throw contentFailure
        } finally {
            compose.mainClock.autoAdvance = true
        }
        artFailure?.let { throw it }
    }

    private fun reportCombinedFrame(phase: String, item: MetaPreview) {
        val hero = compose.onNodeWithTag(HERO).fetchSemanticsNode()
        val root = compose.onNodeWithTag(FIXTURE).fetchSemanticsNode()
        val decoded = compose.runOnIdle { item.poster?.let(BackdropFocusCache::get) != null }
        println("HERO-WIDE-RESERVE $phase hero=${hero.boundsInRoot} root=${root.boundsInRoot} posterAnalyzed=$decoded")
        val textNodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text),
            useUnmergedTree = true).fetchSemanticsNodes()
        textNodes.forEach { node ->
            println("HERO-WIDE-RESERVE text=${node.config[SemanticsProperties.Text]} size=${node.size} bounds=${node.boundsInRoot}")
        }
        val descriptions = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription),
            useUnmergedTree = true).fetchSemanticsNodes()
        descriptions.forEach { node ->
            println("HERO-WIDE-RESERVE description=${node.config[SemanticsProperties.ContentDescription]} size=${node.size} bounds=${node.boundsInRoot}")
        }
        val bitmap = compose.onNodeWithTag(HERO).captureToImage().asAndroidBitmap()
        try {
            val samples = listOf(0.18f, 0.35f, 0.65f, 0.82f).flatMap { x ->
                listOf(0.15f, 0.24f).map { y ->
                    val pixel = bitmap.getPixel((bitmap.width * x).toInt(), (bitmap.height * y).toInt())
                    "($x,$y):${AndroidColor.red(pixel)},${AndroidColor.green(pixel)},${AndroidColor.blue(pixel)}"
                }
            }
            println("HERO-WIDE-RESERVE $phase upperSamples=$samples")
            saveBitmap("home-hero-wide-reserve-$phase-hero", bitmap)
        } finally { bitmap.recycle() }
        val rootBitmap = compose.onNodeWithTag(FIXTURE).captureToImage().asAndroidBitmap()
        try {
            saveBitmap("home-hero-wide-reserve-$phase-root", rootBitmap)
        } finally { rootBitmap.recycle() }
    }

    private fun saveBitmap(name: String, bitmap: Bitmap) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "$name.png").outputStream().use { stream ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }

    @Test
    fun regular390RetainsRealWideShelfBudgetAndAccessibleFacts() {
        showReservedRegular(390, 844, expectedHeroDp = 574)
    }

    @Test
    @Config(qualifiers = "en-rUS-w430dp-h932dp")
    fun regular430RetainsRealWideShelfBudgetAndAccessibleFacts() {
        showReservedRegular(430, 932, expectedHeroDp = 645)
    }

    private fun showReservedRegular(widthDp: Int, viewportDp: Int, expectedHeroDp: Int) {
        val first = series("Synthetic cinema feature").copy(banner = artwork(960, 540))
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                BoxWithConstraints(Modifier.width(widthDp.dp).height(viewportDp.dp)
                    .background(MaterialTheme.colorScheme.background).testTag(FIXTURE)) {
                    val measuredViewport = maxHeight
                    val posterStyle = PosterCardStyleUiState()
                    val wideLayout = rememberContinueWatchingLayout(maxWidth.value, posterStyle)
                    val reserve = continueWatchingHeroViewportReserveHeight(
                        style = ContinueWatchingSectionStyle.Wide,
                        layout = wideLayout,
                        basePosterWidthDp = posterStyle.widthDp,
                    )
                    val listState = rememberLazyListState()
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = RepresentativeOverlay),
                    ) {
                        item {
                            HomeHeroSection(
                                items = listOf(first), viewportHeight = measuredViewport,
                                mobileBelowSectionHeightHint = reserve + RepresentativeOverlay,
                                listState = listState, trailerPlaybackEnabled = false,
                                modifier = Modifier.fillMaxWidth().testTag(HERO),
                                onItemClick = { opened = it.id },
                            )
                        }
                        item { RepresentativeWideShelf(wideLayout, reserve) }
                    }
                }
            }
        }
        compose.onNodeWithTag(HERO).assertIsDisplayed()
        capture("phone$widthDp-font100-wide-reserve", first)
        val hero = compose.onNodeWithTag(HERO).fetchSemanticsNode().boundsInRoot
        val unit = with(compose.density) { 1.dp.toPx() }
        assertEquals(expectedHeroDp * unit, hero.height, 1f, "Actual hero height using Wide reserve")
        assertFacts()
        assertTitleOpens(first)
        assertReservedShelf(allowScrolled = false)
    }

    /** Actual Wide metrics, representative local shelf rather than live Continue Watching data or UI. */
    @Composable
    private fun RepresentativeWideShelf(layout: ContinueWatchingLayout, reservedHeight: Dp) {
        Column(Modifier.fillMaxWidth().height(reservedHeight).testTag(RESERVED_SHELF)) {
            Box(Modifier.fillMaxWidth().height(40.dp)) {
                Text("First shelf", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onBackground)
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.width(layout.wideCardWidth).height(layout.wideCardHeight)
                .background(Color(0xFF23496C)).testTag(SHELF_CARD)) {
                Text("Continue watching", style = MaterialTheme.typography.labelSmall,
                    color = Color.White, modifier = Modifier.padding(8.dp))
            }
            Spacer(Modifier.height(HomeContinueWatchingSectionBottomPadding))
            // The remaining 24dp is the production Wide shelf clearance.
        }
    }

    private fun assertReservedShelf(allowScrolled: Boolean) {
        assertFirstShelf()
        val viewport = compose.onNodeWithTag(FIXTURE).fetchSemanticsNode().boundsInRoot
        val shelf = compose.onNodeWithTag(RESERVED_SHELF).assertIsDisplayed().fetchSemanticsNode()
        val unit = with(compose.density) { 1.dp.toPx() }
        assertEquals(206f * unit, shelf.size.height.toFloat(), 1f, "Compact Wide reserve")
        assertTrue(shelf.boundsInRoot.bottom <= viewport.bottom - 64f * unit + 1f,
            "Representative Wide shelf extends under reserved navigation area")
        if (!allowScrolled) {
            val hero = compose.onNodeWithTag(HERO).fetchSemanticsNode().boundsInRoot
            assertEquals(hero.bottom, shelf.boundsInRoot.top, 1f, "Hero-to-shelf blank gap or overlap")
        }
    }

    private fun assertFullHeroText(
        label: String,
        hero: Rect,
        measurer: TextMeasurer,
        singleLine: Boolean = false,
        scroll: Boolean = false,
        useActualLayout: Boolean = false,
    ): Rect {
        val interaction = compose.onNodeWithText(label, useUnmergedTree = true)
        if (scroll) interaction.performScrollTo()
        val node = interaction.assertIsDisplayed().fetchSemanticsNode()
        val bounds = if (scroll) logicalHeroBounds(node) else node.boundsInRoot
        assertInside(bounds, hero, label)
        assertEquals(node.size.width.toFloat(), node.boundsInRoot.width, 1f, "$label clipped horizontally")
        assertEquals(node.size.height.toFloat(), node.boundsInRoot.height, 1f, "$label clipped vertically")
        val layouts = mutableListOf<TextLayoutResult>()
        interaction.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> action(layouts) }
        val actualLayout = layouts.single()
        val input = actualLayout.layoutInput
        assertEquals(label, input.text.text)
        println("HERO-WIDE-RESERVE layout label=$label bounds=${node.boundsInRoot} nodeSize=${node.size} " +
            "actualSize=${actualLayout.size} constraints=${input.constraints} font=${input.style.fontSize} " +
            "paragraph=${actualLayout.multiParagraph.width}x${actualLayout.multiParagraph.height} " +
            "overflow=${actualLayout.didOverflowWidth}/${actualLayout.didOverflowHeight} " +
            "lines=${(0 until actualLayout.lineCount).map { actualLayout.getLineEnd(it, visibleEnd = true) to actualLayout.isLineEllipsized(it) }}")
        val text = compose.runOnIdle {
            measurer.measure(
                text = input.text, style = input.style, overflow = input.overflow,
                softWrap = input.softWrap, maxLines = input.maxLines, placeholders = input.placeholders,
                constraints = Constraints(maxWidth = node.size.width, maxHeight = node.size.height),
                layoutDirection = input.layoutDirection, density = input.density,
                fontFamilyResolver = input.fontFamilyResolver, skipCache = true,
            )
        }
        println("HERO-WIDE-RESERVE remeasure label=$label size=${text.size} " +
            "paragraph=${text.multiParagraph.width}x${text.multiParagraph.height} " +
            "overflow=${text.didOverflowWidth}/${text.didOverflowHeight} " +
            "lines=${(0 until text.lineCount).map { text.getLineEnd(it, visibleEnd = true) to text.isLineEllipsized(it) }}")
        // TextAutoSize already chose the title's actual font/layout with the
        // natural unbounded foreground constraints. Reconstructing the same
        // input under a finite node-height constraint is a different measure
        // (native evidence returned two ellipsized lines vs the actual three
        // complete lines). The original actual result is authoritative only
        // for that auto-sized title. Keep the separately qualified identity
        // remeasure for ordinary fact/rating text.
        val checked = if (useActualLayout) {
            assertEquals(node.size.width, actualLayout.size.width, "Actual title layout width")
            assertEquals(node.size.height, actualLayout.size.height, "Actual title layout height")
            actualLayout
        } else text
        assertTrue(!checked.didOverflowWidth && !checked.didOverflowHeight, "Hidden text at full hero: $label")
        assertTrue(checked.lineCount > 0 && (0 until checked.lineCount).none(checked::isLineEllipsized), "Ellipsized $label")
        assertEquals(label.length, checked.getLineEnd(checked.lineCount - 1, visibleEnd = true), "Incomplete $label")
        for (line in 0 until checked.lineCount) {
            assertTrue(checked.getLineLeft(line) >= -1f && checked.getLineRight(line) <= node.size.width + 1f &&
                checked.getLineTop(line) >= -1f && checked.getLineBottom(line) <= node.size.height + 1f,
                "$label line outside rendered pixel bounds")
        }
        if (singleLine) assertEquals(1, checked.lineCount, "Rating value split across lines: $label")
        return bounds
    }

    /** Logical coordinates remain comparable even when the real hero scrolls. */
    private fun logicalHeroBounds(node: SemanticsNode): Rect {
        val hero = compose.onNodeWithTag(HERO).fetchSemanticsNode()
        val x = node.positionInRoot.x - hero.positionInRoot.x
        val y = node.positionInRoot.y - hero.positionInRoot.y
        return Rect(x, y, x + node.size.width, y + node.size.height)
    }

    private fun series(title: String) = MetaPreview(
        id = "synthetic-visual", type = "series", name = title,
        releaseInfo = "2026", runtime = "45 min", genres = listOf("Drama"),
        imdbRating = "7.8", ageRating = "TV-MA", status = "Ended", language = "en",
    )

    private fun show(
        items: List<MetaPreview>, widthDp: Int, viewportDp: Int, fontScale: Float, staticPage: Boolean = false,
    ) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale),
                LocalScreenActive provides (!staticPage && LocalScreenActive.current),
            ) {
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

    private fun capture(
        name: String,
        item: MetaPreview,
        checkSoftSceneSeam: Boolean = false,
        artworkAlreadyDecoded: Boolean = false,
    ) {
        // A decoded synthetic artwork has strong chroma in the upper frame;
        // fail evidence capture rather than silently save a blank loading state.
        val hasExpectedChroma = {
            val logicalHeight = compose.onNodeWithTag(HERO).fetchSemanticsNode().size.height
            val bitmap = compose.onNodeWithTag(HERO).captureToImage().asAndroidBitmap()
            try {
                listOf(0.18f, 0.35f, 0.65f, 0.82f).any { x ->
                    listOf(0.15f, 0.24f).any { y ->
                        val sampleY = (logicalHeight * y).toInt()
                        assertTrue(sampleY in 0 until bitmap.height,
                            "Actual top capture must include the same logical hero sample row")
                        val pixel = bitmap.getPixel((bitmap.width * x).toInt(), sampleY)
                        val channels = listOf(AndroidColor.red(pixel), AndroidColor.green(pixel), AndroidColor.blue(pixel))
                        channels.max() - channels.min() > 55
                    }
                }
            } finally {
                bitmap.recycle()
            }
        }
        if (artworkAlreadyDecoded) {
            assertTrue(hasExpectedChroma(),
                "Decoded local artwork lacks the same required upper-frame chroma")
        } else {
            compose.waitUntil(timeoutMillis = 10_000, condition = hasExpectedChroma)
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
        val heroNode = compose.onNodeWithTag(HERO).fetchSemanticsNode()
        val heroBounds = heroNode.boundsInRoot
        val logicalHeight = heroNode.size.height
        val title = compose.onNode((hasText(item.name) or hasContentDescription(item.name)) and hasClickAction())
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val visual = compose.onNodeWithTag(HERO).captureToImage().asAndroidBitmap()
        try {
            val titleTop = (title.top - heroBounds.top).toInt()
            assertTrue(titleTop in 0..visual.height, "Actual top capture must include the artwork-to-title region")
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
            assertTrue(longestInternalGap <= logicalHeight / 10 + 1,
                "Detached synthetic artwork continuation: ${longestInternalGap}px internal gap of ${logicalHeight}px hero")
            assertTrue(titleTop - lastSceneColor <= logicalHeight / 3 + 1,
                "Excessive blank artwork-to-title region: ${titleTop - lastSceneColor}px of ${logicalHeight}px hero")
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
        const val RESERVED_SHELF = "whole-hero-wide-reserved-shelf"
        val RepresentativeOverlay = 64.dp
    }
}
