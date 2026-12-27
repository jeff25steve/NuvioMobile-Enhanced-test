package com.nuvio.app.features.search

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class SearchDebounceTest {
    @Test
    fun typingWaitsButRecentSelectionStartsImmediately() = runTest {
        val gate = SearchDebounce()
        gate.awaitQuery("du")
        assertEquals(350L, testScheduler.currentTime)
        gate.submit(" Dune ")
        gate.awaitQuery("Dune")
        assertEquals(350L, testScheduler.currentTime)
    }

    @Test
    fun keyboardSubmitReleasesOnlyTheMatchingWaiterOnce() = runTest {
        val gate = SearchDebounce()
        val times = mutableListOf<Long>()
        launch {
            gate.awaitQuery("Alien")
            times += testScheduler.currentTime
        }
        delay(30)
        gate.submit("Ali")
        delay(40)
        gate.submit("Alien")
        gate.submit("Alien")
        delay(400)
        assertEquals(listOf(70L), times)
    }

    @Test
    fun editingAndCancellationCannotReplayAnOldSubmission() = runTest {
        val gate = SearchDebounce()
        gate.submit("Heat")
        gate.edited()
        val stale = launch {
            gate.awaitQuery("He")
            error("Cancelled query resumed")
        }
        delay(10)
        stale.cancel()
        gate.awaitQuery("Heat")
        assertEquals(360L, testScheduler.currentTime)
    }
}
