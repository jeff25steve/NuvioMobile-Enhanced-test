package com.nuvio.app.features.usenet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UsenetPlaybackFailureKindTest {
    @Test
    fun readsSingleValueResponseHeaders() {
        assertEquals(
            "connection_reset",
            UsenetPlayback.failureKind(mapOf("X-Usenet-Failure" to " connection_reset ")),
        )
    }

    @Test
    fun readsFirstNonBlankValueFromMultiValueResponseHeaders() {
        assertEquals(
            "unavailable",
            UsenetPlayback.failureKind(mapOf("x-usenet-failure" to listOf("", " unavailable "))),
        )
    }

    @Test
    fun ignoresMissingAndBlankFailureHeaders() {
        assertNull(UsenetPlayback.failureKind(mapOf("Content-Type" to "video/mp4")))
        assertNull(UsenetPlayback.failureKind(mapOf("X-Usenet-Failure" to "  ")))
        assertNull(UsenetPlayback.failureKind(mapOf("X-Usenet-Failure" to listOf("", " "))))
    }
}
