package com.nuvio.app.features.home

import com.nuvio.app.features.catalog.CatalogTarget
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HomeCatalogSectionTest {
    @Test
    fun `refresh installation checks its generation and seeds from the latest owner`() {
        val store = HomeSectionStore()
        val empty = store.current
        val row = section(1, false)
        val restored = HomeSectionBuffer.restore(listOf("a" to row))
        assertTrue(store.commit(empty, restored) {})
        val accepted = store.beginRefresh(listOf("a", "a")) { true }
        assertSame(accepted, store.current)
        assertSame(row, store.current.snapshot()["a"])

        val cleared = HomeSectionBuffer()
        store.replace(cleared)
        assertNull(store.beginRefresh(listOf("a")) { false })
        assertSame(cleared, store.current)
        assertFalse(store.current.snapshot().isNotEmpty())
    }

    @Test
    fun `a delayed restore cannot displace a live refresh or a new profile`() {
        val store = HomeSectionStore()
        val empty = store.current
        val restored = HomeSectionBuffer.restore(listOf("a" to section(1, false)))
        val refresh = HomeSectionBuffer(listOf("a"))
        store.replace(refresh)
        assertFalse(store.commit(empty, restored) { error("stale disk publication") })
        val result = section(2, false)
        refresh.record("a", result)
        assertSame(result, store.current.snapshot()["a"])

        val retry = HomeSectionBuffer(listOf("a"), refresh.snapshot())
        store.replace(retry)
        assertFalse(store.commit(refresh) { error("late completion of the same request key") })
        assertTrue(store.commit(retry) { assertSame(result, retry.snapshot()["a"]) })

        val cleared = HomeSectionBuffer()
        store.replace(cleared)
        assertFalse(store.commit(retry) { error("late profile publication") })
        assertFalse(store.commit(empty, restored) { error("late profile restore") })
        assertTrue(store.commit(cleared, restored) {})
        assertSame(restored, store.current)
    }

    @Test
    fun `settings can read a pending batch without changing older publications`() {
        val buffer = HomeSectionBuffer(setOf("a", "b"))
        val first = section(1, false)
        val second = first.copy(title = "Second")
        val replacement = first.copy(title = "Replacement")
        val empty = buffer.snapshot()
        assertFalse(empty.isNotEmpty())
        buffer.record("a", first)
        val displayed = buffer.snapshot()
        assertTrue(displayed.isNotEmpty())
        assertSame(displayed, buffer.snapshot())

        buffer.record("b", second)
        buffer.record("a", replacement)
        val settings = buffer.snapshot()
        assertSame(replacement, settings["a"])
        assertSame(second, settings["b"])
        assertNull(settings["other"])
        assertSame(first, displayed["a"])
        assertNull(displayed["b"])
        assertFalse(empty.isNotEmpty())
    }

    @Test
    fun `new refresh keeps only requested cache keys and is isolated from late results`() {
        val first = section(1, false)
        val replacement = first.copy(title = "Replacement")
        val previous = HomeSectionBuffer.restore(
            listOf("a" to first, "b" to first, "a" to replacement),
        )
        val next = HomeSectionBuffer(setOf("c", "a"), previous.snapshot())
        previous.record("a", first)
        assertSame(replacement, next.snapshot()["a"])
        assertNull(next.snapshot()["b"])
        assertNull(next.snapshot()["c"])
        next.record("c", replacement)
        assertNull(previous.snapshot()["c"])
        assertSame(first, previous.snapshot()["a"])
    }

    @Test
    fun `can open catalog when page has more below preview limit`() {
        val section = section(
            availableItemCount = 11,
            hasMore = true,
        )

        assertTrue(section.canOpenCatalog(previewLimit = 18))
    }

    @Test
    fun `can open catalog when non paginated section exceeds preview limit`() {
        val section = section(
            availableItemCount = 19,
            hasMore = false,
        )

        assertTrue(section.canOpenCatalog(previewLimit = 18))
    }

    @Test
    fun `cannot open catalog when section fits preview and has no more pages`() {
        val section = section(
            availableItemCount = 11,
            hasMore = false,
        )

        assertFalse(section.canOpenCatalog(previewLimit = 18))
    }

    private fun section(
        availableItemCount: Int,
        hasMore: Boolean,
    ): HomeCatalogSection =
        HomeCatalogSection(
            key = "addon:movie:popular",
            title = "Popular",
            subtitle = "Addon",
            addonName = "Addon",
            target = CatalogTarget.Addon(
                manifestUrl = "https://example.com/manifest.json",
                contentType = "movie",
                catalogId = "popular",
                supportsPagination = hasMore,
            ),
            items = listOf(
                MetaPreview(
                    id = "tt1",
                    type = "movie",
                    name = "Movie",
                ),
            ),
            availableItemCount = availableItemCount,
            hasMore = hasMore,
        )

    @Test
    fun `poster overlay cache reuses transformed sections until source or pattern changes`() {
        val cache = HomePosterOverlayCache()
        val source = section(availableItemCount = 1, hasMore = false)
        var transformCount = 0

        fun transform(section: HomeCatalogSection): HomeCatalogSection {
            transformCount++
            return section.copy(title = "Transformed")
        }

        val first = cache.getOrApply("home:popular", source, "pattern-a", ::transform)
        val repeated = cache.getOrApply("home:popular", source, "pattern-a", ::transform)

        assertSame(first, repeated)
        assertEquals(1, transformCount)

        val changedPattern = cache.getOrApply("home:popular", source, "pattern-b", ::transform)
        assertNotSame(first, changedPattern)
        assertEquals(2, transformCount)

        val changedSource = cache.getOrApply("home:popular", source.copy(), "pattern-b", ::transform)
        assertNotSame(changedPattern, changedSource)
        assertEquals(3, transformCount)

        cache.retainKeys(emptySet())
        cache.getOrApply("home:popular", source.copy(), "pattern-b", ::transform)
        assertEquals(4, transformCount)
    }

}
