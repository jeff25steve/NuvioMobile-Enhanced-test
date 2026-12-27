package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout

class SubtitleForwarderTest {
    @Test
    fun overlappingExternalLaunchesKeepTheirOwnSubtitleResults() = runTest {
        val firstStarted = CompletableDeferred<Unit>()
        val firstResponse = CompletableDeferred<List<AddonSubtitle>>()
        val secondStarted = CompletableDeferred<Unit>()
        val secondResponse = CompletableDeferred<List<AddonSubtitle>>()
        val first = async {
            SubtitleForwarder.loadForLaunch("en", null, 1_000) {
                firstStarted.complete(Unit)
                firstResponse.await()
            }
        }
        firstStarted.await()
        val second = async {
            SubtitleForwarder.loadForLaunch("en", null, 1_000) {
                secondStarted.complete(Unit)
                secondResponse.await()
            }
        }
        secondStarted.await()

        secondResponse.complete(listOf(subtitle("second-episode", "en")))
        assertEquals(listOf("https://example.test/second-episode"), second.await()?.map { it.url })
        assertTrue(!first.isCompleted, "second launch cannot complete or cancel first launch")
        firstResponse.complete(listOf(subtitle("first-episode", "en")))
        assertEquals(listOf("https://example.test/first-episode"), first.await()?.map { it.url })
    }

    @Test
    fun clearingSubtitleRepositoryCancelsOnlyAdmittedExternalLaunches() = runTest {
        val firstStarted = CompletableDeferred<Unit>()
        val secondStarted = CompletableDeferred<Unit>()
        val firstReleased = CompletableDeferred<Unit>()
        val secondReleased = CompletableDeferred<Unit>()
        val first = async {
            SubtitleForwarder.loadForLaunch("en", null, 60_000) {
                try {
                    firstStarted.complete(Unit)
                    awaitCancellation()
                } finally {
                    firstReleased.complete(Unit)
                }
            }
        }
        val second = async {
            SubtitleForwarder.loadForLaunch("en", null, 60_000) {
                try {
                    secondStarted.complete(Unit)
                    awaitCancellation()
                } finally {
                    secondReleased.complete(Unit)
                }
            }
        }
        firstStarted.await()
        secondStarted.await()

        SubtitleRepository.clear()

        // This is a new launch, not one of the detached requests.
        val next = SubtitleForwarder.loadForLaunch("en", null, 60_000) {
            listOf(subtitle("new-launch", "en"))
        }
        assertEquals(listOf("https://example.test/new-launch"), next?.map { it.url })
        withTimeout(1_000) {
            assertNull(first.await())
            assertNull(second.await())
            firstReleased.await()
            secondReleased.await()
        }
    }

    @Test
    fun clearBeforeScheduledLoaderStartsDoesNotAdmitRequest() = runTest {
        var calls = 0
        val launch = async(start = CoroutineStart.UNDISPATCHED) {
            SubtitleForwarder.loadForLaunch("en", null, 60_000) {
                calls++
                listOf(subtitle("stale-launch", "en"))
            }
        }
        // The parent registered its lazy child and suspended awaiting it; the
        // standard test dispatcher has not executed the child provider body.
        SubtitleRepository.clear()
        assertNull(launch.await())
        assertEquals(0, calls)
    }

    @Test
    fun cancellingOneExternalLaunchDoesNotCancelItsSibling() = runTest {
        val firstStarted = CompletableDeferred<Unit>()
        val secondStarted = CompletableDeferred<Unit>()
        val secondResponse = CompletableDeferred<List<AddonSubtitle>>()
        val first = async {
            SubtitleForwarder.loadForLaunch("en", null, 1_000) {
                firstStarted.complete(Unit)
                awaitCancellation()
            }
        }
        val second = async {
            SubtitleForwarder.loadForLaunch("en", null, 1_000) {
                secondStarted.complete(Unit)
                secondResponse.await()
            }
        }
        firstStarted.await()
        secondStarted.await()
        first.cancelAndJoin()
        assertTrue(second.isActive)
        secondResponse.complete(listOf(subtitle("sibling", "en")))
        assertEquals(listOf("https://example.test/sibling"), second.await()?.map { it.url })
    }

    @Test
    fun keepsMatchingLanguagesInLoaderOrder() = runTest {
        val result = SubtitleForwarder.loadForLaunch("en", "es", 1_000) {
            listOf(subtitle("spanish", "es"), subtitle("french", "fr"), subtitle("english", "en"))
        }

        assertEquals(listOf("spanish", "english"), result?.map { it.name })
    }

    @Test
    fun timeoutCancelsTheRequestAndFallsBackWithoutSubtitles() = runTest {
        var cleanedUp = false
        val result = SubtitleForwarder.loadForLaunch("en", null, 100) {
            try {
                delay(1_000)
                listOf(subtitle("too late", "en"))
            } finally {
                cleanedUp = true
            }
        }

        assertNull(result)
        assertTrue(cleanedUp)
    }

    @Test
    fun callerCancellationIsNotConvertedToAFallbackResult() = runTest {
        val started = CompletableDeferred<Unit>()
        var cancellationPropagated = false
        val launch = launch {
            try {
                SubtitleForwarder.loadForLaunch("en", null, 1_000) {
                    started.complete(Unit)
                    awaitCancellation()
                }
            } catch (error: CancellationException) {
                cancellationPropagated = true
                throw error
            }
        }

        started.await()
        launch.cancelAndJoin()

        assertTrue(cancellationPropagated)
    }

    @Test
    fun providerCancellationWithoutClearStillPropagates() = runTest {
        var propagated = false
        try {
            SubtitleForwarder.loadForLaunch("en", null, 1_000) {
                throw CancellationException("synthetic provider cancellation")
            }
        } catch (_: CancellationException) {
            propagated = true
        }
        assertTrue(propagated)
    }

    private fun subtitle(id: String, language: String) = AddonSubtitle(
        id = id,
        url = "https://example.test/$id",
        language = language,
        display = id,
    )
}
