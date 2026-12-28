package com.nuvio.app.features.voice

import com.nuvio.app.features.profiles.ProfileSettingsOwner
import com.nuvio.app.features.profiles.ProfileSettingsOwnership
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VoiceSearchContextualHintCacheTest {
    @Test
    fun reusedNumericProfileIndexCannotReadOldHints() {
        val cache = VoiceSearchContextualHintCache()
        val previous = ProfileSettingsOwner(profileId = 1, revision = 2L)
        val current = ProfileSettingsOwner(profileId = 1, revision = 3L)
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
        val old = ownership.beginSelection(1) {}
        assertTrue(ownership.finishSelection(old))
        ownership.runIfCurrent(old) { cache.publish(old, listOf("old title")) }
        val current = ownership.beginSelection(1) {}
        assertTrue(ownership.finishSelection(current))
        ownership.runIfCurrent(current) { cache.publish(current, listOf("new title")) }
        assertEquals(null, ownership.runIfCurrent(old) { cache.publish(old, listOf("stale title")) })
        assertEquals(listOf("new title"), ownership.runIfCurrent(current) { cache.read(current) })
    }

    @Test
    fun explicitProfileResetDropsHintsEvenBeforeAnotherOwnerReads() {
        val cache = VoiceSearchContextualHintCache()
        val owner = ProfileSettingsOwner(profileId = 2, revision = 5L)
        cache.publish(owner, listOf("old title"))
        assertTrue(cache.isCachedFor(owner))
        cache.clear()
        assertFalse(cache.isCachedFor(owner))
        assertEquals(emptyList(), cache.read(owner))
    }

    @Test
    fun emptyHintsAreStillACompletedWarmupForTheExactOwner() {
        val cache = VoiceSearchContextualHintCache()
        val owner = ProfileSettingsOwner(profileId = 3, revision = 10L)
        cache.publish(owner, emptyList())
        assertTrue(cache.isCachedFor(owner))
        assertEquals(emptyList(), cache.read(owner))
    }
}
