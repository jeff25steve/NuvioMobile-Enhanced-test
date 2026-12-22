package com.nuvio.app.features.player.skip

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class SkipLookupCacheTest {
    @Test
    fun unavailableProviderCanRecoverWithoutRestart() {
        val clock = TestTimeSource()
        val cache = SkipLookupCache<String>(capacity = 4, timeSource = clock)
        var calls = 0
        fun lookup(): List<String> = cache["tt123:1:2"] ?: run {
            calls++
            (if (calls == 1) emptyList() else listOf("opening")).also { cache["tt123:1:2"] = it }
        }

        assertEquals(emptyList(), lookup())
        clock += 59.seconds
        assertEquals(emptyList(), lookup())
        assertEquals(1, calls, "No repeated fetch inside the negative-cache window")

        clock += 1.seconds
        assertEquals(listOf("opening"), lookup())
        clock += 60.seconds
        assertEquals(listOf("opening"), lookup())
        assertEquals(2, calls, "Successful results do not expire on the negative-cache window")
    }

    @Test
    fun clearDropsBothSuccessfulAndNegativeLookups() {
        val cache = SkipLookupCache<String>(capacity = 2)
        cache["success"] = listOf("opening")
        cache["miss"] = emptyList()

        cache.clear()

        assertNull(cache["success"])
        assertNull(cache["miss"])
    }

    @Test
    fun lateEmptyResponseCannotDisplaceAnExistingSuccess() {
        val cache = SkipLookupCache<String>(capacity = 2)
        cache["episode"] = listOf("opening")
        cache["episode"] = emptyList()

        assertEquals(listOf("opening"), cache["episode"])
    }

    @Test
    fun capacityEvictsLeastRecentlyUsedLookup() {
        val cache = SkipLookupCache<String>(capacity = 2)
        cache["replayed"] = listOf("opening")
        cache["old"] = emptyList()
        assertEquals(listOf("opening"), cache["replayed"])

        cache["new"] = emptyList()

        assertNull(cache["old"])
        assertEquals(listOf("opening"), cache["replayed"])
        assertEquals(emptyList(), cache["new"])
    }
}
