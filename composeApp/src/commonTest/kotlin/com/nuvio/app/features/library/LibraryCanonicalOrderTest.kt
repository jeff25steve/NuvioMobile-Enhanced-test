package com.nuvio.app.features.library

import com.nuvio.app.features.mdblist.MdbListIds
import com.nuvio.app.features.mdblist.MdbListItemType
import com.nuvio.app.features.mdblist.MdbListLibraryItem
import com.nuvio.app.features.mdblist.MdbListLibraryProjection
import com.nuvio.app.features.mdblist.MdbListLibrarySnapshot
import com.nuvio.app.features.mdblist.MdbListMedia
import com.nuvio.app.features.tracking.TrackingLibrarySorter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryCanonicalOrderTest {
    private val listKey = "mdblist:list:1"

    @Test
    fun firstSavedPositionSurvivesCanonicalAliasDuplicates() {
        val first = MdbListLibraryItem(
            MdbListItemType.MOVIE, MdbListMedia(MdbListIds(tmdb = 1), "First"),
        )
        val second = MdbListLibraryItem(
            MdbListItemType.MOVIE, MdbListMedia(MdbListIds(tmdb = 2), "Second"),
        )
        val alias = first.copy(media = first.media.copy(ids = MdbListIds(imdb = "tt1", tmdb = 1)))
        val series = first.copy(type = MdbListItemType.SHOW)
        val snapshot = MdbListLibrarySnapshot(itemsByList = mapOf(
            listKey to listOf(first, second, alias, series),
            "other-list" to listOf(second, alias),
        ))
        val projection = MdbListLibraryProjection(snapshot)
        val canonical = projection.find("tt1", "movie")!!
        assertEquals(3, projection.entries.size)
        assertEquals(mapOf(listKey to 0, "other-list" to 1), canonical.listRanks)
        assertEquals(1, projection.find("tmdb:2", "movie")!!.listRanks[listKey])
        assertEquals(3, projection.find("tmdb:1", "series")!!.listRanks[listKey])
        assertEquals(setOf(listKey, "other-list"), projection.membership("tmdb:1", "movie"))
    }

    @Test
    fun firstServerPositionSurvivesCanonicalDuplicatesInBothSortDirections() = runTest {
        val forward = listOf("movie:tt1", "movie:tmdb:2", "movie:tt1", "series:tmdb:1")
        val sorter = object : TrackingLibrarySorter {
            override fun observeAddedOrder(listKey: String, descending: Boolean) =
                flowOf(if (descending) forward else forward.reversed())
        }
        val forwardRanks = observeLibraryProviderOrders(sorter, listOf(listKey), LibrarySortOption.ADDED_DESC)
            .first { it.ranks.isNotEmpty() }.ranks.getValue(listKey)
        assertEquals(mapOf("movie:tt1" to 0, "movie:tmdb:2" to 1, "series:tmdb:1" to 3), forwardRanks)
        val reverseRanks = observeLibraryProviderOrders(sorter, listOf(listKey), LibrarySortOption.ADDED_ASC)
            .first { it.ranks.isNotEmpty() }.ranks.getValue(listKey)
        assertEquals(mapOf("series:tmdb:1" to 0, "movie:tt1" to 1, "movie:tmdb:2" to 2), reverseRanks)
    }
}
