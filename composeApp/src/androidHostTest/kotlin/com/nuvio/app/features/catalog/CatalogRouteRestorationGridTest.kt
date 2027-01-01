package com.nuvio.app.features.catalog

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.home.MetaPreview
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Native LazyGrid consumes the exact production route-restore scroll seam. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h640dp-port")
class CatalogRouteRestorationGridTest {
    @get:Rule val compose = createComposeRule()

    private val owner = CatalogStateOwner(
        CatalogTarget.Addon("https://fixture.invalid/manifest.json", "movie", "popular"),
        false, 1L,
    )
    private val projection = CatalogPageProjection()
    private val items = run {
        val page = projection.select(List(300) {
            MetaPreview("tt$it", "movie", "Fixture $it")
        }.withCatalogStableKeys())
        page.project("").also { assertTrue(projection.commit(page, it, "")) }
    }
    private val publication = mutableStateOf(CatalogUiState(items = items, owner = owner))
    private val active = mutableStateOf(false)
    private val unrelated = mutableIntStateOf(0)
    private lateinit var grid: LazyGridState
    private var pending = false

    private fun fixture() {
        compose.setContent {
            NuvioTheme {
                grid = rememberLazyGridState()
                val observed = publication.value
                val keyed = rememberCatalogKeyedEntries(observed.items)
                val restoring = rememberCatalogRouteRestorePending(grid, owner, observed, active.value)
                SideEffect { pending = restoring }
                val counter = unrelated.intValue
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    state = grid,
                    modifier = Modifier.fillMaxSize().testTag("fixture_restored_grid"),
                ) {
                    items(items = keyed, key = { it.lazyKey }) { row ->
                        Box(Modifier.fillMaxWidth().height(80.dp).testTag("fixture_restored_${row.lazyKey}")) {
                            Text("${row.value.name} | $counter")
                        }
                    }
                }
            }
        }
    }

    @Test fun deepPositionRestoresOnlyWhenActiveAndDoesNotSnapBackAfterUserScroll() {
        fixture()
        compose.runOnIdle {
            assertEquals(0, grid.firstVisibleItemIndex)
            publication.value = publication.value.copy(
                publicationGeneration = 2,
                restoredScrollPosition = CatalogScrollPosition(210, 17),
            )
        }
        compose.runOnIdle {
            assertEquals(0, grid.firstVisibleItemIndex)
            assertTrue(pending)
            active.value = true
        }
        compose.onNodeWithTag("fixture_restored_movie:tt210").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(210, grid.firstVisibleItemIndex)
            assertEquals(17, grid.firstVisibleItemScrollOffset)
            assertFalse(pending)
        }
        compose.onNodeWithTag("fixture_restored_grid").performScrollToIndex(240)
        compose.runOnIdle {
            assertEquals(240, grid.firstVisibleItemIndex)
            unrelated.intValue++
        }
        compose.runOnIdle {
            assertEquals(240, grid.firstVisibleItemIndex)
            assertFalse(pending)
        }
    }

    @Test fun invalidPositionNeverScrollsBeyondTheAcceptedSnapshot() {
        fixture()
        compose.runOnIdle {
            active.value = true
            publication.value = publication.value.copy(
                publicationGeneration = 2,
                restoredScrollPosition = CatalogScrollPosition(300, 17),
            )
        }
        compose.runOnIdle {
            assertEquals(0, grid.firstVisibleItemIndex)
            assertFalse(pending)
        }
    }
}
