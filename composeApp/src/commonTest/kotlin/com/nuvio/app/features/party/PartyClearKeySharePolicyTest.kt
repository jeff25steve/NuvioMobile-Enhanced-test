package com.nuvio.app.features.party

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PartyClearKeySharePolicyTest {

    @Test
    fun clearKeyStreamsAreNeverSharedInPartyPayloads() {
        assertFalse(canSharePartyStreamWithClearKeys("00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100"))
    }

    @Test
    fun clearStreamsRemainShareable() {
        assertTrue(canSharePartyStreamWithClearKeys(null))
        assertTrue(canSharePartyStreamWithClearKeys(""))
    }
}
