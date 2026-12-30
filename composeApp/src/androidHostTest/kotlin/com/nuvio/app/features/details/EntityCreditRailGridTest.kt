package com.nuvio.app.features.details

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.TmdbEntityBrowseData
import com.nuvio.app.features.tmdb.TmdbEntityHeader
import com.nuvio.app.features.tmdb.TmdbEntityKind
import com.nuvio.app.features.tmdb.TmdbEntityMediaType
import com.nuvio.app.features.tmdb.TmdbEntityRail
import com.nuvio.app.features.tmdb.TmdbEntityRailType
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
class EntityCreditRailGridTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun phoneLongRailOpensExactLoadedGridSurvivesSavedStateAndBackClosesLocalMode() {
        val data = fixture()
        val opened = mutableListOf<MetaPreview>()
        var routeBacks = 0
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    EntityBrowseSurface(
                        visibleState = EntityBrowseUiState.Success(data),
                        sourceType = "movie",
                        routeIdentity = "fixture",
                        ownerKey = "fixture-owner",
                        ownerAdmitted = true,
                        watchedKeys = emptySet(),
                        fullyWatchedSeriesKeys = emptySet(),
                        gridConsentObserved = true,
                        ownerIsCurrent = { true },
                        gridConsentIsCurrent = { true },
                        onBack = { routeBacks++ },
                        onOpenMeta = { opened += it },
                        onRetry = {},
                    )
                }
            }
        }
        compose.onAllNodesWithContentDescription("View All").assertCountEquals(1)
        compose.onNodeWithContentDescription("View All").performClick()
        compose.onNodeWithTag("credit_rail_grid").assertIsDisplayed()
        compose.onNodeWithText("8 loaded titles · Fixture studio").assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("credit_rail_grid").assertIsDisplayed()
        capture("phone-large-text")
        val last = data.rails.first().items.last()
        compose.onNodeWithTag("credit_rail_grid").performScrollToIndex(7)
        compose.onNodeWithTag("poster_grid_title_${last.id}").performClick()
        compose.runOnIdle { assertSame(last, opened.single()) }
        compose.onNodeWithTag("credit_rail_back").performClick()
        compose.onNodeWithTag("credit_rail_grid").assertDoesNotExist()
        compose.onAllNodesWithContentDescription("View All").assertCountEquals(1)
        compose.runOnIdle { assertEquals(0, routeBacks) }
    }

    @Test
    @Config(qualifiers = "en-rUS-w900dp-h1100dp-port")
    fun tabletGridUsesMultipleColumnsAndQueuedClickCannotOpenAfterConsentRevocation() {
        val data = fixture()
        val consent = mutableStateOf(true)
        val opened = mutableListOf<MetaPreview>()
        compose.setContent {
            NuvioTheme {
                EntityBrowseSurface(
                    visibleState = EntityBrowseUiState.Success(data),
                    sourceType = "movie",
                    routeIdentity = "fixture",
                    ownerKey = "fixture-owner",
                    ownerAdmitted = true,
                    watchedKeys = emptySet(),
                    fullyWatchedSeriesKeys = emptySet(),
                    gridConsentObserved = consent.value,
                    ownerIsCurrent = { true },
                    gridConsentIsCurrent = { consent.value },
                    onBack = {},
                    onOpenMeta = { opened += it },
                    onRetry = {},
                )
            }
        }
        compose.onNodeWithContentDescription("View All").performClick()
        compose.onNodeWithTag("credit_rail_grid").assertIsDisplayed()
        val firstFour = data.rails.first().items.take(4).map { item ->
            compose.onNodeWithTag("poster_grid_title_${item.id}").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }
        assertTrue(firstFour.zipWithNext().all { (left, right) ->
            left.left < right.left && kotlin.math.abs(left.top - right.top) <= 1f
        }, "Tablet should show four or more distinct tiles in the first row")
        capture("tablet")
        val node = compose.onNodeWithTag("poster_grid_title_${data.rails.first().items.first().id}")
        val queuedClick = assertNotNull(node.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        compose.runOnIdle {
            consent.value = false
            queuedClick()
            assertTrue(opened.isEmpty())
        }
        compose.onNodeWithTag("credit_rail_grid").assertDoesNotExist()
        compose.onAllNodesWithContentDescription("View All").assertCountEquals(0)
    }

    @Test
    fun replacingOwnerWithSameTypedRailDoesNotRestoreOldSelectionOrQueuedAction() {
        val owner = mutableStateOf<String?>("A")
        val data = mutableStateOf(fixture(), referentialEqualityPolicy())
        val opened = mutableListOf<MetaPreview>()
        var boundGridAction: ((MetaPreview) -> Unit)? = null
        compose.setContent {
            NuvioTheme {
                EntityBrowseSurface(
                    visibleState = EntityBrowseUiState.Success(data.value),
                    sourceType = "movie",
                    routeIdentity = "same-route",
                    ownerKey = owner.value,
                    ownerAdmitted = owner.value != null,
                    watchedKeys = emptySet(),
                    fullyWatchedSeriesKeys = emptySet(),
                    gridConsentObserved = true,
                    ownerIsCurrent = { owner.value != null },
                    gridConsentIsCurrent = { true },
                    onBack = {},
                    onOpenMeta = { opened += it },
                    onRetry = {},
                    onGridActionBound = { boundGridAction = it },
                )
            }
        }
        compose.onNodeWithContentDescription("View All").performClick()
        compose.onNodeWithTag("credit_rail_grid").assertIsDisplayed()
        val previous = data.value.rails.first().items.first()
        val previousNode = compose.onNodeWithTag("poster_grid_title_${previous.id}")
        // While attached, the actual semantics click must deny the revoked owner.
        val attachedClick = assertNotNull(previousNode.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        // Capture the exact application action before disposal, not the framework's
        // mutable click-sound wrapper whose Modifier node cannot be used after detachment.
        val queuedClick = assertNotNull(boundGridAction)
        compose.runOnIdle {
            owner.value = null
            attachedClick()
            assertTrue(opened.isEmpty())
        }
        compose.onNodeWithTag("credit_rail_grid").assertDoesNotExist()
        compose.runOnIdle {
            data.value = fixture()
            owner.value = "B"
        }
        compose.onNodeWithTag("credit_rail_grid").assertDoesNotExist()
        // The replacement owner must opt in explicitly, even when the typed rail
        // and every media ID look identical to the retired publication.
        compose.onNodeWithContentDescription("View All").performClick()
        compose.onNodeWithTag("credit_rail_grid").assertIsDisplayed()
        compose.runOnIdle {
            queuedClick(previous)
            assertTrue(opened.isEmpty())
        }
        val current = data.value.rails.first().items.first()
        compose.onNodeWithTag("poster_grid_title_${current.id}").performClick()
        compose.runOnIdle { assertSame(current, opened.single()) }
    }

    private fun fixture(): TmdbEntityBrowseData = TmdbEntityBrowseData(
        header = TmdbEntityHeader(0, TmdbEntityKind.COMPANY, "Fixture studio", null, null, null, null),
        rails = listOf(
            TmdbEntityRail(
                TmdbEntityMediaType.MOVIE, TmdbEntityRailType.RECENT,
                List(8) { i -> MetaPreview("tt-grid-$i", "movie", "Film $i") },
                hasMore = true,
            ),
            TmdbEntityRail(
                TmdbEntityMediaType.TV, TmdbEntityRailType.RECENT,
                List(2) { i -> MetaPreview("tt-series-$i", "series", "Series $i") },
                hasMore = true,
            ),
        ),
    )

    private fun capture(name: String) {
        val image = compose.onNodeWithTag("credit_rail_screen").captureToImage().asAndroidBitmap()
        try {
            if (System.getenv("GITHUB_ACTIONS") == "true") {
                val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
                val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
                check(dir.mkdirs() || dir.isDirectory)
                File(dir, "entity-credit-grid-$name.png").outputStream().use {
                    check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }
        } finally { image.recycle() }
    }
}
