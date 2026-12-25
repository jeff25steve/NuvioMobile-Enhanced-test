package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MpvStartupWatchdogPolicyTest {

    @Test
    fun surfaceWaitTimesOutAfterSurfaceWaitLimit() {
        var counters = MpvStartupWatchdogPolicy.Counters()
        repeat(MpvStartupWatchdogPolicy.surfaceWaitTicks - 1) {
            val step = MpvStartupWatchdogPolicy.step(
                MpvStartupWatchdogPolicy.Input(
                    enabled = true,
                    waitingForSurface = true,
                    idleActive = false,
                    cacheProgressing = false,
                    counters = counters,
                ),
            )
            assertEquals(MpvStartupWatchdogPolicy.Action.Continue, step.action)
            counters = step.counters
        }
        val finalStep = MpvStartupWatchdogPolicy.step(
            MpvStartupWatchdogPolicy.Input(
                enabled = true,
                waitingForSurface = true,
                idleActive = false,
                cacheProgressing = false,
                counters = counters,
            ),
        )
        assertEquals(MpvStartupWatchdogPolicy.Action.SurfaceTimeout, finalStep.action)
    }

    @Test
    fun idleAfterLoadFailsFast() {
        var counters = MpvStartupWatchdogPolicy.Counters()
        repeat(MpvStartupWatchdogPolicy.idleTicksLimit - 1) {
            val step = MpvStartupWatchdogPolicy.step(
                MpvStartupWatchdogPolicy.Input(
                    enabled = true,
                    waitingForSurface = false,
                    idleActive = true,
                    cacheProgressing = false,
                    counters = counters,
                ),
            )
            assertEquals(MpvStartupWatchdogPolicy.Action.Continue, step.action)
            counters = step.counters
        }
        val fired = MpvStartupWatchdogPolicy.step(
            MpvStartupWatchdogPolicy.Input(
                enabled = true,
                waitingForSurface = false,
                idleActive = true,
                cacheProgressing = false,
                counters = counters,
            ),
        )
        assertEquals(MpvStartupWatchdogPolicy.Action.IdleError, fired.action)
    }

    @Test
    fun stallWithoutCacheGrowthTimesOutAt20Seconds() {
        var counters = MpvStartupWatchdogPolicy.Counters()
        repeat(MpvStartupWatchdogPolicy.stallTicksLimit - 1) {
            val step = MpvStartupWatchdogPolicy.step(
                MpvStartupWatchdogPolicy.Input(
                    enabled = true,
                    waitingForSurface = false,
                    idleActive = false,
                    cacheProgressing = false,
                    counters = counters,
                ),
            )
            assertEquals(MpvStartupWatchdogPolicy.Action.Continue, step.action)
            counters = step.counters
        }
        val fired = MpvStartupWatchdogPolicy.step(
            MpvStartupWatchdogPolicy.Input(
                enabled = true,
                waitingForSurface = false,
                idleActive = false,
                cacheProgressing = false,
                counters = counters,
            ),
        )
        assertEquals(MpvStartupWatchdogPolicy.Action.StallTimeout, fired.action)
    }

    @Test
    fun cacheProgressResetsStallButRespectsAbsoluteTimeout() {
        var counters = MpvStartupWatchdogPolicy.Counters()
        repeat(MpvStartupWatchdogPolicy.absoluteTicksLimit - 1) { tick ->
            val step = MpvStartupWatchdogPolicy.step(
                MpvStartupWatchdogPolicy.Input(
                    enabled = true,
                    waitingForSurface = false,
                    idleActive = false,
                    cacheProgressing = tick % 5 == 0,
                    counters = counters,
                ),
            )
            assertEquals(MpvStartupWatchdogPolicy.Action.Continue, step.action)
            counters = step.counters
        }
        val fired = MpvStartupWatchdogPolicy.step(
            MpvStartupWatchdogPolicy.Input(
                enabled = true,
                waitingForSurface = false,
                idleActive = false,
                cacheProgressing = true,
                counters = counters,
            ),
        )
        assertEquals(MpvStartupWatchdogPolicy.Action.AbsoluteTimeout, fired.action)
    }

    @Test
    fun absoluteStartupTimeoutIncludesSurfaceWaitTime() {
        var counters = MpvStartupWatchdogPolicy.Counters()
        repeat(MpvStartupWatchdogPolicy.absoluteTicksLimit - 1) { tick ->
            val waitingForSurface = tick < MpvStartupWatchdogPolicy.surfaceWaitTicks - 1
            val step = MpvStartupWatchdogPolicy.step(
                MpvStartupWatchdogPolicy.Input(
                    enabled = true,
                    waitingForSurface = waitingForSurface,
                    idleActive = false,
                    cacheProgressing = !waitingForSurface,
                    counters = counters,
                ),
            )
            assertEquals(MpvStartupWatchdogPolicy.Action.Continue, step.action)
            counters = step.counters
        }

        val timeout = MpvStartupWatchdogPolicy.step(
            MpvStartupWatchdogPolicy.Input(
                enabled = true,
                waitingForSurface = false,
                idleActive = false,
                cacheProgressing = true,
                counters = counters,
            ),
        )
        assertEquals(MpvStartupWatchdogPolicy.Action.AbsoluteTimeout, timeout.action)
    }


    @Test
    fun slowProbeLimitsApplyOnlyToLoopbackTransportStreams() {
        assertEquals(
            MpvStartupWatchdogPolicy.slowProbeLimits,
            MpvStartupWatchdogPolicy.limitsFor("http://127.0.0.1:8080/00001.m2ts?token=abc", loopbackSession = true),
        )
        assertEquals(
            MpvStartupWatchdogPolicy.defaultLimits,
            MpvStartupWatchdogPolicy.limitsFor("https://cdn.example.com/00001.m2ts", loopbackSession = false),
        )
        assertEquals(
            MpvStartupWatchdogPolicy.defaultLimits,
            MpvStartupWatchdogPolicy.limitsFor("http://127.0.0.1:8080/movie.mkv", loopbackSession = true),
        )
        assertEquals(
            MpvStartupWatchdogPolicy.slowProbeLimits,
            MpvStartupWatchdogPolicy.limitsFor("http://[::1]:8080/stream.ts", loopbackSession = true),
        )
        assertTrue(MpvStartupWatchdogPolicy.cacheIsProgressing(1.0, 1.5))
        assertFalse(MpvStartupWatchdogPolicy.cacheIsProgressing(1.0, 1.1))
    }
    @Test
    fun slowCumulativeCacheGrowthDoesNotCausePrematureStall() {
        val growth = MpvStartupWatchdogPolicy.CacheGrowth()
        var counters = MpvStartupWatchdogPolicy.Counters()
        repeat(MpvStartupWatchdogPolicy.absoluteTicksLimit - 1) { tick ->
            val step = MpvStartupWatchdogPolicy.step(
                MpvStartupWatchdogPolicy.Input(
                    enabled = true, waitingForSurface = false, idleActive = false,
                    cacheProgressing = growth.observe((tick + 1) * 0.10),
                    counters = counters,
                ),
            )
            assertEquals(MpvStartupWatchdogPolicy.Action.Continue, step.action, "tick ${tick + 1}")
            counters = step.counters
        }
        val final = MpvStartupWatchdogPolicy.step(
            MpvStartupWatchdogPolicy.Input(
                enabled = true, waitingForSurface = false, idleActive = false,
                cacheProgressing = growth.observe(6.0), counters = counters,
            ),
        )
        assertEquals(MpvStartupWatchdogPolicy.Action.AbsoluteTimeout, final.action)
    }

    @Test
    fun cacheFluctuationsBelowLastConfirmedGrowthDoNotCount() {
        val growth = MpvStartupWatchdogPolicy.CacheGrowth()
        assertTrue(growth.observe(1.0))
        assertFalse(growth.observe(Double.NaN))
        assertFalse(growth.observe(Double.POSITIVE_INFINITY))
        repeat(50) {
            assertFalse(growth.observe(0.9))
            assertFalse(growth.observe(1.1))
            assertFalse(growth.observe(1.2))
        }
        assertTrue(growth.observe(1.3))
        growth.reset()
        assertTrue(growth.observe(0.4))
    }
}
