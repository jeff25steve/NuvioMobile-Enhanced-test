package com.nuvio.app.features.addons

import com.nuvio.app.core.network.API_RESPONSE_MAX_BYTES
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AddonHttpTextLimitTest {
    @Test
    fun oversizedTextResponsesAreBoundedAndMarkedAsTruncated() {
        val oversized = "a".repeat(API_RESPONSE_MAX_BYTES + 4_096)
        val response = oversized.toResponseBody("text/plain; charset=utf-8".toMediaType())

        val text = readResponseBody(response)

        assertTrue(text.length <= API_RESPONSE_MAX_BYTES + 32)
        assertTrue(text.endsWith("...[truncated]"))
    }

    @Test
    fun responsesBelowTheLimitAreReturnedUnchanged() {
        val manifest = """{"id":"demo.addon","name":"Demo"}"""
        val response = manifest.toResponseBody("application/json".toMediaType())

        assertEquals(manifest, readResponseBody(response))
    }

    @Test
    fun missingResponseBodyReturnsAnEmptyString() {
        assertEquals("", readResponseBody(null))
    }
}
