package com.nuvio.app.features.addons

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class AddonRefreshFallbackTest {
    @Test
    fun localizedResourceMessageIsPreservedWhenAvailable() = runBlocking {
        assertEquals(
            "Localized manifest refresh failed",
            loadAddonRefreshFailureFallback { "Localized manifest refresh failed" },
        )
    }

    @Test
    fun unavailableComposeResourceContextDoesNotEscapeTheBackgroundRefresh() = runBlocking {
        assertEquals(
            null,
            loadAddonRefreshFailureFallback {
                throw IllegalStateException("No instrumentation registered!")
            },
        )
    }

    @Test
    fun refreshCancellationIsPropagatedInsteadOfConvertedToAFallback() = runBlocking {
        val cancellation = CancellationException("profile changed")
        val propagated = try {
            loadAddonRefreshFailureFallback { throw cancellation }
            null
        } catch (error: CancellationException) {
            error
        }

        assertSame(cancellation, propagated)
    }
}
