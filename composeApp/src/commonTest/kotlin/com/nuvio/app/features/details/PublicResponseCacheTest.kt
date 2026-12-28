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
    @Test fun exactOwnerScopeRetiresReusedNumericSlotAndRejectsLateOwnerReset() {
        var generation = 1
        fun owner(expected: Int) = MetadataAccessOwner("opaque-test-$expected") { action ->
            if (generation != expected) false else { action(); true }
        }
        val cache = PublicResponseCache()
        val previous = owner(1)
        val a = assertNotNull(cache.scope(previous))
        cache.put(a, "public-title", "first", 10_000)
        assertSame(a, cache.scope(owner(1)))
        assertEquals("first", cache.get(a, "public-title"))

        generation = 2
        val current = owner(2)
        assertNull(cache.scope(previous))
        val b = assertNotNull(cache.scope(current))
        assertNotSame(a, b)
        assertNull(cache.get(b, "public-title"))
        cache.put(b, "current", "second", 10_000)

        // A retired caller must not reset or refill the new exact owner's scope.
        assertNull(cache.scope(previous))
        cache.put(a, "late", "stale", 10_000)
        assertSame(b, cache.scope(owner(2)))
        assertEquals("second", cache.get(b, "current"))
        assertNull(cache.get(b, "late"))
    }

    @Test fun exactOwnerAndLegacyNumericScopesNeverAlias() {
        val cache = PublicResponseCache()
        val legacy = cache.scope(1)
        cache.put(legacy, "title", "legacy", 10_000)
        val owner = MetadataAccessOwner(1) { action -> action(); true }
        val exact = assertNotNull(cache.scope(owner))
        assertNotSame(legacy, exact)
        assertNull(cache.get(exact, "title"))
    }
}
