package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.tracking.WatchProgressSource
import kotlin.test.Test
import kotlin.test.assertEquals

class WatchProgressSourceProjectionTest {
    @Test
    fun `remote source excludes every Nuvio progress entry`() {
        val nuvioEntries = listOf(
            entry(parentMetaId = "shared", updatedAt = 200L),
            entry(parentMetaId = "nuvio-only", updatedAt = 300L),
        )
        val providerEntries = listOf(
            entry(parentMetaId = "shared", updatedAt = 100L),
        )

        listOf(WatchProgressSource.TRAKT, WatchProgressSource.SIMKL).forEach { source ->
            val projected = projectWatchProgressSourceEntries(
                source = source,
                nuvioEntries = nuvioEntries,
                providerEntries = providerEntries,
            )

            assertEquals(providerEntries, projected)
        }
    }

    @Test
    fun `Nuvio source excludes every provider progress entry`() {
        val nuvioEntries = listOf(entry(parentMetaId = "nuvio"))
        val providerEntries = listOf(entry(parentMetaId = "provider"))

        val projected = projectWatchProgressSourceEntries(
            source = WatchProgressSource.NUVIO_SYNC,
            nuvioEntries = nuvioEntries,
            providerEntries = providerEntries,
        )

        assertEquals(nuvioEntries, projected)
    }


    @Test
    fun `local source reuses its detached snapshot without reading provider state`() {
        val localEntries = listOf(entry(parentMetaId = "local-a"), entry(parentMetaId = "local-b"))
        var localReads = 0
        var providerReads = 0

        val selected = selectWatchProgressSourceEntries(
            source = WatchProgressSource.NUVIO_SYNC,
            nuvioEntries = { localReads++; localEntries },
            providerEntries = { providerReads++; emptyList() },
        )

        assertSame(localEntries, selected)
        assertEquals(1, localReads)
        assertEquals(0, providerReads)
    }

    @Test
    fun `provider source detaches provider snapshot without reading local state`() {
        val providerEntries = mutableListOf(entry(parentMetaId = "provider-a"), entry(parentMetaId = "provider-b"))
        var localReads = 0
        var providerReads = 0

        val selected = selectWatchProgressSourceEntries(
            source = WatchProgressSource.TRAKT,
            nuvioEntries = { localReads++; emptyList() },
            providerEntries = { providerReads++; providerEntries },
        )

        assertEquals(providerEntries, selected)
        assertNotSame(providerEntries, selected)
        assertEquals(0, localReads)
        assertEquals(1, providerReads)
    }

    private fun entry(
        parentMetaId: String,
        updatedAt: Long = 1L,
    ): WatchProgressEntry = WatchProgressEntry(
        contentType = "series",
        parentMetaId = parentMetaId,
        parentMetaType = "series",
        videoId = "$parentMetaId:1:1",
        title = parentMetaId,
        seasonNumber = 1,
        episodeNumber = 1,
        lastPositionMs = 10L,
        durationMs = 100L,
        lastUpdatedEpochMs = updatedAt,
    )
}
