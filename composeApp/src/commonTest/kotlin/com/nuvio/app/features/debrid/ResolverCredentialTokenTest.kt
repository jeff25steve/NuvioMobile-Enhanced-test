package com.nuvio.app.features.debrid

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertNull

class ResolverCredentialTokenTest {
    @Test
    fun exactCredentialReuseAndRotationIncludingAba() {
        val a = assertNotNull(nextResolverCredentialToken(null, null, null, "provider", "synthetic A"))
        assertSame(a, nextResolverCredentialToken(a, "provider", "synthetic A", "provider", "synthetic A"))
        val b = assertNotNull(nextResolverCredentialToken(a, "provider", "synthetic A", "provider", "synthetic B"))
        assertNotEquals(a,b)
        val again = assertNotNull(nextResolverCredentialToken(b, "provider", "synthetic B", "provider", "synthetic A"))
        assertNotEquals(a,again)
        assertNotEquals(b,again)
    }

    @Test
    fun disablingAndChangingProviderOrProfileNeverRestoresOldToken() {
        val a = assertNotNull(nextResolverCredentialToken(null, null, null, "first", "synthetic"))
        assertNull(nextResolverCredentialToken(a, "first", "synthetic", null, null))
        assertNotEquals(a, nextResolverCredentialToken(null, null, null, "first", "synthetic"))
        assertNotEquals(a, nextResolverCredentialToken(a, "first", "synthetic", "second", "synthetic"))
        // A newly loaded profile passes no previous token, even with the same credential.
        assertNotEquals(a, nextResolverCredentialToken(null, null, null, "first", "synthetic"))
    }
}
