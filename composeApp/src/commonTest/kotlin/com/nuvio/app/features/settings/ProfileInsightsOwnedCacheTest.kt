package com.nuvio.app.features.settings

import com.nuvio.app.features.details.MetadataAccessOwner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ProfileInsightsOwnedCacheTest {
    private data class OwnerKey(val profileIndex: Int, val accountRevision: Int)
    private var current = OwnerKey(1, 1)
    private fun capture(key: OwnerKey = current) = MetadataAccessOwner(key) { action ->
        if (key == current) { action(); true } else false
    }

    @Test
    fun sameNumericProfileCannotReadPriorAccountCoreStatsOrSelectedCollection() {
        val cache = ProfileInsightsOwnedCache<Any, Any>()
        val first = capture()
        val core = Any()
        val stats = Any()
        val collection = ProfileInsightsOwnedValue(first.key, "old collection")
        assertTrue(cache.rememberCore(first, core))
        assertTrue(cache.rememberStats(first, core, stats))
        assertSame(core, cache.coreFor(first))
        assertSame(stats, cache.statsFor(first, core))
        assertEquals("old collection", collection.readFor(first))

        current = OwnerKey(1, 2)
        val next = capture()
        assertNull(cache.coreFor(next))
        assertNull(cache.statsFor(next, core))
        assertNull(collection.readFor(next))
        assertNull(collection.readFor(first))
        assertFalse(cache.rememberCore(first, Any()))
        assertFalse(cache.rememberStats(first, core, Any()))
    }

    @Test
    fun latePriorOwnerCannotReplaceNewReadySnapshot() {
        val cache = ProfileInsightsOwnedCache<Any, Any>()
        val first = capture()
        val old = Any()
        assertTrue(cache.rememberCore(first, old))

        current = OwnerKey(1, 2)
        val second = capture()
        val new = Any()
        val stats = Any()
        assertTrue(cache.rememberCore(second, new))
        assertTrue(cache.rememberStats(second, new, stats))
        assertFalse(cache.rememberCore(first, old))
        assertFalse(cache.rememberStats(first, old, Any()))
        assertSame(new, cache.coreFor(second))
        assertSame(stats, cache.statsFor(second, new))
    }

    @Test
    fun sameOwnerReuseDoesNotAcceptStatsForReplacedSource() {
        val cache = ProfileInsightsOwnedCache<Any, Any>()
        val first = capture()
        val firstCore = Any()
        val firstStats = Any()
        assertTrue(cache.rememberCore(first, firstCore))
        assertTrue(cache.rememberStats(first, firstCore, firstStats))
        val repeatedCapture = capture()
        assertSame(firstCore, cache.coreFor(repeatedCapture))
        assertSame(firstStats, cache.statsFor(repeatedCapture, firstCore))

        val replacement = Any()
        assertTrue(cache.rememberCore(repeatedCapture, replacement))
        assertFalse(cache.rememberStats(first, firstCore, firstStats))
        assertNull(cache.statsFor(first, replacement))
        assertNull(cache.statsFor(first, firstCore))
    }

    @Test
    fun retainedCollectionCannotBeReadByNewCurrentOwnerAtSameIndex() {
        val oldOwner = capture()
        val retained = ProfileInsightsOwnedValue(oldOwner.key, "old")
        current = OwnerKey(1, 2)
        assertNull(retained.readFor(capture()))
    }

    @Test
    fun actualSelectionStateRejectsQueuedPosterAfterSameIndexOwnerChange() {
        val oldOwner = capture()
        val sheet = ProfileInsightsSelection<String>()
        sheet.open(oldOwner, "prior profile")
        val captured = checkNotNull(sheet.currentFor(oldOwner))
        var navigations = 0
        val queuedPoster = { sheet.dispatch(captured, oldOwner) { navigations++ } }

        current = OwnerKey(1, 2)
        val newOwner = capture()
        assertNull(sheet.currentFor(newOwner))
        assertFalse(queuedPoster())
        assertEquals(0, navigations)

        sheet.open(newOwner, "current profile")
        val active = checkNotNull(sheet.currentFor(newOwner))
        assertFalse(queuedPoster())
        assertEquals("current profile", active.readFor(newOwner))
        assertTrue(sheet.dispatch(active, newOwner) { navigations++ })
        assertFalse(sheet.dispatch(active, newOwner) { navigations++ })
        assertNull(sheet.currentFor(newOwner))
        assertEquals(1, navigations)
    }

    @Test
    fun sameOwnerReplacementRejectsOldDismissAndPosterCallback() {
        val owner = capture()
        val sheet = ProfileInsightsSelection<String>()
        sheet.open(owner, "first")
        val old = checkNotNull(sheet.currentFor(owner))
        sheet.open(owner, "second")
        val active = checkNotNull(sheet.currentFor(owner))
        sheet.dismiss(old)
        assertSame(active, sheet.currentFor(owner))
        assertFalse(sheet.dispatch(old, owner) { error("retired poster must not navigate") })
        assertTrue(sheet.dispatch(active, owner) {})
    }

    @Test
    fun queuedRefreshCannotRetargetReplacementOwnerOrBinding() {
        val oldOwner = capture()
        val old = ProfileInsightsRefreshHandle(Any(), oldOwner)
        assertTrue(profileInsightsRefreshHandleIsCurrent(old, old))
        assertFalse(profileInsightsRefreshHandleIsCurrent(old, ProfileInsightsRefreshHandle(Any(), oldOwner)))

        current = OwnerKey(1, 2)
        val next = ProfileInsightsRefreshHandle(Any(), capture())
        assertFalse(profileInsightsRefreshHandleIsCurrent(old, next))
        assertFalse(profileInsightsRefreshHandleIsCurrent(old, old))
        assertTrue(profileInsightsRefreshHandleIsCurrent(next, next))
        assertFalse(profileInsightsRefreshHandleIsCurrent(next, null))
    }

    @Test
    fun revokedOrUnavailableOwnerCannotRenderRetainedComposeValue() {
        val owner = capture()
        val selection = ProfileInsightsOwnedValue(owner.key, "selection")
        assertEquals("selection", selection.readFor(owner))
        assertNull(selection.readFor(null))
        current = OwnerKey(2, 1)
        assertNull(selection.readFor(owner))
    }
}
