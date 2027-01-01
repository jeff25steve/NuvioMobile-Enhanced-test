package com.nuvio.app.features.settings

import android.app.Application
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
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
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
            try {
                composition.dispose()
            } finally {
                try {
                    recomposer.close()
                } finally {
                    runner.join()
                }
            }
        }
    }

    @Test
    fun retainedViewerActionsCannotReopenOrRestoreRetiredKeyword() = runBlocking {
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
        val active = mutableStateOf(true)
        var rendered: DebugLogViewerActions? = null
        fun current() = checkNotNull(rendered)
        try {
            composition.setContent {
                val actions = rememberDebugLogViewerActions(active.value)
                SideEffect { rendered = actions }
            }
            settle()
            val oldOpen = current()
            assertTrue(oldOpen.changeKeywordOpen(true))
            settle()
            val beforeCover = current()
            beforeCover.changeKeyword("before-cover")
            assertEquals("before-cover", current().keyword)
            assertTrue(beforeCover.keywordMatches("before-cover"))

            active.value = false
            settle()
            assertFalse(beforeCover.isViewerCurrent())
            assertFalse(current().isViewerCurrent())
            assertFalse(current().keywordOpen)
            assertEquals("", beforeCover.keyword, "Retirement must erase the old transient state")
            assertFalse(oldOpen.changeKeywordOpen(true))
            beforeCover.changeKeyword("retired-cover")
            assertEquals("", beforeCover.keyword)

            active.value = true
            settle()
            assertFalse(oldOpen.changeKeywordOpen(true))
            beforeCover.changeKeyword("retired-return")
            assertFalse(beforeCover.keywordMatches(""))
            assertFalse(current().keywordOpen)
            assertEquals("", current().keyword)
            assertNotSame(beforeCover.memo, current().memo)

            val currentOpen = current()
            assertTrue(currentOpen.changeKeywordOpen(true))
            settle()
            val beforeClose = current()
            beforeClose.changeKeyword("before-close")
            assertEquals("before-close", current().keyword)
            assertTrue(beforeClose.changeKeywordOpen(false))
            // A second queued action must not win before recomposition.
            assertFalse(beforeClose.changeKeywordOpen(true))
            beforeClose.changeKeyword("retired-sync")
            assertFalse(beforeClose.keywordMatches(""))
            settle()
            assertFalse(current().keywordOpen)
            assertEquals("", current().keyword)
            assertFalse(currentOpen.changeKeywordOpen(true))
            beforeClose.changeKeyword("retired-closed")
            assertEquals("", current().keyword)
            assertTrue(current().changeKeywordOpen(true))
            settle()
            val fresh = current()
            assertFalse(beforeClose.changeKeywordOpen(false))
            beforeClose.changeKeyword("retired-reopen")
            assertTrue(current().keywordOpen)
            assertEquals("", current().keyword)
            fresh.changeKeyword("fresh")
            settle()
            assertEquals("fresh", current().keyword)
            fresh.changeKeyword("fresh-typing")
            settle()
            assertEquals("fresh-typing", current().keyword)
            assertTrue(fresh.keywordMatches("fresh-typing"))
            assertFalse(beforeClose.keywordMatches("fresh-typing"))
        } finally {
            try {
                composition.dispose()
            } finally {
                try {
                    recomposer.close()
                } finally {
                    runner.join()
                }
            }
        }
        assertFalse(current().isViewerCurrent())
        assertEquals("", current().keyword)
    }
}
