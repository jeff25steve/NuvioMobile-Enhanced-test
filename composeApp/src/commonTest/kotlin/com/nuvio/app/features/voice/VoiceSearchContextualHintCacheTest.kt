package com.nuvio.app.features.voice

import com.nuvio.app.features.profiles.ProfileSettingsOwner
import com.nuvio.app.features.profiles.CachedProfileAssociation
import com.nuvio.app.features.profiles.ProfileSettingsOwnership
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VoiceSearchContextualHintCacheTest {
    private fun owner(index: Int, revision: Long, row: String = "row") =
        VoiceSearchHintOwner(ProfileSettingsOwner(index, revision), CachedProfileAssociation("account", index, row))

    @Test
    fun reusedNumericProfileIndexCannotReadOldHints() {
        val cache = VoiceSearchContextualHintCache()
        val previous = owner(1, 2L)
        val current = owner(1, 3L)
        cache.publish(previous, listOf("private old profile title"))
        assertEquals(listOf("private old profile title"), cache.read(previous))
        assertEquals(emptyList(), cache.read(current))
        assertFalse(cache.isCachedFor(previous))
        assertFalse(cache.isCachedFor(current))
        cache.publish(current, listOf("new profile title"))
        assertEquals(listOf("new profile title"), cache.read(current))
    }

    @Test
    fun retiredLeaseCannotPublishAfterSameIndexReselection() {
        val ownership = ProfileSettingsOwnership(initialProfileId = 1)
        val cache = VoiceSearchContextualHintCache()
        val oldLease = ownership.beginSelection(1) {}
        assertTrue(ownership.finishSelection(oldLease))
        val association = CachedProfileAssociation("account", 1, "row")
        val old = VoiceSearchHintOwner(oldLease, association)
        ownership.runIfCurrent(oldLease) { cache.publish(old, listOf("old title")) }
        val currentLease = ownership.beginSelection(1) {}
        assertTrue(ownership.finishSelection(currentLease))
        val current = VoiceSearchHintOwner(currentLease, association)
        ownership.runIfCurrent(currentLease) { cache.publish(current, listOf("new title")) }
        assertEquals(null, ownership.runIfCurrent(oldLease) { cache.publish(old, listOf("stale title")) })
        assertEquals(listOf("new title"), ownership.runIfCurrent(currentLease) { cache.read(current) })
    }

    @Test
    fun replacementRowAtSameLeaseCannotReuseHints() {
        val cache = VoiceSearchContextualHintCache()
        val previous = owner(1, 2L, "old-row")
        val replacement = owner(1, 2L, "new-row")
        cache.publish(previous, listOf("old title"))
        assertEquals(emptyList(), cache.read(replacement))
        assertFalse(cache.isCachedFor(previous))
        assertFalse(cache.isCachedFor(replacement))
    }

    @Test
    fun explicitProfileResetDropsHintsEvenBeforeAnotherOwnerReads() {
        val cache = VoiceSearchContextualHintCache()
        val owner = owner(2, 5L)
        cache.publish(owner, listOf("old title"))
        assertTrue(cache.isCachedFor(owner))
        cache.clear()
        assertFalse(cache.isCachedFor(owner))
        assertEquals(emptyList(), cache.read(owner))
    }

    @Test
    fun emptyHintsAreStillACompletedWarmupForTheExactOwner() {
        val cache = VoiceSearchContextualHintCache()
        val owner = owner(3, 10L)
        cache.publish(owner, emptyList())
        assertTrue(cache.isCachedFor(owner))
        assertEquals(emptyList(), cache.read(owner))
    }
}
