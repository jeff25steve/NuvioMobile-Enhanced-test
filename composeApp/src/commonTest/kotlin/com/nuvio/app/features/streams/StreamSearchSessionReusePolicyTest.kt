package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StreamSearchSessionReusePolicyTest {
    @Test
    fun keepsAnInProgressSessionJoinableBeforeItsFirstResult() {
        assertTrue(
            shouldReuseStreamSearchSession(
                isComplete = false,
                hasResults = false,
                pluginWorkSkipped = false,
            ),
        )
    }

    @Test
    fun reusesCompletedSessionsOnlyWhenTheirResultsAreCacheable() {
        assertTrue(
            shouldReuseStreamSearchSession(
                isComplete = true,
                hasResults = true,
                pluginWorkSkipped = false,
            ),
        )
        assertFalse(
            shouldReuseStreamSearchSession(
                isComplete = true,
                hasResults = false,
                pluginWorkSkipped = false,
            ),
        )
        assertFalse(
            shouldReuseStreamSearchSession(
                isComplete = true,
                hasResults = true,
                pluginWorkSkipped = true,
            ),
        )
    }
}
