package com.nuvio.app.features.catalog

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.navigation.LocalUseNativeNavigation
import java.io.File
import kotlin.test.assertEquals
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
class CatalogReturnToStartTest {
    @get:Rule val compose = createComposeRule()

    private val target = CatalogTarget.Addon("https://fixture.invalid/manifest.json", "movie", "first")
    private val firstOwner = CatalogStateOwner(target, false)
    private val secondOwner = CatalogStateOwner(target.copy(catalogId = "second"), false)
    private fun state(owner: CatalogStateOwner, generation: Long) = CatalogUiState(
        items = List(48) { MetaPreview("fixture-$it", "movie", "Fixture $it") },
        owner = owner,
        publicationGeneration = generation,
    )

    private val owner = mutableStateOf(firstOwner)
    private val observed = mutableStateOf(state(firstOwner, 1))
    private val currentPublication = mutableStateOf(observed.value)
    private val settingsCurrent = mutableStateOf(true)
    private val active = mutableStateOf(true)
    private val fixtureContentType = mutableStateOf(CATALOG_POSTER_CONTENT_TYPE)
    private lateinit var grid: LazyGridState
    private lateinit var action: CatalogReturnToStartAction
    private var density = 0f
    private var backCount = 0

    private fun fixture(columns: Int, fontScale: Float) {
        compose.setContent {
            NuvioTheme {
                val currentDensity = LocalDensity.current
                CompositionLocalProvider(
                    LocalUseNativeNavigation provides false,
                    LocalDensity provides Density(currentDensity.density, fontScale = fontScale),
                ) {
                    density = LocalDensity.current.density
                    grid = rememberLazyGridState()
                    val fixtureItems = observed.value.items
                    val contentType = fixtureContentType.value
                    action = rememberCatalogReturnToStart(
                        gridState = grid,
                        observed = observed.value,
                        owner = owner.value,
                        screenActive = active.value,
                        currentPublication = { currentPublication.value },
                        settingsCurrent = { settingsCurrent.value },
                        currentPosterVisible = {
                            grid.layoutInfo.visibleItemsInfo.any { info ->
                                catalogVisiblePosterMatchesCurrent(info.index, info.key, info.contentType) {
                                    fixtureItems.getOrNull(it)?.stableKey()
                                }
                            }
                        },
                    )
                    Column(Modifier.fillMaxSize()) {
                        CatalogHeader(
                            title = "Fixture catalog",
                            subtitle = "Fixture provider",
                            modifier = Modifier.testTag("fixture_catalog_header"),
                            onBack = { backCount++ },
                            showReturnToStart = action.visible,
                            onReturnToStart = action.onClick,
                        )
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(columns),
                            state = grid,
                            modifier = Modifier.weight(1f).fillMaxWidth().testTag("fixture_catalog_grid"),
                        ) {
                            items(
                                count = fixtureItems.size,
                                key = { fixtureItems[it].stableKey() },
                                contentType = { contentType },
                            ) { index ->
                                Box(Modifier.fillMaxWidth().height(80.dp)) { Text("Fixture $index") }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun browse(index: Int): Pair<Int, Int> {
        compose.onNodeWithTag("fixture_catalog_grid").performScrollToIndex(index)
        compose.waitUntil(5_000) { grid.firstVisibleItemIndex > 0 }
        return compose.runOnIdle { grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset }
    }

    private fun assertPosition(position: Pair<Int, Int>) {
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(position, grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset)
        }
    }

    private fun expectStart() {
        compose.waitUntil(5_000) { grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0 }
        compose.onNodeWithTag("catalog_return_to_start").assertDoesNotExist()
    }

    @Test
    fun phoneLargeTextHeaderOffersOneAccessibleReturnOnlyAfterFirstRowLeaves() {
        fixture(columns = 2, fontScale = 2f)
        expectStart()
        browse(24)
        compose.onNodeWithTag("catalog_return_to_start").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back to top").assertIsDisplayed()
        compose.onNodeWithText("Fixture catalog").assertIsDisplayed()
        val bounds = compose.onNodeWithTag("catalog_return_to_start").fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.height >= 48 * density - 1f && bounds.width >= 48 * density - 1f)
        capture("phone-large-text")
        // A still-populated state cannot expose the action against the wrong
        // real layout content type while replacement is being measured.
        compose.runOnIdle { fixtureContentType.value = "catalog-skeleton" }
        compose.onNodeWithTag("catalog_return_to_start").assertDoesNotExist()
        compose.runOnIdle { fixtureContentType.value = CATALOG_POSTER_CONTENT_TYPE }
        compose.onNodeWithTag("catalog_return_to_start").performClick()
        expectStart()
        compose.runOnIdle { assertEquals(0, backCount) }
    }

    @Test
    @Config(qualifiers = "en-rUS-w900dp-h580dp-land")
    fun tabletQueuedOldOwnerGenerationAndFilterActionsCannotMoveCurrentGrid() {
        fixture(columns = 6, fontScale = 1f)
        val position = browse(30)
        val oldAction = action.onClick
        val second = state(secondOwner, 2)
        // The click is queued under the old publication, then a different owner
        // is admitted in the same main-dispatcher turn before the effect runs.
        compose.runOnIdle {
            oldAction()
            currentPublication.value = second
            owner.value = secondOwner
            observed.value = second
        }
        assertPosition(position)
        compose.runOnIdle { oldAction() }
        assertPosition(position)

        val beforeNewGeneration = action.onClick
        val next = second.copy(publicationGeneration = 3)
        compose.runOnIdle {
            currentPublication.value = next
            beforeNewGeneration()
        }
        assertPosition(position)
        compose.runOnIdle { observed.value = next }
        compose.waitForIdle()
        compose.runOnIdle { beforeNewGeneration() }
        assertPosition(position)

        val beforeSameGenerationPublication = action.onClick
        val sameGenerationNewList = next.copy(items = next.items.map { it.copy(name = "Updated " + it.name) })
        compose.runOnIdle {
            currentPublication.value = sameGenerationNewList
            beforeSameGenerationPublication()
        }
        assertPosition(position)
        compose.runOnIdle { observed.value = sameGenerationNewList }
        compose.waitForIdle()
        compose.runOnIdle { beforeSameGenerationPublication() }
        assertPosition(position)

        val beforeEqualListPublication = action.onClick
        val equalContentNewList = sameGenerationNewList.copy(
            items = sameGenerationNewList.items.toList(),
            isLoading = !sameGenerationNewList.isLoading,
        )
        assertTrue(equalContentNewList.items !== sameGenerationNewList.items)
        assertEquals(equalContentNewList.items, sameGenerationNewList.items)
        compose.runOnIdle {
            currentPublication.value = equalContentNewList
            beforeEqualListPublication()
        }
        assertPosition(position)
        compose.runOnIdle { observed.value = equalContentNewList }
        compose.waitForIdle()
        compose.runOnIdle { beforeEqualListPublication() }
        assertPosition(position)

        val beforeFilter = action.onClick
        compose.runOnIdle {
            settingsCurrent.value = false
            beforeFilter()
        }
        assertPosition(position)
        compose.runOnIdle { settingsCurrent.value = true }
        val beforeInactive = action.onClick
        compose.runOnIdle {
            beforeInactive()
            active.value = false
        }
        compose.onNodeWithTag("catalog_return_to_start").assertDoesNotExist()
        compose.runOnIdle { active.value = true }
        compose.waitForIdle()
        assertPosition(position)
        compose.runOnIdle { beforeInactive() }
        assertPosition(position)
        capture("tablet-current")
        compose.onNodeWithTag("catalog_return_to_start").performClick()
        expectStart()
    }

    @Test
    fun editorPreviewNeverDisplaysOrInvokesProductionReturn() {
        var returns = 0
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalUseNativeNavigation provides false) {
                    CatalogHeader(
                        title = "Preview catalog",
                        subtitle = "Preview provider",
                        onBack = {},
                        previewMode = true,
                        showReturnToStart = true,
                        onReturnToStart = { returns++ },
                    )
                }
            }
        }
        compose.onNodeWithTag("catalog_return_to_start").assertDoesNotExist()
        compose.onNodeWithText("Preview catalog").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, returns) }
    }

    private fun capture(name: String) {
        val image = compose.onNodeWithTag("fixture_catalog_header").captureToImage().asAndroidBitmap()
        try {
            if (System.getenv("GITHUB_ACTIONS") == "true") {
                val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
                val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
                check(dir.mkdirs() || dir.isDirectory)
                File(dir, "catalog-return-to-start-$name.png").outputStream().use {
                    check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }
        } finally { image.recycle() }
    }
}
