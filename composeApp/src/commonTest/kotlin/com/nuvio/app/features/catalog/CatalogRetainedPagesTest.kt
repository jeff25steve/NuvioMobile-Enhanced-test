package com.nuvio.app.features.catalog

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CatalogRetainedPagesTest {
    private val sourceSnapshot = Any()
    private val sourceRow = Any()
    private fun lease(snapshot: Any = sourceSnapshot, row: Any = sourceRow, current: () -> Boolean = { true }) =
        CatalogRetentionLease(snapshot, row) { action ->
            if (current()) {
                action()
                true
            } else false
        }

    private fun page(
        launch: Long,
        count: Int = 100,
        firstVisible: Int = 0,
        pattern: String = "",
        lease: CatalogRetentionLease = lease(),
        description: String? = null,
    ): RetainedCatalogPage {
        val target = CatalogTarget.Addon("https://fixture.invalid/manifest.json", "movie", "popular", supportsPagination = true)
        val owner = CatalogStateOwner(target, false, launch)
        val projection = CatalogPageProjection()
        val selection = projection.select(List(count) {
            MetaPreview("tt$it", "movie", "Fixture $it", description = description)
        }.withCatalogStableKeys())
        val items = selection.project(pattern)
        assertTrue(projection.commit(selection, items, pattern))
        return RetainedCatalogPage(
            owner, lease, pattern,
            CatalogUiState(items = items, nextSkip = count, owner = owner),
            projection, CatalogScrollPosition(firstVisible, 17),
        )
    }

    @Test fun exactAncestorSurvivesNestedLaunchRetirementAndCanContinuePagination() {
        val cache = CatalogRetainedPages()
        val ancestor = page(1, count = 300, firstVisible = 210)
        val child = page(2)
        assertTrue(cache.retain(ancestor))
        assertTrue(cache.retain(child))
        cache.retireLaunch(2)
        assertNull(cache.take(child.owner, lease(), ""))
        val restored = lease().readIfCurrent { cache.take(ancestor.owner, lease(), "") }!!
        assertSame(ancestor, restored)
        assertSame(ancestor.state.items, restored.state.items)
        assertEquals(300, restored.state.nextSkip)
        assertEquals(CatalogScrollPosition(210, 17), restored.scroll)
        val next = restored.projection.select(listOf(MetaPreview("tt300", "movie", "Next")).withCatalogStableKeys())
        val extended = next.project("")
        assertTrue(restored.projection.commit(next, extended, ""))
        assertEquals(301, extended.size)
        assertEquals(300, restored.state.items.size)
        assertNull(cache.take(ancestor.owner, lease(), ""))
    }

    @Test fun providerOrPosterChangeConsumesAndRejectsRetainedPages() {
        val cache = CatalogRetainedPages()
        val original = page(1, pattern = "https://art.invalid/{id}")
        assertTrue(cache.retain(original))
        assertNull(cache.take(original.owner, lease(row = Any()), original.posterPattern))
        assertNull(cache.take(original.owner, lease(), original.posterPattern))
        assertTrue(cache.retain(original))
        assertNull(cache.take(original.owner, lease(), ""))
        assertNull(cache.take(original.owner, lease(), original.posterPattern))
        assertTrue(cache.retain(original))
        assertNull(cache.take(original.owner, lease(snapshot = Any()), original.posterPattern))
    }

    @Test fun revokedLeaseCannotRunRestoreAndExactDiscardDoesNotEvictReplacement() {
        val cache = CatalogRetainedPages()
        var current = true
        val oldLease = lease(current = { current })
        val oldPage = page(1, lease = oldLease)
        assertTrue(cache.retain(oldPage))
        current = false
        assertNull(oldLease.readIfCurrent { error("Revoked lease restored a page") })
        val newLease = lease(row = Any())
        val newPage = page(1, lease = newLease)
        assertTrue(cache.retain(newPage))
        cache.discardIfLease(oldPage.owner, oldLease)
        assertSame(newPage, newLease.readIfCurrent { cache.take(newPage.owner, newLease, "") })
    }

    @Test fun sessionAndAggregateRowCapsRetireOldestWithoutUnboundedRetention() {
        val cache = CatalogRetainedPages(maxSessions = 2, maxRows = 250)
        val first = page(1)
        val second = page(2)
        val third = page(3)
        assertTrue(cache.retain(first))
        assertTrue(cache.retain(second))
        assertTrue(cache.retain(third))
        assertNull(cache.take(first.owner, lease(), ""))
        assertSame(second, cache.take(second.owner, lease(), ""))
        assertSame(third, cache.take(third.owner, lease(), ""))
        val large = page(4, count = 200)
        assertTrue(cache.retain(large))
        assertTrue(cache.retain(first))
        assertNull(cache.take(large.owner, lease(), ""))
        assertSame(first, cache.take(first.owner, lease(), ""))
        assertFalse(cache.retain(page(5, count = 251)))
    }

    @Test fun textBudgetAndInvalidScrollRejectOversizedOrUnusableSnapshots() {
        val cache = CatalogRetainedPages(maxBudgetBytes = 10_000)
        val normal = page(1, count = 2)
        assertTrue(cache.retain(normal))
        assertFalse(cache.retain(page(2, count = 1, description = "x".repeat(10_000))))
        assertFalse(cache.retain(page(3, count = 2, firstVisible = 2)))
        assertSame(normal, cache.take(normal.owner, lease(), ""))
    }

    @Test fun exactRouteLifetimeRetiresOnceWithoutAffectingOtherLaunches() {
        val original = CatalogRouteLifetime()
        val replacement = CatalogRouteLifetime()
        assertTrue(original.isOpen())
        original.retire()
        original.retire()
        assertFalse(original.isOpen())
        assertTrue(replacement.isOpen())
    }

    @Test fun hideFilterAndFreshLaunchNeverMatchThePriorOwner() {
        val cache = CatalogRetainedPages()
        val original = page(1)
        assertTrue(cache.retain(original))
        val sameTarget = CatalogTarget.Addon("https://fixture.invalid/manifest.json", "movie", "popular", supportsPagination = true)
        assertNull(cache.take(CatalogStateOwner(sameTarget, true, 1), lease(), ""))
        assertNull(cache.take(CatalogStateOwner(sameTarget, false, 2), lease(), ""))
        assertSame(original, cache.take(original.owner, lease(), ""))
    }
}
