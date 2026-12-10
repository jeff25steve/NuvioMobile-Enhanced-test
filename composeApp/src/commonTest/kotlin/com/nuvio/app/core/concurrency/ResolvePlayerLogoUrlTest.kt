package com.nuvio.app.core.concurrency

import kotlinx.coroutines.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ResolvePlayerLogoUrlTest {
    @Test
    fun `returns a nonblank logo URL`() = kotlinx.coroutines.test.runTest {
        assertEquals("https://example.com/logo.png", resolvePlayerLogoUrl {
            "https://example.com/logo.png"
        })
    }

    @Test
    fun `treats a failed optional logo lookup as missing artwork`() = kotlinx.coroutines.test.runTest {
        assertEquals(null, resolvePlayerLogoUrl<String> {
            throw IllegalStateException("metadata unavailable")
        })
    }

    @Test
    fun `propagates cancellation instead of swallowing it as a missing logo`() = kotlinx.coroutines.test.runTest {
        val cancellation = CancellationException("player screen left composition")
        val thrown = assertFailsWith<CancellationException> {
            resolvePlayerLogoUrl<String> { throw cancellation }
        }
        kotlin.test.assertSame(cancellation, thrown)
    }
}
