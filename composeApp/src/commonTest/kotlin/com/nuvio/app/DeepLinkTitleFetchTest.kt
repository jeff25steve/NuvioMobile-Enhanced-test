package com.nuvio.app

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class DeepLinkTitleFetchTest {
    @Test
    fun returnsTitleWhenMetadataFetchCompletesBeforeTimeout() = runTest {
        assertEquals("Dune", fetchDeepLinkTitleOrNull(timeoutMs = 100L) { "Dune" })
    }

    @Test
    fun returnsNullWhenMetadataFetchExceedsTimeout() = runTest {
        assertNull(
            fetchDeepLinkTitleOrNull(timeoutMs = 10L) {
                delay(100L)
                "Too late"
            },
        )
    }

    @Test
    fun propagatesParentCancellationInsteadOfTreatingItAsMissingMetadata() = runTest {
        assertFailsWith<TimeoutCancellationException> {
            withTimeout(10L) {
                fetchDeepLinkTitleOrNull(timeoutMs = 1_000L) {
                    awaitCancellation()
                }
            }
        }
    }

    @Test
    fun propagatesFatalErrorsInsteadOfTreatingThemAsMissingMetadata() = runTest {
        val fatal = AssertionError("fatal metadata failure")
        assertFailsWith<AssertionError> {
            fetchDeepLinkTitleOrNull(timeoutMs = 100L) {
                throw fatal
            }
        }
    }

    @Test
    fun returnsNullWhenMetadataFetchFails() = runTest {
        assertNull(
            fetchDeepLinkTitleOrNull(timeoutMs = 100L) {
                error("metadata unavailable")
            },
        )
    }
}
