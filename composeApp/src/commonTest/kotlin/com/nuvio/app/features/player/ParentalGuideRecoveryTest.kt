package com.nuvio.app.features.player

import com.nuvio.app.features.addons.RawHttpResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class ParentalGuideRecoveryTest {
    private fun response(status: Int = 200, body: String = """{"parentsGuide":[{"category":"VIOLENCE","severityBreakdowns":[{"severityLevel":"severe","voteCount":9}]}]}""") =
        RawHttpResponse(status, "", "", body, emptyMap())

    @Test
    fun providerFailureExpiresAndRecoveredGuideIsReused() = runTest {
        val clock = TestTimeSource()
        var calls = 0
        val lookup = ParentalGuideLookup(timeSource = clock) {
            if (++calls == 1) response(503, "") else response()
        }
        assertNull(lookup.getParentalGuide("tt123"))
        clock += 59.seconds
        assertNull(lookup.getParentalGuide("tt123"))
        assertEquals(1, calls)
        clock += 1.seconds
        assertEquals("severe", lookup.getParentalGuide("tt123")?.violence)
        assertEquals("severe", lookup.getParentalGuide("tt123:1:2")?.violence)
        assertEquals(2, calls)
    }

    @Test
    fun cancellationIsNotConvertedToCachedMissingGuide() = runTest {
        var calls = 0
        val lookup = ParentalGuideLookup {
            if (++calls == 1) throw CancellationException("playback changed")
            response()
        }
        assertFailsWith<CancellationException> { lookup.getParentalGuide("tt123") }
        assertEquals("severe", lookup.getParentalGuide("tt123")?.violence)
        assertEquals(2, calls)
    }

    @Test
    fun delayedFailureDoesNotReplacePositiveGuide() = runTest {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var calls = 0
        val lookup = ParentalGuideLookup {
            if (++calls == 1) {
                started.complete(Unit)
                finish.await()
                response(503, "")
            } else response()
        }
        val pending = async { lookup.getParentalGuide("tt123") }
        started.await()
        assertEquals("severe", lookup.getParentalGuide("tt123")?.violence)
        finish.complete(Unit)
        pending.await()
        assertEquals("severe", lookup.getParentalGuide("tt123")?.violence)
        assertEquals(2, calls)
    }

    @Test
    fun boundingCacheEvictsLeastRecentlyUsedGuide() = runTest {
        var calls = 0
        val lookup = ParentalGuideLookup(capacity = 2) { calls++; response() }
        lookup.getParentalGuide("tt1")
        lookup.getParentalGuide("tt2")
        lookup.getParentalGuide("tt1")
        lookup.getParentalGuide("tt3")
        lookup.getParentalGuide("tt1")
        assertEquals(3, calls)
        lookup.getParentalGuide("tt2")
        assertEquals(4, calls)
    }
}
