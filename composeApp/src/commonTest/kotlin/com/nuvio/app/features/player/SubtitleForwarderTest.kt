package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest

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

    private fun subtitle(id: String, language: String) = AddonSubtitle(
        id = id,
        url = "https://example.test/$id",
        language = language,
        display = id,
    )
}
