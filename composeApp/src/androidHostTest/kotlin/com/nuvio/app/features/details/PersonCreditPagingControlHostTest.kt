package com.nuvio.app.features.details

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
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


    @OptIn(ExperimentalSharedTransitionApi::class)
    @Test
    fun actualViewAllGridRetainsTypedSelectionAndHasExplicitPagingAtLargeText() {
        val movies = (1..8).map { MetaPreview("fixture-movie-$it", "movie", "Fixture film $it") }
        val show = MetaPreview("fixture-series", "series", "Fixture series")
        val person = PersonDetail(0, "Fixture performer", null, null, null, null, null, null, movies, listOf(show))
        val paging = PersonCreditPaging.start(CreditSource(wikiId = "Q42"), null, PublicCreditPageCursor("2020", "Q100"), 300)!!
        val grid = mutableStateOf(false)
        val requests = mutableListOf<PersonFilmographyKind>()
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    PersonDetailContent(
                        person = person, providerOrderedKeys = null, filmographyIdentity = "fixture-grid",
                        watchedKeys = emptySet(), onOpenMeta = {}, avatarTransitionKey = "fixture",
                        publicPaging = paging, onLoadMore = { requests += it },
                        gridOpen = grid.value, onOpenGrid = { grid.value = true }, onCloseGrid = { grid.value = false },
                        gridIsCurrent = { grid.value },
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
        compose.onNodeWithText("Load more credits").assertIsDisplayed().assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(listOf(PersonFilmographyKind.Series), requests) }
        capture("filtered-grid", "credit_rail_screen")
        compose.onNodeWithTag("credit_rail_back").performClick()
        compose.onNodeWithTag("credit_rail_screen").assertDoesNotExist()
        compose.onNodeWithText("Series").performScrollTo().assertIsSelected()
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
