package com.nuvio.app.features.mdblist

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class MdbListOrderProjectionTest {
    @Test
    fun emptyOrderDoesNotReadLibraryRows() {
        val unexpected = object : AbstractList<MdbListLibraryItem>() {
            override val size = 1
            override fun get(index: Int): MdbListLibraryItem = error("Empty order needs no library rows")
        }
        assertEquals(emptyList(), mdbListLibraryOrderKeys(mapOf("list" to unexpected), emptyList(), false))
    }

    @Test
    fun exactAliasPrecedenceAcrossMixedAndHomogeneousOrders() {
        val rng = Random(109)
        repeat(100) {
            val rows = List(80) { row ->
                val type = MdbListItemType.entries.random(rng)
                val ids = MdbListIds(
                    imdb = if (rng.nextBoolean()) "tt${rng.nextInt(20)}" else null,
                    tmdb = rng.nextLong(25),
                    tvdb = if (rng.nextBoolean()) rng.nextLong(20) else null,
                    trakt = if (rng.nextBoolean()) rng.nextLong(20) else null,
                )
                MdbListLibraryItem(type, MdbListMedia(ids, title = "row$row"))
            }
            val byList = rows.chunked(13).mapIndexed { i, list -> "$i" to list }.toMap()
            val order = List(rng.nextInt(1, 90)) {
                val row = rows.random(rng)
                MdbListLibraryOrderItem(row.type, if (rng.nextBoolean()) row.media.ids else MdbListIds(tmdb = row.media.ids.tmdb))
            }
            for (selection in listOf(order, order.filter { it.type == MdbListItemType.MOVIE }, order.filter { it.type != MdbListItemType.MOVIE }, emptyList())) {
                for (reverse in listOf(false, true)) {
                    assertEquals(originalOrderKeys(byList, selection, reverse), mdbListLibraryOrderKeys(byList, selection, reverse))
                }
            }
        }
    }

    /** Unoptimized algorithm: preserves alias and last-write precedence as a differential oracle. */
    private fun originalOrderKeys(
        itemsByList: Map<String, List<MdbListLibraryItem>>,
        order: List<MdbListLibraryOrderItem>,
        reversed: Boolean,
    ): List<String> {
        val index = MdbListMediaIndex(MdbListSyncSnapshot(0))
        itemsByList.values.flatten().forEach { index.add(it.type, it.media) }
        val keys = buildMap {
            itemsByList.values.flatten().forEach { item ->
                val media = index.resolve(item.type, item.media.ids)
                val type = if (item.type == MdbListItemType.MOVIE) "movie" else "series"
                media.ids.aliases().forEach { put(item.type to it, "$type:${media.ids.contentId}") }
            }
        }
        return (if (reversed) order.asReversed() else order).map { item ->
            val type = if (item.type == MdbListItemType.MOVIE) "movie" else "series"
            item.ids.aliases().firstNotNullOfOrNull { keys[item.type to it] } ?: "$type:${item.ids.contentId}"
        }
    }
}
