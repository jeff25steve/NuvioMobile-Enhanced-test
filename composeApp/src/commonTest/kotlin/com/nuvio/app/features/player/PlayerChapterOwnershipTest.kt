package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerChapterOwnershipTest {
    private val current = PlaybackKey("current", "episode", 1, 2)
    private val other = current.copy(sourceIdentity = "other")
    private val direct = listOf(PlayerChapter(0L, "Direct"), PlayerChapter(10_000L, "Main"))
    private val snapshot = listOf(PlayerChapter(0L, "Snapshot"), PlayerChapter(20_000L, "Main"))

    @Test
    fun delayedControllerResultCannotPublishForReplacedPlayback() {
        assertNull(chooseChapterReadResult(other, current, direct, current, snapshot))
        assertNull(chooseChapterReadResult(other, current, emptyList(), current, snapshot))
    }

    @Test
    fun emptyDirectResultRetainsChaptersFromExactPlaybackSnapshot() {
        assertEquals(snapshot, chooseChapterReadResult(current, current, emptyList(), current, snapshot))
        assertEquals(snapshot, chooseChapterReadResult(current, current, listOf(direct.first()), current, snapshot))
    }

    @Test
    fun nonemptyNativeControllerResultStillTakesPrecedence() {
        assertEquals(direct, chooseChapterReadResult(current, current, direct, current, snapshot))
    }

    @Test
    fun staleOrUnownedSnapshotCannotBecomeChapterFallback() {
        assertEquals(emptyList(), chooseChapterReadResult(current, current, emptyList(), other, snapshot))
        assertEquals(emptyList(), chooseChapterReadResult(current, current, emptyList(), null, snapshot))
    }

    @Test
    fun metadataRefreshKeepsRawChaptersOnlyForExactCurrentOwner() {
        assertEquals(direct, ownedChapterDetectionInput(current, current, current, direct, emptyList()))
        assertEquals(snapshot, ownedChapterDetectionInput(current, current, other, direct, snapshot))
        assertEquals(emptyList(), ownedChapterDetectionInput(current, other, current, direct, snapshot))
        assertEquals(emptyList(), ownedChapterDetectionInput(current, current, other, direct, emptyList()))
    }

    @Test
    fun emptyDirectAndSnapshotCannotEraseAlreadyKnownCurrentChapters() {
        assertEquals(direct, chooseChapterReadResult(current, current, emptyList(), current, emptyList(), current, direct))
        assertEquals(emptyList(), chooseChapterReadResult(current, current, emptyList(), current, emptyList(), other, direct))
    }
}
