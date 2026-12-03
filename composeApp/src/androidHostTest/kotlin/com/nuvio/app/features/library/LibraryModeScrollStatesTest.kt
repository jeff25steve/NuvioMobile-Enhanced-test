package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LibraryModeScrollStatesTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun gridAndTitleListKeepIndependentAnchorsWithinSavedAndDownloaded() {
        lateinit var states: LibraryModeScrollStates
        lateinit var scope: CoroutineScope
        compose.setContent {
            states = rememberLibraryModeScrollStates()
            scope = rememberCoroutineScope()
            Column {
                LazyColumn(
                    state = states.forMode(LibraryViewMode.Saved, LibraryLayoutMode.VERTICAL),
                    modifier = Modifier.height(160.dp),
                ) {
                    items(30, key = { "saved-grid-$it" }) {
                        Text("Grid $it", modifier = Modifier.height(40.dp))
                    }
                }
            }
        }
        compose.runOnIdle { scope.launch { states.savedGrid.scrollToItem(8) } }
        compose.waitUntil(5_000) { states.savedGrid.firstVisibleItemIndex == 8 }
        compose.runOnIdle { assertEquals(0, states.savedList.firstVisibleItemIndex) }
        compose.runOnIdle { assertEquals(0, states.downloadedGrid.firstVisibleItemIndex) }
        compose.runOnIdle { assertEquals(0, states.downloadedList.firstVisibleItemIndex) }
    }

    @Test
    fun switchingDestinationsRestoresEachIndependentScrollPosition() {
        var mode by mutableStateOf(LibraryViewMode.Saved)
        lateinit var states: LibraryModeScrollStates
        lateinit var scope: CoroutineScope
        compose.setContent {
            states = rememberLibraryModeScrollStates()
            scope = rememberCoroutineScope()
            Column {
                LazyColumn(state = states.forMode(mode), modifier = Modifier.height(160.dp)) {
                    items(30) { Text("${mode.name} $it", modifier = Modifier.height(40.dp)) }
                }
            }
        }
        compose.runOnIdle { scope.launch { states.saved.scrollToItem(6) } }
        compose.waitUntil(5_000) { states.saved.firstVisibleItemIndex == 6 }
        compose.runOnIdle { mode = LibraryViewMode.Downloaded }
        compose.waitForIdle()
        compose.runOnIdle { scope.launch { states.downloaded.scrollToItem(11) } }
        compose.waitUntil(5_000) { states.downloaded.firstVisibleItemIndex == 11 }
        compose.runOnIdle { mode = LibraryViewMode.Saved }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(6, states.saved.firstVisibleItemIndex) }
        compose.runOnIdle { mode = LibraryViewMode.Downloaded }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(11, states.downloaded.firstVisibleItemIndex) }
        compose.runOnIdle { assertEquals(8, states.all().distinct().size) }
    }
}
