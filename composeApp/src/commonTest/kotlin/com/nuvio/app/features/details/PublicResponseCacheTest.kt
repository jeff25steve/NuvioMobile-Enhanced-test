package com.nuvio.app.features.details

import io.ktor.http.headersOf
import kotlin.test.*

class PublicResponseCacheTest {
    @Test fun obeysFreshnessAndNeverCachesRestrictedVariants() {
        fun life(vararg values: Pair<String, String>) = reuseMillis(
            headersOf(*values.map { it.first to listOf(it.second) }.toTypedArray()), 100_000L, 500L,
        )
        val policy = "Cache-Control" to "public, max-age=60"
        assertEquals(49_500L, life(policy, "Age" to "10"))
        assertEquals(40_000L, life(policy, "Date" to "Thu, 01 Jan 1970 00:01:20 GMT"))
        assertEquals(0L, life(policy, "Age" to "60"))
        assertEquals(0L, life(policy, "Set-Cookie" to "x=1"))
        assertEquals(0L, life(policy, "Vary" to "Cookie"))
        assertEquals(0L, life())
        for (invalid in listOf("private", "No-Store", "no-cache", "max-age=90")) {
            assertEquals(0L, life("Cache-Control" to "max-age=60, $invalid"))
        }
    }

    @Test fun exactReuseExpiresAndAnOldRequestCannotRefillAfterClear() {
        var time = 0L
        val cache = PublicResponseCache(maxChars = 24, now = { time })
        val scope = cache.scope(1)
        cache.put(scope, "one", "body", 100)
        assertEquals("body", cache.get(scope, "one"))
        assertNull(cache.get(scope, "one&lang=fr"))
        time = 100
        assertNull(cache.get(scope, "one"))
        cache.put(scope, "two", "body", 100)
        cache.clear()
        cache.put(scope, "two", "late", 100)
        assertNull(cache.get(cache.scope(1), "two"))
    }

    @Test fun cacheBoundsIncludeKeysAndProfilesNeverShareData() {
        val cache = PublicResponseCache(maxChars = 12)
        val a = cache.scope(1)
        cache.put(a, "1", "aaaaa", 10000)
        cache.put(a, "2", "bbbbb", 10000)
        assertEquals("aaaaa", cache.get(a, "1"))
        cache.put(a, "3", "ccccc", 10000)
        assertNull(cache.get(a, "2"))
        cache.put(a, "oversize", "xxxxxxxx", 10000)
        assertNull(cache.get(a, "oversize"))
        assertNull(cache.get(cache.scope(2), "1"))
        cache.put(a, "1", "late", 10000)
        assertNull(cache.get(cache.scope(1), "1"))
    }
}
