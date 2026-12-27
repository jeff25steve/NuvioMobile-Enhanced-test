package com.nuvio.app.features.details

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

class OmdbEpisodeRequestBudgetTest {
    @Test
    fun overlappingLookupsShareExistingEightRequestHostBudget() = runTest {
        var active = 0
        var peak = 0
        val results = coroutineScope {
            (1..24).map { request ->
                async {
                    withOmdbEpisodeRequestBudget {
                        active++
                        peak = maxOf(peak, active)
                        try {
                            delay(10)
                            request
                        } finally {
                            active--
                        }
                    }
                }
            }.awaitAll()
        }
        assertEquals(8, peak)
        assertEquals((1..24).toList(), results)
        assertEquals(0, active)
    }

    @Test
    fun cancellationReleasesEveryHeldSlotForTheNextTitle() = runTest {
        val allStarted = CompletableDeferred<Unit>()
        var active = 0
        val owners = (1..8).map {
            async {
                withOmdbEpisodeRequestBudget {
                    active++
                    if (active == 8) allStarted.complete(Unit)
                    try {
                        awaitCancellation()
                    } finally {
                        active--
                    }
                }
            }
        }
        allStarted.await()
        owners.forEach { it.cancelAndJoin() }
        assertEquals(0, active)
        val reacquired = CompletableDeferred<Unit>()
        var count = 0
        withTimeout(1_000) {
            (1..8).map { request ->
                async {
                    withOmdbEpisodeRequestBudget {
                        if (++count == 8) reacquired.complete(Unit)
                        reacquired.await()
                        request
                    }
                }
            }.awaitAll()
        }
        assertEquals(8, count)
    }
}
