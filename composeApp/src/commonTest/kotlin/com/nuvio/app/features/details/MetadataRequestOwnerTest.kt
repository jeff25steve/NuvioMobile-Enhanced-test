package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetadataRequestOwnerTest {
    private var generation = 1L
    private var ready = true
    private fun owner(revision: Long = generation) =
        MetadataAccessOwner(revision) { action ->
            if (!ready || revision != generation) false else {
                action()
                true
            }
        }

    @Test
    fun previouslyCheckedOwnerCannotRecaptureReplacementAtRequestAdmission() {
        val slot = MetadataOwnerSlot()
        val a = owner()
        assertTrue(slot.admit(a) {})
        assertTrue(a.isCurrent())
        generation++
        val b = owner()
        assertTrue(slot.admit(b) {})
        var currentCaptures = 0
        var admissions = 0
        val admitted = selectMetadataRequestOwner(a,
            captureCurrent = { currentCaptures++; slot.currentIfValid() },
            admitRequired = { requested -> admissions++; requested.takeIf { slot.admit(it) {} } })
        assertNull(admitted)
        assertEquals(0, currentCaptures)
        assertEquals(1, admissions)
        assertEquals(b, slot.currentIfValid())
    }

    @Test
    fun suppliedCurrentOwnerCanAdmitEmptySlotAndKeepSameOwnerOfflineCache() {
        val slot = MetadataOwnerSlot()
        val a = owner()
        var cache = "offline"
        var resets = 0
        fun admit(requested: MetadataAccessOwner): MetadataAccessOwner? =
            requested.takeIf { slot.admit(it) { hadOwner -> if (hadOwner) { resets++; cache = "empty" } } }
        val first = assertNotNull(selectMetadataRequestOwner(a,
            captureCurrent = { error("Required owner must not recapture") }, admitRequired = ::admit))
        assertEquals("offline", slot.read(first) { cache })
        val second = assertNotNull(selectMetadataRequestOwner(owner(),
            captureCurrent = { error("Required owner must not recapture") }, admitRequired = ::admit))
        assertEquals("offline", slot.read(second) { cache })
        assertEquals(0, resets)
        ready = false
        assertNull(selectMetadataRequestOwner(a,
            captureCurrent = { error("Revoked request must not recapture") }, admitRequired = ::admit))
    }

    @Test
    fun ordinaryCallerStillCapturesCurrentOwnerWhenNoRequiredLeaseSupplied() {
        val a = owner()
        var captures = 0
        assertEquals(a, selectMetadataRequestOwner(null,
            captureCurrent = { captures++; a },
            admitRequired = { error("Unbound request must retain legacy capture") }))
        assertEquals(1, captures)
    }
}
