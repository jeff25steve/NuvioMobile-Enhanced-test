package com.nuvio.app.features.catalog

import android.app.Application
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.DuplicateSafeLazyEntry
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.home.MetaPreview
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Native Compose grid exercises the exact production key-selection seam. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h640dp-port")
class CatalogPageProjectionGridTest {
    @get:Rule val compose = createComposeRule()

    private val source = mutableStateOf<List<MetaPreview>>(emptyList())
    private var publication by mutableIntStateOf(0)
    private lateinit var grid: LazyGridState
    private lateinit var entries: List<DuplicateSafeLazyEntry<MetaPreview>>

    private fun item(id: String, type: String = "movie") =
        MetaPreview(id, type, "Fixture $id", poster = "https://fixture.invalid/$id")

    private fun append(
        projection: CatalogPageProjection,
        page: List<MetaPreview>,
        pattern: String = "",
    ): CatalogProjectedItems {
        val selection = projection.select(page.withCatalogStableKeys())
        val result = selection.project(pattern)
        assertTrue(projection.commit(selection, result, pattern))
        return result
    }

    private fun fixture(initial: List<MetaPreview>) {
        source.value = initial
        compose.setContent {
            NuvioTheme {
                val current = rememberCatalogKeyedEntries(source.value)
                // A duplicate-only page still updates publication/cursor state.
                val observedPublication = publication
                grid = rememberLazyGridState()
                SideEffect { entries = current }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    state = grid,
                    modifier = Modifier.fillMaxSize().testTag("fixture_catalog_grid"),
                ) {
                    items(items = current, key = { it.lazyKey }) { entry ->
                        var pressed by remember { mutableIntStateOf(0) }
                        Box(
                            Modifier.fillMaxWidth().height(80.dp)
                                .testTag("fixture_row_${entry.lazyKey}")
                                .clickable { pressed++ },
                        ) {
                            Text("${entry.value.name} | $pressed | $observedPublication")
                        }
                    }
                }
            }
        }
    }

    @Test fun pagedGridKeepsKeysAndRememberedItemAcrossPageAndPatternChanges() {
        val projection = CatalogPageProjection()
        val initial = append(projection, (0 until 40).map { item("tt$it") })
        fixture(initial)
        compose.onNodeWithTag("fixture_catalog_grid").performScrollToIndex(20)
        val row = compose.onNodeWithTag("fixture_row_movie:tt20")
        row.assertIsDisplayed().performClick()
        row.assertTextContains("Fixture tt20 | 1 | 0")
        compose.runOnIdle {
            assertSame(initial.keyedEntries, entries)
            val index = grid.firstVisibleItemIndex
            assertEquals(20, index)
            source.value = append(projection, listOf(item("tt20")) + (40 until 75).map { item("tt$it") })
            publication++
        }
        row.assertIsDisplayed().assertTextContains("Fixture tt20 | 1 | 1")
        compose.runOnIdle {
            assertEquals(20, grid.firstVisibleItemIndex)
            assertSame(initial.keyedEntries[20], entries[20])
            val before = source.value
            val duplicate = append(projection, listOf(item("tt20")))
            assertSame(before, duplicate)
            source.value = duplicate
            publication++
        }
        row.assertIsDisplayed().assertTextContains("Fixture tt20 | 1 | 2")
        compose.runOnIdle {
            source.value = append(projection, emptyList(), "https://art.invalid/{type}/{id}")
            publication++
        }
        row.assertIsDisplayed().assertTextContains("Fixture tt20 | 1 | 3")
        compose.runOnIdle {
            assertEquals(20, grid.firstVisibleItemIndex)
            assertEquals("movie:tt20", entries[20].lazyKey)
            assertEquals("https://art.invalid/movie/tt20", entries[20].value.poster)
        }
        // Index 40 is the first row of the next immutable page.
        compose.onNodeWithTag("fixture_catalog_grid").performScrollToIndex(40)
        compose.onNodeWithTag("fixture_row_movie:tt40").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals("movie:tt40", entries[40].lazyKey)
            assertEquals(75, entries.size)
        }
    }

    @Test fun ordinaryListStillUsesCollisionSafeKeysWhenSwitchingFromPagedGrid() {
        val projection = CatalogPageProjection()
        val first = append(projection, listOf(item("shared"), item("shared", "series")))
        fixture(first)
        compose.onNodeWithTag("fixture_row_movie:shared").assertIsDisplayed()
        compose.onNodeWithTag("fixture_row_series:shared").assertIsDisplayed()
        compose.runOnIdle {
            source.value = listOf(item("shared"), item("shared"), item("shared#0"), item("shared", "series"))
            publication++
        }
        compose.onNodeWithTag("fixture_row_movie:shared#1").assertIsDisplayed()
        compose.onNodeWithTag("fixture_row_movie:shared#2").assertIsDisplayed()
        compose.onNodeWithTag("fixture_row_movie:shared#0").assertIsDisplayed()
        compose.onNodeWithTag("fixture_row_series:shared").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(
                listOf("movie:shared#1", "movie:shared#2", "movie:shared#0", "series:shared"),
                entries.map { it.lazyKey },
            )
            // A different paged owner has its own independent seen index.
            val nextOwner = CatalogPageProjection()
            source.value = append(nextOwner, listOf(item("shared"), item("new")))
            publication++
        }
        compose.onNodeWithTag("fixture_row_movie:shared").assertIsDisplayed()
        compose.onNodeWithTag("fixture_row_movie:new").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf("movie:shared", "movie:new"), entries.map { it.lazyKey }) }
    }
}
