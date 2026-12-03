package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryPushRetryPolicyTest {
    @Test
    fun retryDelayUsesCappedExponentialBackoff() {
        assertEquals(10_000L, libraryPushRetryDelayMs(1))
        assertEquals(30_000L, libraryPushRetryDelayMs(2))
        assertEquals(90_000L, libraryPushRetryDelayMs(3))
        assertEquals(300_000L, libraryPushRetryDelayMs(4))
        assertEquals(900_000L, libraryPushRetryDelayMs(5))
        assertEquals(1_800_000L, libraryPushRetryDelayMs(6))
        assertEquals(1_800_000L, libraryPushRetryDelayMs(20))
    }
}
