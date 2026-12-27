package com.nuvio.app.features.player.skip

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

@OptIn(ExperimentalCoroutinesApi::class)
class MovieSkipLookupTest {
    @Test
    fun failedMovieLookupUsesShortNegativeCacheThenRecovers() = runTest {
        val clock = TestTimeSource()
        val cache = SkipLookupCache<SkipInterval>(capacity = 4, timeSource = clock)
        var requests = 0
        suspend fun lookup() = cache.loadMovieSkipIntervals("tt123", 5_000) {
            requests++
            if (requests == 1) null else credits
        }

        assertEquals(emptyList(), lookup())
        clock += 59.seconds
        assertEquals(emptyList(), lookup())
        assertEquals(1, requests)
        clock += 1.seconds
        assertEquals(credits.movieSkipIntervals(), lookup())
        clock += 60.seconds
        assertEquals(credits.movieSkipIntervals(), lookup())
        assertEquals(2, requests)
    }

    @Test
    fun slowMovieProviderUsesSameBoundedFallbackAsEpisodeLookups() = runTest {
        val cache = SkipLookupCache<SkipInterval>(capacity = 4)
        val start = currentTime
        val result = cache.loadMovieSkipIntervals("tt123", 5_000) {
            delay(10_000)
            credits
        }
        assertEquals(emptyList(), result)
        assertEquals(5_000L, currentTime - start)
        assertEquals(emptyList(), cache.loadMovieSkipIntervals("tt123", 5_000) {
            error("A timed-out result should use the existing short negative cache")
        })
    }

    @Test
    fun cancellationFromPlaybackCallerDoesNotPoisonMovieCache() = runTest {
        val cache = SkipLookupCache<SkipInterval>(capacity = 4)
        assertFailsWith<TimeoutCancellationException> {
            withTimeout(100) {
                cache.loadMovieSkipIntervals("tt123", 5_000) {
                    delay(1_000)
                    credits
                }
            }
        }
        assertEquals(credits.movieSkipIntervals(), cache.loadMovieSkipIntervals("tt123", 5_000) { credits })
    }

    private val credits = IntroDbSegmentsResponse(outro = IntroDbSegment(startSec = 100.0, endSec = 200.0))
}
