package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EpisodeSpoilerPreferenceTest {
    @Test
    fun keyIncludesExactAccountRecordAndProfileIndex() {
        val row = MetadataProfileRowKey(1, "account", "record")
        val key = episodeSpoilerPreferenceKey(row)
        assertTrue(key != null)
        assertNotEquals(key, episodeSpoilerPreferenceKey(row.copy(userId = "other")))
        assertNotEquals(key, episodeSpoilerPreferenceKey(row.copy(recordId = "replacement")))
        assertNotEquals(key, episodeSpoilerPreferenceKey(row.copy(profileIndex = 2)))
        assertNotEquals(
            episodeSpoilerPreferenceKey(row.copy(userId = "a:b", recordId = "c")),
            episodeSpoilerPreferenceKey(row.copy(userId = "a", recordId = "b:c")),
        )
        assertNull(episodeSpoilerPreferenceKey(row.copy(userId = "")))
        assertNull(episodeSpoilerPreferenceKey(row.copy(recordId = null)))
        assertNull(episodeSpoilerPreferenceKey(row.copy(profileIndex = null)))
        assertNull(episodeSpoilerPreferenceKey(row.copy(recordId = "x".repeat(257))))
    }

    @Test
    fun retiredAccessMasksOldTextAndCannotWriteReplacementPreference() {
        var current = true
        val writes = mutableListOf<Boolean>()
        val access = EpisodeSpoilerAccess({ current }, false, writes::add)
        assertFalse(access.hideTextNow())
        assertTrue(access.editable)
        access.setEnabled(true)
        assertEquals(listOf(true), writes)
        current = false
        assertTrue(access.hideTextNow())
        assertFalse(access.editable)
        access.setEnabled(false)
        assertEquals(listOf(true), writes)
        val enabled = EpisodeSpoilerAccess({ true }, true, null)
        assertTrue(enabled.hideTextNow())
        assertFalse(enabled.editable)
    }
}
