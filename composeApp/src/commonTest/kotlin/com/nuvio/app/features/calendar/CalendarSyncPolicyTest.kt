package com.nuvio.app.features.calendar

import kotlin.test.Test
import kotlin.test.assertFalse

class CalendarSyncPolicyTest {

    @Test
    fun remoteSyncRemainsDisabledUntilBackendOwnershipPoliciesAreVerified() {
        assertFalse(CALENDAR_REMOTE_SYNC_ENABLED)
    }
}
