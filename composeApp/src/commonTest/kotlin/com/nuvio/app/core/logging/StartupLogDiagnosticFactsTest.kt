package com.nuvio.app.core.logging

import com.nuvio.app.core.startup.POST_FRAME_WARMUP_TRACE_LABELS
import com.nuvio.app.core.startup.tracePostFrameWarmup
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class StartupLogDiagnosticFactsTest {
    @BeforeTest fun reset() = InAppLogger.clear()
    @AfterTest fun clean() = InAppLogger.clear()

    @Test fun existingFixedStartupLogsProjectLatestDurationsWithoutRawMessages() {
        InAppLogger.info("App/StartupPreload", "critical preload completed in 120ms")
        InAppLogger.warn("App/StartupPreload", "critical preload slower than 6000ms, still waiting")
        InAppLogger.info("App/StartupPreload", "warmup downloadsTransferStore finished in 27ms")
        InAppLogger.info("App/StartupPreload", "warmup downloadsTransferStore finished in 40ms")
        InAppLogger.info("App/StartupPreload", "warmup library finished in 91ms")
        InAppLogger.info("App/StartupPreload", "post-frame warmup completed in 140ms")
        val facts = InAppLogger.diagnosticSummary().startup
        assertEquals(120L, facts.criticalPreloadMs)
        assertEquals(140L, facts.postFrameWarmupMs)
        assertTrue(facts.recordedSlowCriticalWarning)
        assertEquals(mapOf(StartupWarmupOperation.DownloadsTransferStore to 40L,
            StartupWarmupOperation.Library to 91L), facts.warmupDurationMs)
        assertFalse("finished in" in facts.toString())
    }

    @Test fun wrongTagLevelUnknownOperationAndMalformedOrOverboundDurationAreIgnored() {
        InAppLogger.info("Other", "critical preload completed in 99ms")
        InAppLogger.warn("App/StartupPreload", "critical preload completed in 98ms")
        InAppLogger.info("App/StartupPreload", "critical preload completed in -1ms")
        InAppLogger.info("App/StartupPreload", "post-frame warmup completed in 86400001ms")
        InAppLogger.info("App/StartupPreload", "warmup library finished in 1.5ms")
        InAppLogger.info("App/StartupPreload", "warmup private-account finished in 27ms")
        InAppLogger.info("App/StartupPreload", "warmup liveTv finished in 2ms credential")
        InAppLogger.info("App/StartupPreload", "warmup playerSettings finished in 0ms")
        InAppLogger.info("App/StartupPreload", "warmup servers finished in 86400000ms")
        InAppLogger.info("App/StartupPreload", "critical preload slower than 6000ms, still waiting")
        val facts = InAppLogger.diagnosticSummary().startup
        assertNull(facts.criticalPreloadMs)
        assertNull(facts.postFrameWarmupMs)
        assertFalse(facts.recordedSlowCriticalWarning)
        assertEquals(mapOf(StartupWarmupOperation.PlayerSettings to 0L,
            StartupWarmupOperation.Servers to 86_400_000L), facts.warmupDurationMs)
        assertFalse("private" in facts.toString())
        assertFalse("credential" in facts.toString())
    }

    @Test fun existingActualWarmupTraceFeedsExactProjectionWithoutAdditionalTimer() = runTest {
        assertEquals(POST_FRAME_WARMUP_TRACE_LABELS, StartupWarmupOperation.entries.map { it.logLabel })
        val result = tracePostFrameWarmup("library", beginTrace = { null }, endTrace = { _, _ -> error("no cookie") }) { 17 }
        assertEquals(17, result)
        assertTrue(assertNotNull(InAppLogger.diagnosticSummary().startup.warmupDurationMs[StartupWarmupOperation.Library]) >= 0L)
    }

    @Test fun clearedOrEvictedFactsAreUnavailableRatherThanPersistedOrInvented() {
        InAppLogger.info("App/StartupPreload", "critical preload completed in 15ms")
        val captured = InAppLogger.diagnosticSummary().startup
        repeat(InAppLogger.maxRetainedEntries) { InAppLogger.debug("App", "other-$it") }
        val evicted = InAppLogger.diagnosticSummary().startup
        assertNull(evicted.criticalPreloadMs)
        assertTrue(evicted.warmupDurationMs.isEmpty())
        InAppLogger.clear()
        assertNull(InAppLogger.diagnosticSummary().startup.criticalPreloadMs)
        assertEquals(15L, captured.criticalPreloadMs)
    }
}
