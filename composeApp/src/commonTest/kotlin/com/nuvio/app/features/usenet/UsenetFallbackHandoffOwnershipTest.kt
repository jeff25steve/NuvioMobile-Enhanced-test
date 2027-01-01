package com.nuvio.app.features.usenet

import com.nuvio.app.features.streams.StreamItem
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.assertNull

class UsenetFallbackHandoffOwnershipTest {
    @Test
    fun retiredSelectionCannotTakeReplacementSessionAtSameKey() {
        val stream = StreamItem(addonName = "Test", addonId = "test", url = "https://example.invalid/video")
        val old = UsenetFallbackSession(stream, emptyList())
        val newer = UsenetFallbackSession(stream, emptyList())
        val url = "http://127.0.0.1:1234/stream/test-owner"
        try {
            UsenetFallbackHandoff.put(url, old)
            UsenetFallbackHandoff.put(url, newer)
            assertFalse(UsenetFallbackHandoff.takeIfOwned(url, old))
            assertSame(newer, UsenetFallbackHandoff.take(url))

            UsenetFallbackHandoff.put(url, old)
            assertTrue(UsenetFallbackHandoff.takeIfOwned(url, old))
            assertNull(UsenetFallbackHandoff.take(url))
        } finally {
            UsenetFallbackHandoff.take(url)
        }
    }
}
