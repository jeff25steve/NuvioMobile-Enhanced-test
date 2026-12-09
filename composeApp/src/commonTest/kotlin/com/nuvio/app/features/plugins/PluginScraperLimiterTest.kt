package com.nuvio.app.features.plugins

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PluginScraperLimiterTest {

    @Test
    fun limitsConcurrentScrapersAcrossAllCallers() = runTest {
        val limiter = PluginScraperLimiter(permits = 2)
        val release = CompletableDeferred<Unit>()
        val enteredLimit = CompletableDeferred<Unit>()
        var active = 0
        var peak = 0

        val jobs = (1..6).map {
            async {
                limiter.withSlot {
                    active += 1
                    peak = maxOf(peak, active)
                    if (active == 2) enteredLimit.complete(Unit)
                    try {
                        release.await()
                    } finally {
                        active -= 1
                    }
                }
            }
        }

        enteredLimit.await()
        assertEquals(2, active)
        release.complete(Unit)
        jobs.awaitAll()

        assertEquals(2, peak)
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
        waiting.cancel()
        release.complete(Unit)
        first.await()

        assertEquals("available", limiter.withSlot { "available" })
    }
}
