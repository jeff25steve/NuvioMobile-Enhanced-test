package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class CreditPageOwnerTest {
    private fun owner(key: String, current: () -> Boolean) = MetadataAccessOwner(key) { action ->
        if (current()) { action(); true } else false
    }

    @Test
    fun firstReadyOwnerCanBeAdmittedAfterInitialUnavailability() {
        val waiting = CreditPageOwnerAccess(null, admitted = false)
        assertSame(waiting, refreshCreditPageOwner(waiting) { null })
        val first = owner("first") { true }
        val ready = refreshCreditPageOwner(waiting) { first }
        assertSame(first, ready.owner)
        assertTrue(ready.admitted)
        assertSame(ready, refreshCreditPageOwner(ready) { error("must retain exact owner") })
    }

    @Test
    fun revokedRouteNeverRebindsToDifferentAccount() {
        var current = true
        val first = owner("first") { current }
        val access = CreditPageOwnerAccess(first, admitted = true)
        current = false
        val retired = refreshCreditPageOwner(access) { error("must not recapture when revoked") }
        assertNull(retired.owner)
        assertTrue(retired.admitted)
        assertSame(retired, refreshCreditPageOwner(retired) { error("must not rebind") })
    }
}
