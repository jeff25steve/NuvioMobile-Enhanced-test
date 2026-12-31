package com.nuvio.app.features.details

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.*
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h640dp-port")
class EntityPublicCataloguePagingHostTest {
    @get:Rule val compose = createComposeRule()

    private val cursor = PublicCreditPageCursor("2025", "Q10")
    private val movie = MetaPreview("tt1000001", "movie", "First film")
    private val series = MetaPreview("tt1000002", "series", "Verified show")
    private val older = MetaPreview("tt1000003", "movie", "Older film")

    private fun fixture(): EntityBrowseUiState.Success {
        val catalogue = PublicEntityCatalogue(
            CreditSource(wikiId = "Q42"), CreditKind.COMPANY,
            PublicCreditMedia.entries.associateWith { PublicEntityWindow.initial(PublicCreditPageInfo(cursor)) },
        )
        val data = TmdbEntityBrowseData(
            header = TmdbEntityHeader(0, TmdbEntityKind.COMPANY, "Fixture studio", null, null, null, null),
            rails = listOf(TmdbEntityRail(TmdbEntityMediaType.MOVIE, TmdbEntityRailType.RECENT, listOf(movie))),
        )
        return EntityBrowseUiState.Success(catalogue.featuredData(data), catalogue)
    }

    @Test
    fun phoneLargeTextExplicitOlderPageRetryAndPreviousKeepExactActions() {
        val state = mutableStateOf(fixture(), referentialEqualityPolicy())
        val routeCurrent = mutableStateOf(true)
        val opened = mutableListOf<MetaPreview>()
        var bound: ((MetaPreview) -> Unit)? = null
        var shelfBound: ((MetaPreview) -> Unit)? = null
        val viewAllBound = mutableMapOf<String, () -> Unit>()
        var closeGridBound: (() -> Unit)? = null
        val requests = mutableListOf<PublicCreditPageRequest>()
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    EntityBrowseSurface(
                        visibleState = state.value, sourceType = "movie", routeIdentity = "fixture",
                        ownerKey = "owner", ownerAdmitted = true, watchedKeys = emptySet(),
                        fullyWatchedSeriesKeys = emptySet(), gridConsentObserved = true,
                        ownerIsCurrent = { true }, gridConsentIsCurrent = { true },
                        routeIsCurrent = { routeCurrent.value },
                        onBack = {}, onOpenMeta = { opened += it }, onRetry = {},
                        onGridActionBound = { bound = it },
                        onShelfActionBound = { shelfBound = it },
                        onViewAllActionBound = { rail, action -> viewAllBound[rail.creditRailKey()] = action },
                        onGridBackActionBound = { closeGridBound = it },
                        onPublicPageAction = { rail, window, action, current ->
                            val old = state.value
                            val catalogue = old.publicCatalogue!!
                            val media = rail.mediaType.publicCreditMedia()
                            if (current() && catalogue.windows[media] === window) {
                                catalogue.begin(media, action)?.let { admitted ->
                                    state.value = old.copy(publicCatalogue = admitted.catalogue)
                                    admitted.request?.let { request ->
                                        requests += request.page
                                        val result = if (requests.size == 1) null else PublicCreditPage(PublicCredits(listOf(older)), null)
                                        state.value = state.value.copy(publicCatalogue = admitted.catalogue.finish(request, result))
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }
        compose.onAllNodesWithContentDescription("View All").assertCountEquals(1)
        val oldShelfClick = assertNotNull(shelfBound)
        val movieRailKey = state.value.data.rails.single { it.items.any { item -> item === movie } }.creditRailKey()
        val oldViewAllNodeId = compose.onNodeWithContentDescription("View All").fetchSemanticsNode().id
        val oldViewAll = assertNotNull(viewAllBound[movieRailKey])
        compose.onNodeWithContentDescription("View All").performClick()
        compose.onNodeWithTag("public_entity_next").assertIsDisplayed()
        val previousClick = assertNotNull(bound)
        compose.runOnIdle { oldShelfClick(movie); assertTrue(opened.isEmpty()) }
        // Another destination can cover the grid during a transition while
        // the owner remains valid. Preserve its context but deny stale actions.
        compose.runOnIdle { routeCurrent.value = false; previousClick(movie) }
        compose.onNodeWithTag("public_entity_next").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertTrue(requests.isEmpty())
            assertTrue(opened.isEmpty())
            routeCurrent.value = true
        }
        compose.onNodeWithTag("public_entity_next").performClick()
        compose.onNodeWithTag("public_entity_retry").assertIsDisplayed()
        compose.onNodeWithText("Could not load this page. You can try again.").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(cursor), requests.map { it.after }) }

        compose.onNodeWithTag("public_entity_retry").performClick()
        compose.onNodeWithTag("poster_grid_title_${older.id}").assertIsDisplayed()
        compose.onNodeWithTag("poster_grid_title_${movie.id}").assertDoesNotExist()
        compose.onNodeWithTag("public_entity_next").assertDoesNotExist()
        compose.onNodeWithTag("public_entity_previous").assertIsDisplayed()
        compose.onNodeWithText("No more verified titles from this source.").assertIsDisplayed()
        compose.runOnIdle {
            previousClick(movie)
            assertTrue(opened.isEmpty())
            assertEquals(listOf(cursor, cursor), requests.map { it.after })
        }
        val currentClick = assertNotNull(bound)
        compose.runOnIdle { routeCurrent.value = false; currentClick(older); assertTrue(opened.isEmpty()) }
        compose.onNodeWithTag("poster_grid_title_${older.id}").assertIsDisplayed()
        compose.runOnIdle { routeCurrent.value = true }
        compose.onNodeWithTag("poster_grid_title_${older.id}").assertIsDisplayed()
        // The observed cover/return rotates the action epoch even though the
        // selected rail and page remain exactly the same.
        compose.runOnIdle { currentClick(older); assertTrue(opened.isEmpty()) }

        val beforeClose = assertNotNull(bound)
        val close = assertNotNull(closeGridBound)
        compose.runOnIdle {
            close()
            oldViewAll() // stale pre-grid action cannot reopen during the same frame
            oldShelfClick(movie)
            beforeClose(older)
            assertTrue(opened.isEmpty())
        }
        compose.onNodeWithTag("credit_rail_grid").assertDoesNotExist()
        val freshViewAllNode = compose.onNodeWithContentDescription("View All").assertIsDisplayed().fetchSemanticsNode()
        assertTrue(freshViewAllNode.id != oldViewAllNodeId, "View All must be a fresh, attached UI node")
        val freshViewAll = assertNotNull(viewAllBound[movieRailKey])
        assertTrue(freshViewAll !== oldViewAll, "View All must bind the current shelf action")
        val freshShelf = assertNotNull(shelfBound)
        compose.runOnIdle {
            freshShelf(movie.copy())
            assertTrue(opened.isEmpty())
            freshShelf(movie)
            assertSame(movie, opened.single())
        }
        compose.onNodeWithContentDescription("View All").performClick()
        compose.onNodeWithTag("poster_grid_title_${older.id}").assertIsDisplayed()
        compose.runOnIdle {
            beforeClose(older)
            close() // retained prior-grid Back cannot close the reopened rail
            assertEquals(1, opened.size)
        }
        compose.onNodeWithTag("credit_rail_grid").assertIsDisplayed()
        compose.onNodeWithTag("poster_grid_title_${older.id}").performClick()
        compose.runOnIdle { assertEquals(2, opened.size); assertSame(older, opened.last()) }
        capture("phone-older-terminal")
        compose.onNodeWithTag("public_entity_previous").performClick()
        compose.onNodeWithTag("poster_grid_title_${movie.id}").assertIsDisplayed()
        compose.runOnIdle { assertEquals(2, requests.size) }
        compose.onNodeWithTag("credit_rail_back").performClick()
        compose.onNodeWithTag("credit_rail_grid").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-rUS-w900dp-h1100dp-port")
    fun missingVerifiedTvBucketIsExplicitAndTypedAndRevokedGridCannotOpen() {
        val state = mutableStateOf(fixture(), referentialEqualityPolicy())
        val consent = mutableStateOf(true)
        val requests = mutableListOf<PublicCreditPageRequest>()
        val opened = mutableListOf<MetaPreview>()
        var bound: ((MetaPreview) -> Unit)? = null
        compose.setContent {
            NuvioTheme {
                EntityBrowseSurface(
                    visibleState = state.value, sourceType = "movie", routeIdentity = "fixture",
                    ownerKey = "owner", ownerAdmitted = true, watchedKeys = emptySet(),
                    fullyWatchedSeriesKeys = emptySet(), gridConsentObserved = consent.value,
                    ownerIsCurrent = { true }, gridConsentIsCurrent = { consent.value },
                    onBack = {}, onOpenMeta = { opened += it }, onRetry = {},
                    onGridActionBound = { bound = it },
                    onPublicPageAction = { rail, window, action, current ->
                        val catalogue = state.value.publicCatalogue!!
                        val media = rail.mediaType.publicCreditMedia()
                        if (current() && catalogue.windows[media] === window) {
                            catalogue.begin(media, action)?.let { admitted ->
                                val request = admitted.request!!
                                requests += request.page
                                state.value = state.value.copy(
                                    publicCatalogue = admitted.catalogue.finish(request, PublicCreditPage(PublicCredits(listOf(series)), null)),
                                )
                            }
                        }
                    },
                )
            }
        }
        compose.runOnIdle { assertTrue(requests.isEmpty()) }
        compose.onNodeWithTag("public_entity_empty_browse:TV").performClick()
        compose.onNodeWithText("No verified titles in this page.").assertIsDisplayed()
        compose.onNodeWithTag("public_entity_next").performClick()
        compose.onNodeWithTag("poster_grid_title_${series.id}").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(PublicCreditMedia.SERIES, requests.single().media)
            assertEquals(cursor, requests.single().after)
        }
        capture("tablet-tv-terminal")
        val previousClick = assertNotNull(bound)
        compose.runOnIdle {
            consent.value = false
            previousClick(series)
            assertTrue(opened.isEmpty())
        }
        compose.onNodeWithTag("credit_rail_grid").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-rUS-w600dp-h360dp-land")
    fun compactLandscapeRtlLargeTextKeepsPageActionsAndGridReachable() {
        val window = mutableStateOf(
            PublicEntityWindow(
                initialInfo = PublicCreditPageInfo(cursor),
                items = listOf(older),
                currentAfter = cursor,
                nextCursor = PublicCreditPageCursor("2020", "Q11"),
                canNext = true,
                history = listOf(null),
                failedIntent = PublicEntityPageIntent(
                    PublicCreditPageRequest(100, PublicCreditMedia.MOVIE, PublicCreditPageCursor("2020", "Q11")),
                    listOf(null, cursor), false,
                ),
            ),
        )
        val actions = mutableListOf<PublicEntityPageAction>()
        var actualDensity = 0f
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                actualDensity = density.density
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fontScale = 2f),
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                ) {
                    CreditRailGrid(
                        title = "Movies", subtitle = "Fixture studio", items = window.value.items.orEmpty(),
                        watchedKeys = emptySet(), fullyWatchedSeriesKeys = emptySet(), onBack = {}, onOpenMeta = {},
                        pageCountOnly = true,
                        pageFooter = {
                            PublicEntityPaginationFooter(window.value, false, false) { action ->
                                actions += action
                                if (action == PublicEntityPageAction.RETRY) {
                                    window.value = window.value.copy(failedIntent = null, nextCursor = null, canNext = false)
                                }
                            }
                        },
                    )
                }
            }
        }
        fun assertFullTarget(tag: String) {
            val node = compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode()
            val bounds = node.boundsInRoot
            val minimum = 48f * actualDensity - 1f // one physical rounding pixel
            val geometry = "bounds=$bounds size=${node.size} minimum=${minimum}px"
            assertTrue(bounds.width >= minimum && bounds.height >= minimum, "Undersized action: $tag ($geometry)")
            assertTrue(bounds.width >= node.size.width - 1f && bounds.height >= node.size.height - 1f,
                "Clipped action: $tag ($geometry)")
        }
        fun assertGridViewport() {
            val viewport = compose.onNodeWithTag("credit_rail_grid").assertIsDisplayed().fetchSemanticsNode()
            assertTrue(viewport.boundsInRoot.height >= 48f * actualDensity - 1f,
                "Pagination and title consumed the whole poster viewport")
        }
        fun assertStatus(text: String) {
            val layout = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> assertTrue(action(layout)) }
            val result = layout.single()
            assertEquals(2f, result.layoutInput.density.fontScale)
            assertEquals(LayoutDirection.Rtl, result.layoutInput.layoutDirection)
            assertTrue(!result.hasVisualOverflow, "Status text clipped: $text")
        }
        assertFullTarget("credit_rail_back")
        assertGridViewport()
        assertStatus("Could not load this page. You can try again.")
        assertFullTarget("public_entity_first")
        assertFullTarget("public_entity_previous")
        assertFullTarget("public_entity_retry")
        compose.onNodeWithTag("public_entity_retry").performClick()
        compose.runOnIdle { assertEquals(listOf(PublicEntityPageAction.RETRY), actions) }
        assertStatus("No more verified titles from this source.")
        assertFullTarget("public_entity_previous")
        assertFullTarget("public_entity_first")
        compose.onNodeWithTag("public_entity_retry").assertDoesNotExist()
        assertGridViewport()
        capture("landscape-rtl-terminal")
    }

    private fun capture(name: String) {
        val image = compose.onNodeWithTag("credit_rail_screen").captureToImage().asAndroidBitmap()
        try {
            if (System.getenv("GITHUB_ACTIONS") == "true") {
                val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
                val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
                check(dir.mkdirs() || dir.isDirectory)
                File(dir, "entity-public-catalogue-$name.png").outputStream().use {
                    check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }
        } finally { image.recycle() }
    }
}
