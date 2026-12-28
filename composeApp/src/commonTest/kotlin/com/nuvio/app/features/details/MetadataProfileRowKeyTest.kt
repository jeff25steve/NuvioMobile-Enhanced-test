package com.nuvio.app.features.details

import com.nuvio.app.features.profiles.NuvioProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class MetadataProfileRowKeyTest {
    private val row = NuvioProfile(id = "row-a", userId = "account", profileIndex = 1, name = "A")

    @Test
    fun metadataIdentityChangesOnlyWithProfileRecordAssociation() {
        val key = metadataProfileRowKey(row)
        val presentation = row.copy(name = "Renamed", avatarId = "different")
        assertEquals(key, metadataProfileRowKey(presentation))
        assertTrue(key.matches(presentation))
        assertNotEquals(key, metadataProfileRowKey(row.copy(id = "row-b")))
        assertFalse(key.matches(row.copy(id = "row-b")))
        assertNotEquals(key, metadataProfileRowKey(row.copy(userId = "other-account")))
        assertNotEquals(key, metadataProfileRowKey(row.copy(profileIndex = 2)))
    }

    @Test
    fun initialMissingRowIsNotAnAnonymousLegacyRowAndKeysDoNotLogIdentity() {
        assertEquals(metadataProfileRowKey(null), metadataProfileRowKey(null))
        assertNotEquals(metadataProfileRowKey(null), metadataProfileRowKey(NuvioProfile()))
        assertTrue(metadataProfileRowKey(null).matches(null))
        assertFalse(metadataProfileRowKey(null).matches(NuvioProfile()))
        assertEquals("MetadataProfileRowKey", metadataProfileRowKey(row).toString())
    }
}
