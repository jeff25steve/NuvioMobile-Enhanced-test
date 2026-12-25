package com.nuvio.app.features.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class PlayerQualityCancellationTest {
    private val sourceUrl = "https://cdn.example/master.m3u8"

    @Test
    fun providerCancellationDoesNotBecomeAResolutionError() = runTest {
        val cancellation = CancellationException("quality inspection abandoned")
        val thrown = assertFailsWith<CancellationException> {
            PlayerQualityResolver.resolve(sourceUrl) { _, _ -> throw cancellation }
        }
        assertEquals(cancellation.message, thrown.message)
    }

    @Test
    fun cancellingInFlightInspectionDoesNotPublishFallback() = runTest {
        val started = CompletableDeferred<Unit>()
        var published = false
        val inspection = async {
            PlayerQualityResolver.resolve(sourceUrl) { _, _ ->
                started.complete(Unit)
                awaitCancellation()
            }
            published = true
        }
        started.await()
        inspection.cancel()
        assertFailsWith<CancellationException> { inspection.await() }
        assertFalse(published)
    }

    @Test
    fun cancellationDuringTransportCannotPublishEvenIfTransportReturns() = runTest {
        var published = false
        val inspection = async {
            PlayerQualityResolver.resolve(sourceUrl) { _, _ ->
                currentCoroutineContext().cancel()
                "#EXTM3U"
            }
            published = true
        }
        assertFailsWith<CancellationException> { inspection.await() }
        assertFalse(published)
    }

    @Test
    fun normalFailureStillReturnsFallback() = runTest {
        val state = PlayerQualityResolver.resolve(sourceUrl) { _, _ -> error("temporarily unavailable") }
        assertEquals(sourceUrl, state.sourceUrl)
        assertEquals("Unable to inspect HLS quality variants.", state.errorMessage)
    }

    @Test
    fun nonMasterPlaylistStillUsesSourceAndPreservesRequestHeaders() = runTest {
        val headers = mapOf("Accept" to "application/vnd.apple.mpegurl")
        val state = PlayerQualityResolver.resolve(sourceUrl, headers) { url, actualHeaders ->
            assertEquals(sourceUrl, url)
            assertEquals(headers, actualHeaders)
            "#EXTM3U"
        }
        assertEquals(sourceUrl, state.sourceUrl)
        assertNull(state.errorMessage)
    }
}
