package com.nuvio.app.features.addons

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

class NuvioClientIdentityTest {
    @Test
    fun addsNuvioVersionWhenNoUserAgentIsProvided() {
        val headers = NuvioClientIdentity.withDefaultUserAgent(mapOf("Accept" to "application/json"))

        assertEquals("application/json", headers["Accept"])
        assertEquals(NuvioClientIdentity.userAgent, headers["User-Agent"])
        assertTrue(headers.getValue("User-Agent").startsWith("Nuvio/"))
    }

    @Test
    fun preservesCallerUserAgentRegardlessOfHeaderCasing() {
        val custom = mapOf("user-agent" to "CustomAddon/7", "Accept" to "application/json")

        val headers = NuvioClientIdentity.withDefaultUserAgent(custom)

        assertEquals(custom, headers)
        assertTrue(headers.containsKey("user-agent"))
    }

    @Test
    fun doesNotMutateTheOriginalHeadersWhenAddingIdentity() {
        val original = mapOf("Accept" to "application/json")

        val headers = NuvioClientIdentity.withDefaultUserAgent(original)

        assertEquals(mapOf("Accept" to "application/json"), original)
        assertNotSame(original, headers)
    }
}
