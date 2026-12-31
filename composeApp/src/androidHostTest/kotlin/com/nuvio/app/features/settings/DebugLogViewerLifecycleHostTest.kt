package com.nuvio.app.features.settings

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import com.nuvio.app.core.logging.InAppLogEntry
import com.nuvio.app.core.logging.InAppLogLevel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DebugLogViewerLifecycleHostTest {
    private fun entry(message: String) = InAppLogEntry("time", InAppLogLevel.Info, "App", "App", message, message)

    @Test
    fun inactiveViewerHasNoLogSubscriptionAndReopeningUsesLatestSnapshot() = runBlocking {
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val applier = object : AbstractApplier<Unit>(Unit) {
            override fun insertBottomUp(index: Int, instance: Unit) = Unit
            override fun insertTopDown(index: Int, instance: Unit) = Unit
            override fun remove(index: Int, count: Int) = Unit
            override fun move(from: Int, to: Int, count: Int) = Unit
            override fun onClear() = Unit
        }
        val composition = Composition(applier, recomposer)
        val runner = launch(clock, start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        var frame = 0L
        suspend fun settle() {
            repeat(30) {
                Snapshot.sendApplyNotifications()
                yield()
                if (clock.hasAwaiters) clock.sendFrame(++frame * 16_000_000L)
                yield()
            }
        }
        val active = mutableStateOf(false)
        val original = listOf(entry("first"))
        val source = MutableStateFlow(original)
        var observed: List<InAppLogEntry> = emptyList()
        try {
            composition.setContent {
                val rows = collectActiveDebugLogEntries(source, active.value)
                SideEffect { observed = rows }
            }
            settle()
            assertEquals(0, source.subscriptionCount.value)
            assertTrue(observed.isEmpty())
            active.value = true
            settle()
            assertEquals(1, source.subscriptionCount.value)
            assertTrue(observed === original)
            active.value = false
            settle()
            assertEquals(0, source.subscriptionCount.value)
            assertTrue(observed.isEmpty())
            val newest = listOf(entry("latest"))
            source.value = newest
            settle()
            assertEquals(0, source.subscriptionCount.value)
            assertTrue(observed.isEmpty())
            active.value = true
            settle()
            assertEquals(1, source.subscriptionCount.value)
            assertTrue(observed === newest)
        } finally {
            composition.dispose()
            recomposer.close()
            runner.join()
        }
    }
}
