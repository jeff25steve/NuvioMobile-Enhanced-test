package com.nuvio.app.features.trakt

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal class TraktCommentsPageCache(
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val maxTitles: Int = 32,
    private val maxPagesPerTitle: Int = 8,
) {
    private data class TimedPage(val page: TraktCommentsPage, val updatedAt: TimeMark)
    private class TitleEntry {
        val pages = LinkedHashMap<Int, TimedPage>()
    }

    private val lock = SynchronizedObject()
    private val cache = LinkedHashMap<String, TitleEntry>()

    suspend fun getOrLoad(
        key: String,
        page: Int,
        forceRefresh: Boolean = false,
        load: suspend () -> TraktCommentsPage?,
    ): TraktCommentsPage? {
        val entry = synchronized(lock) {
            val existing = cache.remove(key)
            val title = if (forceRefresh) TitleEntry() else existing ?: TitleEntry()
            cache[key] = title
            while (cache.size > maxTitles) cache.remove(cache.keys.first())
            val cached = title.pages.remove(page)
            if (cached != null && cached.updatedAt.elapsedNow() <= 10.minutes) {
                title.pages[page] = cached
                return cached.page
            }
            title
        }

        // Network and parsing work must not hold the cache lock.
        val result = load() ?: return null
        synchronized(lock) {
            // Explicit refresh, clear or LRU eviction has invalidated this request's entry.
            if (cache[key] === entry) {
                entry.pages.remove(page)
                entry.pages[page] = TimedPage(result, timeSource.markNow())
                while (entry.pages.size > maxPagesPerTitle) {
                    entry.pages.remove(entry.pages.keys.first())
                }
            }
        }
        return result
    }

    fun clear() = synchronized(lock) { cache.clear() }
}
