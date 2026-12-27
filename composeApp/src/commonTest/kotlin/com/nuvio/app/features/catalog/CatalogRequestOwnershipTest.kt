package com.nuvio.app.features.catalog

import com.nuvio.app.features.home.MetaPreview
import kotlinx.coroutines.Job
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatalogRequestOwnershipTest {
    @Test
    fun `same request key is not enough to accept a superseded job`() {
        val previousJob = Job()
        val currentJob = Job()

        assertTrue(isCurrentCatalogRequest("movie:popular", "movie:popular", currentJob, currentJob))
        assertFalse(isCurrentCatalogRequest("movie:popular", "movie:popular", currentJob, previousJob))
    }

    @Test
    fun `a completed request cannot publish after the active key changes`() {
        val job = Job()

        assertFalse(isCurrentCatalogRequest("movie:trending", "movie:popular", job, job))
    }

    @Test
    fun `a different catalog or release filter never renders a previous catalog state`() {
        val target = CatalogTarget.Addon("https://example.test/synthetic-config/manifest.json", "movie", "popular")
        val owner = CatalogStateOwner(target, false)
        val state = CatalogUiState(
            items = listOf(MetaPreview("old", "movie", "Old poster")),
            nextSkip = 40,
            consecutiveDuplicatePages = 2,
            errorMessage = "Old failure",
            owner = owner,
            publicationGeneration = 3,
        )
        assertTrue(state === state.forOwner(CatalogStateOwner(target.copy(), false)))
        val differentOwners = listOf(
            CatalogStateOwner(target.copy(catalogId = "trending"), false),
            CatalogStateOwner(target.copy(manifestUrl = "https://example.test/other/manifest.json"), false),
            CatalogStateOwner(target, true),
            CatalogStateOwner(CatalogTarget.Library("movie", "watchlist"), false),
        )
        for (different in differentOwners) {
            val loading = state.forOwner(different)
            assertEquals(emptyList(), loading.items)
            assertTrue(loading.isLoading)
            assertNull(loading.nextSkip)
            assertFalse(loading.canLoadMore)
            assertEquals(0, loading.consecutiveDuplicatePages)
            assertNull(loading.errorMessage)
            assertEquals(different, loading.owner)
        }
        assertFalse(state.toString().contains("synthetic-config"))
        assertFalse(state.toString().contains("https://example.test"))
    }

    @Test
    fun `publication owner and generation both have to match across forced refreshes`() {
        val target = CatalogTarget.Library("series", "watchlist")
        val owner = CatalogStateOwner(target, false)
        val first = CatalogUiState(isLoading = true, owner = owner, publicationGeneration = 1)
        val later = first.copy(publicationGeneration = 2)
        assertTrue(first.acceptsPublication(owner, 1))
        assertFalse(later.acceptsPublication(owner, 1))
        assertTrue(later.acceptsPublication(CatalogStateOwner(target.copy(), false), 2))
        assertFalse(later.acceptsPublication(CatalogStateOwner(target, true), 2))
        assertFalse(later.acceptsPublication(CatalogStateOwner(target.copy(sectionType = "favorites"), false), 2))
        assertFalse(CatalogUiState().acceptsPublication(owner, 2))
    }
}
