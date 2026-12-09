package com.nuvio.app.features.plugins

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PluginScraperLimiterTest {

    @Test
    fun limitsConcurrentScrapersAcrossAllCallers() = runTest {
        val limiter = PluginScraperLimiter()
        val release = CompletableDeferred<Unit>()
        val enteredLimit = CompletableDeferred<Unit>()
        var active = 0
        var peak = 0

        val jobs = (1..6).map {
            async {
                limiter.withSlot {
                    active += 1
                    peak = maxOf(peak, active)
                    if (active == MAX_CONCURRENT_PLUGIN_SCRAPERS) enteredLimit.complete(Unit)
                    try {
                        release.await()
                    } finally {
                        active -= 1
                    }
                }
            }
        }

        enteredLimit.await()
        assertEquals(MAX_CONCURRENT_PLUGIN_SCRAPERS, active)
        release.complete(Unit)
        jobs.awaitAll()

        assertEquals(MAX_CONCURRENT_PLUGIN_SCRAPERS, peak)
        assertEquals(0, active)
    }

    @Test
    fun cancellationWhileWaitingDoesNotConsumeAPermit() = runTest {
        val limiter = PluginScraperLimiter(permits = 1)
        val release = CompletableDeferred<Unit>()
        val firstEntered = CompletableDeferred<Unit>()
        val first = async {
            limiter.withSlot {
                firstEntered.complete(Unit)
                release.await()
            }
        }
        firstEntered.await()

        val waiting = async { limiter.withSlot { "unexpected" } }
        runCurrent() // Let the waiter reach Semaphore.acquire() before cancellation.
        waiting.cancel()
        release.complete(Unit)
        first.await()

        assertEquals("available", limiter.withSlot { "available" })
    }
}
