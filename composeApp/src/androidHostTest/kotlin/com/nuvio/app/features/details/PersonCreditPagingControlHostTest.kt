package com.nuvio.app.features.details

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.home.MetaPreview
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h720dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonCreditPagingControlHostTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun onlyVerifiedContinuationCreatesAdaptiveControlAndWindowReset() {
        val source = CreditSource(wikiId = "Q42")
        val first = PublicCreditPageCursor("2020", "Q100")
        val older = PublicCreditPageCursor("2010", "Q200")
        val unknown = PublicCreditPageCursor("", "Q300")
        val paging = mutableStateOf<PersonCreditPaging?>(null)
        val selected = mutableStateOf(PersonFilmographyKind.Movies)
        val loading = mutableStateOf(false)
        val failed = mutableStateOf<PublicCreditPageRequest?>(null)
        val requests = mutableListOf<PersonFilmographyKind>()
        var resets = 0
        var fontScale = 0f
        var dpScale = 0f
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    fontScale = LocalDensity.current.fontScale
                    dpScale = LocalDensity.current.density
                    Box(Modifier.width(272.dp).testTag("person-paging-control")) {
                        PersonCreditLoadMoreControl(paging.value, selected.value, loading.value, failed.value,
                            { requests += it }, { resets++ })
                    }
                }
            }
        }
        compose.onNodeWithText("Load more credits").assertDoesNotExist()
        val initial = PersonCreditPaging.start(source, null, first, 2_999)!!
        compose.runOnIdle { paging.value = initial }
        val button = compose.onNodeWithText("Load more credits").assertIsDisplayed().assertHasClickAction()
        val bounds = button.fetchSemanticsNode().boundsInRoot
        val host = compose.onNodeWithTag("person-paging-control").fetchSemanticsNode().boundsInRoot
        assertEquals(2f, fontScale)
        assertTrue(bounds.height >= 48f * dpScale)
        assertTrue(bounds.left >= host.left && bounds.right <= host.right)
        button.performClick()
        compose.runOnIdle { assertEquals(listOf(PersonFilmographyKind.Movies), requests); loading.value = true }
        compose.onNodeWithText("Loading more credits…").assertIsDisplayed().assertIsNotEnabled()
        compose.runOnIdle {
            loading.value = false
            failed.value = initial.requestFor(PersonFilmographyKind.Movies)
        }
        compose.onNodeWithText("Retry").assertIsDisplayed().assertHasClickAction()
        val bounded = initial.advance(initial.requestFor(PersonFilmographyKind.All)!!,
            PublicCreditPage(PublicCredits(titles = listOf(MetaPreview("tt1234567", "movie", "Film"))), older))!!
        compose.runOnIdle { paging.value = bounded; failed.value = null; selected.value = PersonFilmographyKind.All }
        compose.onNodeWithText("Browse older credits").assertIsDisplayed().assertHasClickAction()
        val next = bounded.advance(bounded.requestFor(PersonFilmographyKind.All)!!,
            PublicCreditPage(PublicCredits(titles = listOf(MetaPreview("tt7654321", "series", "Series"))), unknown))!!
        compose.runOnIdle { paging.value = next }
        compose.onNodeWithText("Back to first credits").assertIsDisplayed().assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(1, resets) }
        capture("window", "person-paging-control")
    }

    @OptIn(ExperimentalSharedTransitionApi::class)
    @Test
    fun actualSingleKindPageCanBrowseProvenUnloadedOtherKindWithoutFalseTitles() {
        val movie = MetaPreview("fixture-movie", "movie", "Fixture film")
        val person = PersonDetail(0, "Fixture performer", null, null, null, null, null, null, listOf(movie), emptyList())
        val paging = PersonCreditPaging.start(CreditSource(wikiId = "Q42"), null, PublicCreditPageCursor("2020", "Q100"), 300)!!
        val requests = mutableListOf<PersonFilmographyKind>()
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    Box(Modifier.fillMaxSize().testTag("person-paging-page")) {
                        PersonDetailContent(
                            person = person, providerOrderedKeys = null, filmographyIdentity = "fixture",
                            watchedKeys = emptySet(), onOpenMeta = {}, avatarTransitionKey = "fixture",
                            publicPaging = paging, onLoadMore = { requests += it },
                        )
                    }
                }
            }
        }
        val movieMatcher = hasText(movie.name) or hasContentDescription(movie.name, substring = true)
        assertTrue(compose.onAllNodes(movieMatcher).fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithText("Series").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Series").assertIsSelected()
        assertTrue(compose.onAllNodes(movieMatcher).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("Load more credits").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(PersonFilmographyKind.Series), requests) }
        capture("unloaded-series", "person-paging-page")
    }


    @Test
    fun actualViewAllGridRetainsTypedSelectionAndHasExplicitPagingAtLargeText() =
        verifyActualGrid("filtered-grid", rtl = true)

    @Test
    @Config(qualifiers = "en-rUS-w1000dp-h800dp")
    fun actualTabletGridRetainsTypedSelectionAndHasExplicitPagingAtLargeText() =
        verifyActualGrid("filtered-grid-tablet", rtl = false)

    @OptIn(ExperimentalSharedTransitionApi::class)
    private fun verifyActualGrid(captureName: String, rtl: Boolean) {
        val movies = (1..8).map { MetaPreview("fixture-movie-$it", "movie", "Fixture film $it") }
        val show = MetaPreview("fixture-series", "series", "Fixture series")
        val person = PersonDetail(0, "Fixture performer", null, null, null, null, null, null, movies, listOf(show))
        val paging = PersonCreditPaging.start(CreditSource(wikiId = "Q42"), null, PublicCreditPageCursor("2020", "Q100"), 300)!!
        val grid = mutableStateOf(false)
        val session = mutableStateOf(Any(), referentialEqualityPolicy())
        val requests = mutableListOf<PersonFilmographyKind>()
        var actualDensity = 0f
        var actualFontScale = 0f
        var actualDirection = LayoutDirection.Ltr
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f),
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    actualDensity = LocalDensity.current.density
                    actualFontScale = LocalDensity.current.fontScale
                    actualDirection = LocalLayoutDirection.current
                    val rendered = session.value
                    PersonDetailContent(
                        person = person, providerOrderedKeys = null, filmographyIdentity = "fixture-grid",
                        watchedKeys = emptySet(), onOpenMeta = {}, avatarTransitionKey = "fixture",
                        publicPaging = paging, onLoadMore = { requests += it },
                        gridOpen = grid.value, gridSessionIdentity = rendered,
                        onOpenGrid = { session.value = Any(); grid.value = true },
                        onCloseGrid = { session.value = Any(); grid.value = false },
                        surfaceIsCurrent = { session.value === rendered },
                        gridIsCurrent = { grid.value && session.value === rendered },
                    )
                }
            }
        }
        compose.onNodeWithContentDescription("View All").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithTag("credit_rail_screen").assertIsDisplayed()
        compose.onNodeWithText("All types").assertIsSelected()
        compose.onNodeWithText("Series").assertIsDisplayed().performClick()
        compose.onNodeWithText("Series").assertIsSelected()
        val showMatcher = hasText(show.name) or hasContentDescription(show.name, substring = true)
        val movieMatcher = hasText(movies.first().name) or hasContentDescription(movies.first().name, substring = true)
        assertTrue(compose.onAllNodes(showMatcher).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodes(movieMatcher).fetchSemanticsNodes().isEmpty())
        val footer = compose.onNodeWithText("Load more credits").assertIsDisplayed().assertHasClickAction()
        val screen = compose.onNodeWithTag("credit_rail_screen").fetchSemanticsNode().boundsInRoot
        val viewport = compose.onNodeWithTag("credit_rail_grid").fetchSemanticsNode().boundsInRoot
        assertEquals(2f, actualFontScale)
        assertEquals(if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr, actualDirection)
        assertTrue(viewport.height >= 48f * actualDensity)
        val controls = listOf(compose.onNodeWithTag("credit_rail_back").fetchSemanticsNode().boundsInRoot,
            compose.onNodeWithText("All types").fetchSemanticsNode().boundsInRoot,
            compose.onNodeWithText("Movies").fetchSemanticsNode().boundsInRoot,
            compose.onNodeWithText("Series").fetchSemanticsNode().boundsInRoot,
            footer.fetchSemanticsNode().boundsInRoot)
        for (bounds in controls) {
            assertTrue(bounds.height >= 48f * actualDensity && bounds.width >= 48f * actualDensity)
            assertTrue(bounds.left >= screen.left && bounds.right <= screen.right && bounds.top >= screen.top && bounds.bottom <= screen.bottom)
        }
        assertEquals(1, compose.onAllNodes(hasContentDescription("Back")).fetchSemanticsNodes().size)
        for (tag in listOf("credit_rail_title", "credit_rail_detail")) {
            val node = compose.onNodeWithTag(tag).fetchSemanticsNode()
            val results = mutableListOf<TextLayoutResult>()
            assertTrue(assertNotNull(node.config[SemanticsActions.GetTextLayoutResult].action).invoke(results))
            assertTrue(results.isNotEmpty())
            assertTrue(results.all { !it.hasVisualOverflow })
        }
        footer.performClick()
        compose.runOnIdle { assertEquals(listOf(PersonFilmographyKind.Series), requests) }
        capture(captureName, "credit_rail_screen")
        compose.onNodeWithTag("credit_rail_back").performClick()
        compose.onNodeWithTag("credit_rail_screen").assertDoesNotExist()
        compose.onNodeWithText("Series").performScrollTo().assertIsSelected()
    }

    @OptIn(ExperimentalSharedTransitionApi::class)
    @Test
    fun queuedGridActionsCannotReturnAcrossSameSessionFilterOrEqualLookingReplacement() {
        fun fixture() = PersonDetail(0, "Fixture performer", null, null, null, null, null, null,
            List(8) { MetaPreview("fixture-movie-$it", "movie", "Film $it") },
            listOf(MetaPreview("fixture-series", "series", "Series title")))
        val person = mutableStateOf(fixture(), referentialEqualityPolicy())
        val grid = mutableStateOf(false)
        val session = mutableStateOf(Any(), referentialEqualityPolicy())
        val paging = PersonCreditPaging.start(CreditSource(wikiId = "Q42"), null, PublicCreditPageCursor("2020", "Q100"), 300)!!
        val opened = mutableListOf<MetaPreview>()
        val requests = mutableListOf<PersonFilmographyKind>()
        compose.setContent {
            NuvioTheme {
                val renderedSession = session.value
                val renderedPerson = person.value
                PersonDetailContent(
                    person = renderedPerson, providerOrderedKeys = null, filmographyIdentity = "fixture-retained",
                    watchedKeys = emptySet(), onOpenMeta = { opened += it }, avatarTransitionKey = "fixture",
                    publicPaging = paging, onLoadMore = { requests += it }, gridOpen = grid.value,
                    gridSessionIdentity = renderedSession,
                    onOpenGrid = { session.value = Any(); grid.value = true },
                    onCloseGrid = { session.value = Any(); grid.value = false },
                    surfaceIsCurrent = { session.value === renderedSession && person.value === renderedPerson },
                    gridIsCurrent = { grid.value && session.value === renderedSession && person.value === renderedPerson },
                )
            }
        }
        fun openGrid() = compose.onNodeWithContentDescription("View All").performScrollTo().performClick()
        fun shelfAction(): () -> Boolean {
            val item = person.value.movieCredits.first()
            val matcher = (hasText(item.name) or hasContentDescription(item.name, substring = true)) and hasClickAction()
            val nodes = compose.onAllNodes(matcher).fetchSemanticsNodes()
            assertTrue(nodes.isNotEmpty())
            return assertNotNull(nodes.first().config[SemanticsActions.OnClick].action)
        }
        fun posterAction() = assertNotNull(compose.onNodeWithTag("poster_grid_title_fixture-movie-0")
            .fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        fun footerAction() = assertNotNull(compose.onNodeWithText("Load more credits")
            .fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        val retiredShelf = shelfAction()
        compose.runOnIdle {
            retiredShelf()
            assertSame(person.value.movieCredits.first(), opened.single())
            opened.clear()
        }
        openGrid()
        compose.runOnIdle { retiredShelf(); assertTrue(opened.isEmpty()) }
        val retiredSession = posterAction()
        compose.onNodeWithTag("credit_rail_back").performClick()
        val retiredShelfFilter = shelfAction()
        val selectShelfSeries = assertNotNull(compose.onNodeWithText("Series")
            .fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        compose.runOnIdle { selectShelfSeries(); retiredShelfFilter(); assertTrue(opened.isEmpty()) }
        compose.onNodeWithText("Series").assertIsSelected()
        compose.onNodeWithText("All types").performClick()
        openGrid()
        compose.runOnIdle { retiredSession(); assertTrue(opened.isEmpty()) }
        val retiredFilter = posterAction()
        val retiredFooter = footerAction()
        val selectSeries = assertNotNull(compose.onNodeWithText("Series")
            .fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        compose.runOnIdle { selectSeries(); retiredFooter(); assertTrue(requests.isEmpty()) }
        compose.onNodeWithText("Series").assertIsSelected()
        compose.onNodeWithText("All types").performClick()
        compose.runOnIdle { retiredFilter(); assertTrue(opened.isEmpty()) }
        val retiredPublication = posterAction()
        val original = person.value.movieCredits.first()
        compose.runOnIdle {
            person.value = fixture()
            assertEquals(original, person.value.movieCredits.first())
            assertFalse(original === person.value.movieCredits.first())
            retiredPublication()
            assertTrue(opened.isEmpty())
        }
        compose.onNodeWithTag("poster_grid_title_fixture-movie-0").performClick()
        compose.runOnIdle { assertSame(person.value.movieCredits.first(), opened.single()) }
        compose.onNodeWithText("Load more credits").performClick()
        compose.runOnIdle { assertEquals(listOf(PersonFilmographyKind.All), requests) }
    }

    private fun capture(name: String, tag: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val bitmap = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        try {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            File(dir, "person-credit-paging-$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }
    }
}
