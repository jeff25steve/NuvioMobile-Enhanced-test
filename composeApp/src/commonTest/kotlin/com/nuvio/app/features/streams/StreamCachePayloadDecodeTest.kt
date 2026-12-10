package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreamCachePayloadDecodeTest {
    @Test
    fun parserRunsOnceForAValidPayload() {
        var parseCalls = 0
        var decodeCalls = 0

        val decoded = decodePayloadOnce(
            raw = "valid",
            parse = { parseCalls += 1; "parsed" },
            hasLegacyClearKeys = { false },
            decode = { decodeCalls += 1; "decoded" },
        )

        assertEquals("decoded", decoded)
        assertEquals(1, parseCalls)
        assertEquals(1, decodeCalls)
    }

    @Test
    fun legacyClearKeyPayloadIsRejectedBeforeDecoding() {
        var decodeCalls = 0

        val decoded = decodePayloadOnce(
            raw = "legacy",
            parse = { "legacy-element" },
            hasLegacyClearKeys = { true },
            decode = { decodeCalls += 1; "decoded" },
        )

        assertNull(decoded)
        assertEquals(0, decodeCalls)
    }

    @Test
    fun malformedPayloadIsRejectedWithoutDecoding() {
        var decodeCalls = 0

        val decoded = decodePayloadOnce<String, String>(
            raw = "malformed",
            parse = { null },
            hasLegacyClearKeys = { false },
            decode = { decodeCalls += 1; it },
        )

        assertNull(decoded)
        assertEquals(0, decodeCalls)
    }

    @Test
    fun decodeFailureReturnsNull() {
        val decoded = decodePayloadOnce(
            raw = "valid",
            parse = { "parsed" },
            hasLegacyClearKeys = { false },
            decode = { throw IllegalArgumentException("bad payload") },
        )

        assertNull(decoded)
    }
}
