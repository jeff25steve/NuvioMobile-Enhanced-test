package com.nuvio.app.features.details

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MetaCacheAdmissionTest {
    private data class Artifact(
        val base: String,
        val enriched: String? = null,
        val source: String = "addon",
        val weight: Int = 1,
    )

    private var revision = 1L
    private fun owner(observed: Long = revision) = MetadataAccessOwner(observed) { action ->
        if (observed != revision) false else {
            action()
            true
        }
    }

    private fun cache() = MetaCacheLru<Artifact>(maxEntries = 4, maxWeight = 8, weigh = Artifact::weight)
    private fun MetadataOwnerSlot.admitter(owner: MetadataAccessOwner, cache: MetaCacheLru<Artifact>) =
        assertNotNull(captureCacheAdmitter(owner, cache) { it.source != "offline" })

    @Test
    fun lateBackgroundBaseCannotEraseCompletedDetailsArtifact() = runTest {
        val slot = MetadataOwnerSlot()
        val cache = cache()
        val current = owner()
        assertTrue(slot.admit(current) {})
        val captured = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val background = async {
            val admit = slot.admitter(current, cache)
            captured.complete(Unit)
            finish.await()
            admit("movie:id", Artifact("late base"))
        }
        captured.await()
        val rich = Artifact("detail base", enriched = "complete details", weight = 3)
        cache["movie:id"] = rich
        finish.complete(Unit)
        assertSame(rich, background.await())
        assertSame(rich, cache["movie:id"])
    }

    @Test
    fun cacheAdmissionKeepsExactOnlineSourceAndDoesNotAffectProviderSpecificKeys() {
        val slot = MetadataOwnerSlot()
        val cache = cache()
        val current = owner()
        assertTrue(slot.admit(current) {})
        val admit = slot.admitter(current, cache)
        val online = Artifact("provider B", source = "B")
        cache["movie:id"] = online
        val pinned = Artifact("preferred A", enriched = "preferred details", source = "A")
        cache["movie:id:provider:A"] = pinned

        assertSame(online, admit("movie:id", Artifact("late provider A", source = "A")))
        assertSame(online, cache["movie:id"])
        assertSame(pinned, cache["movie:id:provider:A"])

        // Explicit refresh still uses the original replacing writer.
        val refreshed = Artifact("explicit refresh", source = "A")
        assertTrue(cache.captureWriter()("movie:id", refreshed))
        assertSame(refreshed, cache["movie:id"])
        assertSame(pinned, cache["movie:id:provider:A"])
    }

    @Test
    fun realOnlineResultMayReplaceOfflineFallback() {
        val slot = MetadataOwnerSlot()
        val cache = cache()
        val current = owner()
        assertTrue(slot.admit(current) {})
        val admit = slot.admitter(current, cache)
        cache["series:id"] = Artifact("offline copy", source = "offline")
        val online = Artifact("online result")
        assertSame(online, admit("series:id", online))
        assertSame(online, cache["series:id"])
    }

    @Test
    fun clearOrTrimRejectsOldAdmissionEvenWhenTheTitleExistsAgain() {
        val slot = MetadataOwnerSlot()
        val cache = cache()
        val current = owner()
        assertTrue(slot.admit(current) {})
        val beforeClear = slot.admitter(current, cache)
        cache.clear()
        val afterClear = Artifact("new settings")
        cache["movie:id"] = afterClear
        assertNull(beforeClear("movie:id", Artifact("old settings")))
        assertSame(afterClear, cache["movie:id"])

        val beforeTrim = slot.admitter(current, cache)
        cache.retainOnly("movie:id")
        assertNull(beforeTrim("series:idle", Artifact("late idle")))
        assertNull(beforeTrim("movie:id", Artifact("late active")))
        assertNull(cache["series:idle"])
        assertSame(afterClear, cache["movie:id"])
    }

    @Test
    fun originalOwnerFenceRejectsRevokedAndReplacementOwners() {
        val slot = MetadataOwnerSlot()
        val cache = cache()
        val a = owner()
        assertTrue(slot.admit(a) {})
        val oldAdmit = slot.admitter(a, cache)
        revision++
        // The metadata slot has not been cleaned yet, but its original owner
        // is already stale and cannot execute the admission.
        assertNull(oldAdmit("movie:id", Artifact("owner A")))
        assertNull(slot.captureCacheAdmitter(a, cache) { true })

        val b = owner()
        assertTrue(slot.admit(b) { cache.clear() })
        val newValue = Artifact("owner B")
        assertSame(newValue, slot.admitter(b, cache)("movie:id", newValue))
        assertNull(oldAdmit("movie:id", Artifact("late owner A")))
        assertSame(newValue, cache["movie:id"])
    }

    @Test
    fun retainedArtifactKeepsItsWeightAndRefreshesRecency() {
        val slot = MetadataOwnerSlot()
        val cache = MetaCacheLru<Artifact>(maxEntries = 2, maxWeight = 6, weigh = Artifact::weight)
        val current = owner()
        assertTrue(slot.admit(current) {})
        val admit = slot.admitter(current, cache)
        val rich = Artifact("rich", enriched = "complete", weight = 3)
        cache["movie:id"] = rich
        cache["series:other"] = Artifact("other", weight = 2)

        assertSame(rich, admit("movie:id", Artifact("unneeded heavy response", weight = 10)))
        assertEquals(2, cache.size)
        val third = Artifact("third", weight = 2)
        cache["movie:third"] = third
        assertNull(cache["series:other"])
        assertSame(rich, cache["movie:id"])
        assertSame(third, cache["movie:third"])
    }

    @Test
    fun cancelledWaiterBeforeCompletionLeavesNoArtifact() = runTest {
        val slot = MetadataOwnerSlot()
        val cache = cache()
        val current = owner()
        assertTrue(slot.admit(current) {})
        val captured = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val background = async {
            val admit = slot.admitter(current, cache)
            captured.complete(Unit)
            finish.await()
            admit("movie:id", Artifact("cancelled"))
        }
        captured.await()
        background.cancelAndJoin()
        finish.complete(Unit)
        assertNull(cache["movie:id"])
        val fresh = Artifact("fresh")
        assertSame(fresh, slot.admitter(current, cache)("movie:id", fresh))
    }
}
