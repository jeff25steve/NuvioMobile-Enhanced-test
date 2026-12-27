package com.nuvio.app.features.trakt

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

class TraktCommentsPageCacheTest {
    private fun page(number: Int, id: Long): TraktCommentsPage = TraktCommentsPage(
        items = listOf(TraktCommentReview(id = id, authorDisplayName = "Viewer", comment = "Review")),
        currentPage = number,
        pageCount = 4,
        itemCount = 400,
    )

    @Test
    fun newerPageDoesNotExtendOlderPageLifetime() = runTest {
        val clock = TestTimeSource()
        val cache = TraktCommentsPageCache(clock)
        assertEquals(page(1, 1), cache.getOrLoad("movie", 1) { page(1, 1) })
        clock += 9.minutes
        assertEquals(page(2, 2), cache.getOrLoad("movie", 2) { page(2, 2) })
        clock += 2.minutes
        assertEquals(page(1, 3), cache.getOrLoad("movie", 1) { page(1, 3) })
        assertEquals(page(2, 2), cache.getOrLoad("movie", 2) { error("Still fresh") })
    }

    @Test
    fun refreshRejectsLatePageFromPreviousSnapshot() = runTest {
        val cache = TraktCommentsPageCache()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val old = async {
            cache.getOrLoad("movie", 1) {
                started.complete(Unit)
                finish.await()
                page(1, 1)
            }
        }
        started.await()
        assertEquals(page(1, 2), cache.getOrLoad("movie", 1, forceRefresh = true) { page(1, 2) })
        finish.complete(Unit)
        old.await()
        assertEquals(page(1, 2), cache.getOrLoad("movie", 1) { error("Fresh page should stay cached") })
    }

    @Test
    fun clearRejectsLateWrite() = runTest {
        val cache = TraktCommentsPageCache()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val old = async {
            cache.getOrLoad("movie", 1) {
                started.complete(Unit)
                finish.await()
                page(1, 1)
            }
        }
        started.await()
        cache.clear()
        finish.complete(Unit)
        old.await()
        assertEquals(page(1, 2), cache.getOrLoad("movie", 1) { page(1, 2) })
    }

    @Test
    fun bothTitleAndPageCountAreBounded() = runTest {
        val cache = TraktCommentsPageCache(maxTitles = 2, maxPagesPerTitle = 2)
        cache.getOrLoad("first", 1) { page(1, 1) }
        cache.getOrLoad("first", 2) { page(2, 2) }
        cache.getOrLoad("first", 3) { page(3, 3) }
        assertEquals(page(1, 4), cache.getOrLoad("first", 1) { page(1, 4) })
        cache.getOrLoad("second", 1) { page(1, 5) }
        cache.getOrLoad("third", 1) { page(1, 6) }
        assertEquals(page(1, 7), cache.getOrLoad("first", 1) { page(1, 7) })
    }

    @Test
    fun unavailableResponseIsNotCached() = runTest {
        val cache = TraktCommentsPageCache()
        assertNull(cache.getOrLoad("movie", 1) { null })
        assertEquals(page(1, 1), cache.getOrLoad("movie", 1) { page(1, 1) })
    }
}
