package com.nuvio.app.features.downloads

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.MetaPerson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OfflineBatchMetadataMemoHostTest {
    private fun meta(count: Int = 80, videos: List<MetaVideo> = List(count) {
        MetaVideo(id = "show:1:${it+1}", title = "Episode ${it+1}", season = 1, episode = it+1, overview = "Overview $it")
    }) = MetaDetails(
        id = "show", type = "series", name = "Show", videos = videos,
        genres = listOf("Drama"), seasonPosters = mapOf(1 to "poster"),
        cast = listOf(MetaPerson("Actor", "Role")),
    )

    private fun downloaded(episode: Int, type: String = "series") = DownloadItem(
        id = "download-$episode-$type", contentType = type, parentMetaId = "show", parentMetaType = type,
        videoId = "show:1:$episode", title = "Show", streamTitle = "stream", providerName = "demo",
        seasonNumber = 1, episodeNumber = episode, fileName = "$episode.mkv",
        status = DownloadStatus.Queued, createdAtEpochMs = episode.toLong(), updatedAtEpochMs = episode.toLong(),
    )

    private class Comparison(meta: MetaDetails) {
        val old = OfflineMetadataStore()
        val projected = OfflineMetadataStore()
        val memo = OfflineBatchMetadataMemo(meta) { true }
        var canonicalCalls = 0

        fun merge(meta: MetaDetails, retained: List<DownloadItem>, epoch: Long = 1L, ownerCurrent: Boolean = true) {
            val expected = old.merge(meta, retained)
            val actual = memo.mergeIfNeeded(meta, { projected[meta.id] }, retained, epoch, ownerCurrent) {
                canonicalCalls++
                projected.merge(meta, retained)
            }
            assertEquals(expected, actual)
            assertEquals(old.snapshot(), projected.snapshot())
        }

        fun seed(meta: MetaDetails, retained: List<DownloadItem>) {
            assertEquals(old.merge(meta, retained), projected.merge(meta, retained))
        }
    }

    @Test
    fun twoThousandFreshRowsAndOneHundredEpisodesNeedOnlyOneCanonicalMerge() {
        val meta = meta(count = 2_000)
        val comparison = Comparison(meta)
        val retained = mutableListOf<DownloadItem>()
        repeat(100) {
            retained += downloaded(it + 1)
            comparison.merge(meta, retained.toList())
        }
        // Removing retained fresh rows is also idempotent when no richer row was retained.
        comparison.merge(meta, retained.drop(20))
        // Same raw parent ID but different type must not enter the exact retained-coordinate set.
        comparison.merge(meta, retained + downloaded(9_000, type = "movie"))
        assertEquals(1, comparison.canonicalCalls)
        assertEquals(2_000, comparison.projected[meta.id]?.videos?.size)
    }

    @Test
    fun richerRetainedMetadataAndOmittedDownloadedRowsUseCanonicalMerge() {
        val fresh = meta(videos = List(80) {
            MetaVideo("show:1:${it+1}", "Episode ${it+1}", season = 1, episode = it+1)
        })
        val rich = fresh.copy(videos = fresh.videos.map {
            if (it.episode == 1) it.copy(overview = "Richer saved overview") else it
        } + MetaVideo("show:1:100", "Saved omitted", season = 1, episode = 100))
        val retained = listOf(downloaded(1), downloaded(100))
        val comparison = Comparison(fresh)
        comparison.seed(rich, retained)
        repeat(3) { comparison.merge(fresh, retained) }
        assertEquals(3, comparison.canonicalCalls)
        assertEquals("Richer saved overview", comparison.projected[fresh.id]?.videos?.first()?.overview)
        assertTrue(comparison.projected[fresh.id]!!.videos.any { it.episode == 100 })
    }

    @Test
    fun duplicateCoordinatesAndOverCapNeverAdmitProof() {
        val base = meta()
        val duplicate = base.copy(videos = base.videos + base.videos.first().copy(title = "Duplicate"))
        val tooMany = meta(count = 2_001)
        for (meta in listOf(duplicate, tooMany)) {
            val comparison = Comparison(meta)
            repeat(3) { comparison.merge(meta, listOf(downloaded(1))) }
            assertEquals(3, comparison.canonicalCalls)
        }
    }

    @Test
    fun missingCoordinateNeverReusesEvenWhenProviderHasNoSavedOmittedRow() {
        val meta = meta()
        val comparison = Comparison(meta)
        comparison.merge(meta, listOf(downloaded(1)))
        comparison.merge(meta, listOf(downloaded(1), downloaded(99)))
        assertEquals(2, comparison.canonicalCalls)
        comparison.merge(meta, listOf(downloaded(2)))
        assertEquals(2, comparison.canonicalCalls)
    }

    @Test
    fun changedInputRowsAndMutableMetadataCollectionsInvalidateProof() {
        val videos = meta().videos.toMutableList()
        val genres = mutableListOf("Drama")
        val posters = mutableMapOf(1 to "poster")
        val cast = mutableListOf(MetaPerson("Actor"))
        val meta = meta(videos = videos).copy(genres = genres, seasonPosters = posters, cast = cast)
        val comparison = Comparison(meta)
        comparison.merge(meta, listOf(downloaded(1)))
        comparison.merge(meta, listOf(downloaded(2)))
        assertEquals(1, comparison.canonicalCalls)
        videos[0] = videos[0].copy(title = "New title")
        genres += "Comedy"
        posters[1] = "new poster"
        cast[0] = MetaPerson("New actor")
        comparison.merge(meta, listOf(downloaded(3)))
        assertEquals(2, comparison.canonicalCalls)
        assertEquals("New title", comparison.projected[meta.id]?.videos?.first()?.title)
        assertEquals(listOf("Drama", "Comedy"), comparison.projected[meta.id]?.genres)
        assertEquals("new poster", comparison.projected[meta.id]?.seasonPosters?.get(1))
        assertEquals("New actor", comparison.projected[meta.id]?.cast?.first()?.name)
    }

    @Test
    fun reloadEpochStoreReplacementAndRetiredOwnerFallBackCanonically() {
        val meta = meta()
        val comparison = Comparison(meta)
        comparison.merge(meta, listOf(downloaded(1)), epoch = 1)
        comparison.merge(meta, listOf(downloaded(2)), epoch = 1)
        assertEquals(1, comparison.canonicalCalls)
        comparison.merge(meta, listOf(downloaded(3)), epoch = 2)
        assertEquals(2, comparison.canonicalCalls)
        val replacement = meta.copy(name = "Later metadata")
        comparison.seed(replacement, listOf(downloaded(3)))
        comparison.merge(meta, listOf(downloaded(4)), epoch = 2)
        assertEquals(3, comparison.canonicalCalls)
        comparison.merge(meta, listOf(downloaded(5)), epoch = 2, ownerCurrent = false)
        comparison.merge(meta, listOf(downloaded(6)), epoch = 2, ownerCurrent = true)
        assertEquals(5, comparison.canonicalCalls)
    }

    @Test
    fun mutableStoredBackingRowsCannotBypassCanonicalRepair() {
        val meta = meta()
        val comparison = Comparison(meta)
        comparison.merge(meta, listOf(downloaded(1)))
        val oldRows = comparison.old[meta.id]!!.videos as MutableList<StoredDownloadedVideoMeta>
        val projectedRows = comparison.projected[meta.id]!!.videos as MutableList<StoredDownloadedVideoMeta>
        oldRows[0] = oldRows[0].copy(title = "Mutated stored row")
        projectedRows[0] = projectedRows[0].copy(title = "Mutated stored row")
        comparison.merge(meta, listOf(downloaded(1)))
        assertEquals(2, comparison.canonicalCalls)
        assertEquals("Episode 1", comparison.projected[meta.id]?.videos?.first()?.title)
        comparison.merge(meta, listOf(downloaded(2)))
        assertEquals(2, comparison.canonicalCalls)
    }

    @Test
    fun proofConstructionFailureNeverTurnsSuccessfulCanonicalMergeIntoFailure() {
        val normal = meta()
        var reads = 0
        val fragile = object : AbstractList<MetaVideo>() {
            override val size: Int get() = normal.videos.size
            override fun get(index: Int): MetaVideo {
                reads++
                if (reads == normal.videos.size + 1) error("fixture proof traversal")
                return normal.videos[index]
            }
        }
        val meta = normal.copy(videos = fragile)
        val store = OfflineMetadataStore()
        val memo = OfflineBatchMetadataMemo(meta) { true }
        val retained = listOf(downloaded(1))
        var calls = 0
        assertTrue(memo.mergeIfNeeded(meta, { store[meta.id] }, retained, 1, true) {
            calls++
            store.merge(meta, retained)
        })
        assertEquals(normal.videos.size, store[meta.id]?.videos?.size)
        assertFalse(memo.mergeIfNeeded(meta, { store[meta.id] }, retained, 1, true) {
            calls++
            store.merge(meta, retained)
        })
        assertEquals(2, calls)
    }
}
