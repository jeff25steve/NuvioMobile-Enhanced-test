package com.nuvio.app.features.autosync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AutoSyncSyncedSubtitleTest {
    @Test
    fun startingANewRunClearsPreviousSyncedChip() {
        AutoSyncSyncedSubtitle.clear()
        AutoSyncSyncedSubtitle.mark("https://example.test/old.srt")

        val run = AutoSyncSyncedSubtitle.start("https://example.test/new.srt")

        assertEquals("https://example.test/new.srt", run.url)
        assertEquals(AutoSyncState.IN_PROGRESS, AutoSyncSyncedSubtitle.status.value?.state)
        assertNull(AutoSyncSyncedSubtitle.url.value)
        AutoSyncSyncedSubtitle.clear()
    }

    @Test
    fun successfulAudioFallbackKeepsSyncedChipAfterRunEnds() {
        AutoSyncSyncedSubtitle.clear()
        val run = AutoSyncSyncedSubtitle.start("https://example.test/movie.srt")

        AutoSyncSyncedSubtitle.mark(run.url)
        AutoSyncSyncedSubtitle.end(run)

        assertEquals(run.url, AutoSyncSyncedSubtitle.url.value)
        assertEquals(AutoSyncState.SYNCED, AutoSyncSyncedSubtitle.status.value?.state)
        AutoSyncSyncedSubtitle.clear()
    }

    @Test
    fun failedAudioFallbackDoesNotLeaveAFalseSyncedChip() {
        AutoSyncSyncedSubtitle.clear()
        val run = AutoSyncSyncedSubtitle.start("https://example.test/movie.srt")

        AutoSyncSyncedSubtitle.fail(run)
        AutoSyncSyncedSubtitle.end(run)

        assertNull(AutoSyncSyncedSubtitle.url.value)
        assertEquals(AutoSyncState.FAILED, AutoSyncSyncedSubtitle.status.value?.state)
        AutoSyncSyncedSubtitle.clear()
    }
}
