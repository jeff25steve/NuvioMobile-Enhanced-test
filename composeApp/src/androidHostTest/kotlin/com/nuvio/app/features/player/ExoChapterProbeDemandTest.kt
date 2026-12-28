package com.nuvio.app.features.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ExoChapterProbeDemandTest {
    @Test
    fun eitherFeatureNeedsProgressiveChapterProbe() {
        assertFalse(needsExoChapterProbe(false, false))
        assertTrue(needsExoChapterProbe(true, false))
        assertTrue(needsExoChapterProbe(false, true))
        assertTrue(needsExoChapterProbe(true, true))
    }

    @Test
    fun enablingSkipDuringPlaybackStartsProbeAndSwappingReasonsKeepsIt() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val reasons = MutableStateFlow(false to false)
        val release = CompletableDeferred<Unit>()
        var starts = 0
        var completed = 0
        val job = launch(dispatcher) {
            collectExoChapterProbeDemand(reasons.map { needsExoChapterProbe(it.first, it.second) }) {
                starts++
                release.await()
                completed++
            }
        }
        try {
            runCurrent()
            assertEquals(0, starts)
            reasons.value = false to true
            runCurrent()
            assertEquals(1, starts)
            reasons.value = true to false
            runCurrent()
            assertEquals(1, starts)
            release.complete(Unit)
            runCurrent()
            assertEquals(1, completed)
            reasons.value = false to false
            runCurrent()
            reasons.value = true to true
            runCurrent()
            assertEquals(1, starts)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun turningBothFeaturesOffCancelsReadAndReenableRetriesWithoutStaleResult() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val reasons = MutableStateFlow(true to false)
        var starts = 0
        var cancelled = 0
        var publications = 0
        val job = launch(dispatcher) {
            collectExoChapterProbeDemand(reasons.map { needsExoChapterProbe(it.first, it.second) }) {
                if (starts++ == 0) {
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled++
                    }
                }
                publications++
            }
        }
        try {
            runCurrent()
            assertEquals(1, starts)
            reasons.value = false to false
            runCurrent()
            assertEquals(1, cancelled)
            assertEquals(0, publications)
            reasons.value = true to false
            runCurrent()
            assertEquals(2, starts)
            assertEquals(1, publications)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun cancelledSourceProbeCannotPublish() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val release = CompletableDeferred<Unit>()
        val demand = MutableStateFlow(true)
        var published = false
        val owner = launch(dispatcher) {
            collectExoChapterProbeDemand(demand) {
                release.await()
                published = true
            }
        }
        runCurrent()
        owner.cancel()
        release.complete(Unit)
        runCurrent()
        assertFalse(published)
    }

    @Test
    fun completedReadSurvivesConflatedOffOnAtPublicationBoundary() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val demand = MutableStateFlow(true)
        var starts = 0
        val owner = launch(dispatcher) {
            collectExoChapterProbeDemand(demand) {
                starts++
                // The raw read has completed. Both changes may conflate before the collector resumes.
                demand.value = false
                demand.value = true
            }
        }
        try {
            runCurrent()
            assertEquals(1, starts)
            demand.value = false
            runCurrent()
            demand.value = true
            runCurrent()
            assertEquals(1, starts)
        } finally {
            owner.cancel()
        }
    }
}
