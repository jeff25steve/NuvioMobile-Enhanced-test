package com.nuvio.app.features.cloud

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CloudLibraryViewModeTest {
    @Test
    fun absentOrUnknownPreferenceRetainsTheExistingListView() {
        for (stored in listOf(null, "", " ", "unknown", "list", " list ")) {
            assertFalse(cloudPosterModeFromStorage(stored))
        }
    }

    @Test
    fun explicitPosterPreferenceIsHonored() {
        assertTrue(cloudPosterModeFromStorage("poster"))
        assertTrue(cloudPosterModeFromStorage(" poster "))
    }
}
