package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class StreamLinkCacheStorageProfileTest {
    @Test
    fun `explicit profile storage key never depends on the active profile`() {
        val firstProfile = streamLinkCacheStorageKey("stream_link_123", profileId = 7)
        val secondProfile = streamLinkCacheStorageKey("stream_link_123", profileId = 8)

        assertEquals("stream_link_123_7", firstProfile)
        assertEquals("stream_link_123_8", secondProfile)
        assertNotEquals(firstProfile, secondProfile)
    }
}
