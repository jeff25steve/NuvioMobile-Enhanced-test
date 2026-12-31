package com.nuvio.app.core.logging

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class InAppLoggerSnapshotTest {
    @BeforeTest fun reset() = InAppLogger.clear()
    @AfterTest fun clean() = InAppLogger.clear()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun textCollectorCannotObserveAnUncommittedEntrySnapshot() = runTest {
        val observations = mutableListOf<Pair<List<String>, List<String>>>()
        val observer = launch(UnconfinedTestDispatcher(testScheduler)) {
            InAppLogger.lines.take(3).collect { lines ->
                observations += lines to InAppLogger.entries.value.map { it.line }
            }
        }
        InAppLogger.info("App", "first")
        InAppLogger.clear()
        observer.join()
        assertEquals(3, observations.size)
        observations.forEach { (text, entries) -> assertEquals(entries, text) }
    }

    @Test fun boundedSnapshotsRetainExactOrderAndRemainImmutableAcrossEviction() {
        val limit = InAppLogger.maxRetainedEntries
        repeat(limit) { InAppLogger.info("App", "row-$it") }
        val original = InAppLogger.entries.value
        val originalLines = InAppLogger.lines.value
        repeat(137) { InAppLogger.warn("player", "tail-$it") }
        val current = InAppLogger.entries.value
        assertEquals(limit, current.size)
        assertEquals("row-0", original.first().message)
        assertEquals("row-137", current.first().message)
        assertEquals("tail-136", current.last().message)
        assertEquals(original.map { it.line }, originalLines)
        assertEquals(current.map { it.line }, InAppLogger.lines.value)
        assertEquals(current.joinToString("\n") { it.line }, InAppLogger.dump())
        assertFailsWith<IndexOutOfBoundsException> { current[-1] }
        assertFailsWith<IndexOutOfBoundsException> { current[limit] }
        InAppLogger.clear()
        assertTrue(InAppLogger.entries.value.isEmpty())
        assertTrue(InAppLogger.lines.value.isEmpty())
        assertEquals(limit, original.size)
        assertEquals("row-0", original.first().message)
    }

    @Test fun concurrentProducersKeepEveryAdmittedEntryAndTextMatchesFinalSnapshot() = runTest {
        val producers = List(8) { worker ->
            async(Dispatchers.Default) {
                repeat(200) { InAppLogger.debug("network", "worker-$worker-row-$it") }
            }
        }
        producers.awaitAll()
        val entries = InAppLogger.entries.value
        assertEquals(1600, entries.size)
        assertEquals(1600, entries.map { it.message }.toSet().size)
        assertEquals(entries.map { it.line }, InAppLogger.lines.value)
        repeat(8) { worker ->
            assertEquals(List(200) { "worker-$worker-row-$it" }, entries.filter { it.message.startsWith("worker-$worker-") }.map { it.message })
        }
    }

    @Test fun onDemandSummaryContainsOnlyFixedCountsAndNoPrivateTagsOrMessages() {
        InAppLogger.warn("Network/provider.example", "https://private.example/secret")
        InAppLogger.error("private-account-id", "Authorization: credential")
        InAppLogger.info("Player", "media-title")
        val summary = InAppLogger.diagnosticSummary()
        assertEquals(3, summary.retainedCount)
        assertEquals(InAppLogger.maxRetainedEntries, summary.retainedLimit)
        assertEquals(1, summary.levelCounts[InAppLogLevel.Warn])
        assertEquals(1, summary.levelCounts[InAppLogLevel.Error])
        assertEquals(1, summary.categoryCounts[InAppDiagnosticCategory.Network])
        assertEquals(1, summary.categoryCounts[InAppDiagnosticCategory.Player])
        assertEquals(1, summary.categoryCounts[InAppDiagnosticCategory.Other])
        assertEquals(3, summary.categoryCounts.values.sum())
        assertTrue(listOf("private", "credential", "media-title", "secret").none { it in summary.toString() })
        InAppLogger.clear()
        assertEquals(3, summary.retainedCount)
        assertEquals(0, InAppLogger.diagnosticSummary().retainedCount)
    }

    @Test fun formattingCategoryAndTruncationUnchanged() {
        InAppLogger.info("  ExoPlayer/audio ", "  hello  ")
        InAppLogger.logMpv("android", "vo", "warning", "safe")
        InAppLogger.debug("", "x".repeat(2001))
        InAppLogger.debug("App", " ")
        val entries = InAppLogger.entries.value
        assertEquals(listOf("Player", "Player", "App"), entries.map { it.category })
        assertEquals(listOf(InAppLogLevel.Info, InAppLogLevel.Warn, InAppLogLevel.Debug), entries.map { it.level })
        assertEquals("ExoPlayer/audio", entries[0].tag)
        assertEquals("hello", entries[0].message)
        assertEquals("MPV/android/vo", entries[1].tag)
        assertTrue(entries[2].message.endsWith("… (+1 chars)"))
        assertEquals(entries.map { it.line }, InAppLogger.lines.replayCache.single())
    }
}
