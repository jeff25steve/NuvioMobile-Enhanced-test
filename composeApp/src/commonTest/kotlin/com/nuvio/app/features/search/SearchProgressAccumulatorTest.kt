package com.nuvio.app.features.search

import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class SearchProgressAccumulatorTest {
    @Test
    fun `failed addon results do not produce progressive UI snapshots`() {
        val progress = SearchProgressAccumulator(resultCount = 3)

        assertNull(progress.record(IndexedSearchResult(index = 2, error = IllegalStateException("offline"))))
        assertEquals(1, progress.completedResults().size)
        assertEquals(emptyList(), progress.orderedSections())
    }

    @Test
    fun `successful sections publish in configured source order`() {
        val progress = SearchProgressAccumulator(resultCount = 3)
        val first = section("first")
        val second = section("second")

        assertEquals(listOf(second), progress.record(IndexedSearchResult(index = 1, section = second)))
        assertEquals(listOf(first, second), progress.record(IndexedSearchResult(index = 0, section = first)))
        assertNull(progress.record(IndexedSearchResult(index = 2, error = IllegalStateException("offline"))))
        assertEquals(listOf(first, second), progress.orderedSections())
    }

    @Test
    fun `successful empty catalogs do not create rows and finish with no results`() = runTest {
        val progress = SearchProgressAccumulator(resultCount = 2)
        assertNull(progress.record(IndexedSearchResult(index = 1, section = section("empty-2", empty = true))))
        assertNull(progress.record(IndexedSearchResult(index = 0, section = section("empty-1", empty = true))))

        val state = progress.completedState(hasPendingAddonManifests = false)
        assertEquals(SearchEmptyStateReason.NoResults, state.emptyStateReason)
        assertEquals(emptyList(), state.sections)
        assertNull(state.errorMessage)
    }

    @Test
    fun `empty catalog alongside a real failure reports the actual failure`() = runTest {
        val progress = SearchProgressAccumulator(resultCount = 2)
        progress.record(IndexedSearchResult(index = 0, section = section("empty", empty = true)))
        progress.record(IndexedSearchResult(index = 1, error = IllegalStateException("offline")))

        val state = progress.completedState(hasPendingAddonManifests = false)
        assertEquals(SearchEmptyStateReason.RequestFailed, state.emptyStateReason)
        assertEquals("offline", state.errorMessage)
        assertEquals(emptyList(), state.sections)
    }

    @Test
    fun `empty catalogs never hide real results or change configured order`() = runTest {
        val progress = SearchProgressAccumulator(resultCount = 3)
        val match = section("match")
        progress.record(IndexedSearchResult(index = 2, section = match))
        progress.record(IndexedSearchResult(index = 0, section = section("empty", empty = true)))
        progress.record(IndexedSearchResult(index = 1, error = IllegalStateException("offline")))

        val state = progress.completedState(hasPendingAddonManifests = false)
        assertEquals(listOf(match), state.sections)
        assertNull(state.emptyStateReason)
        assertNull(state.errorMessage)
    }

    @Test
    fun `pending manifest keeps empty search loading without a false failure`() = runTest {
        val progress = SearchProgressAccumulator(resultCount = 1)
        progress.record(IndexedSearchResult(index = 0, error = IllegalStateException("offline")))
        val state = progress.completedState(hasPendingAddonManifests = true)
        assertEquals(true, state.isLoading)
        assertNull(state.emptyStateReason)
        assertNull(state.errorMessage)
    }

    @Test
    fun `bounded provider fetch treats successful empty replies as success`() = runTest {
        val loaders: List<suspend () -> HomeCatalogSection> = listOf(
            { section("empty-1", empty = true) },
            { section("empty-2", empty = true) },
        )
        val progress = SearchProgressAccumulator(loaders.size)
        searchCatalogFetchResults(loaders).collect { (index, result) ->
            progress.record(IndexedSearchResult(index, result.getOrNull(), result.exceptionOrNull()))
        }
        val state = progress.completedState(hasPendingAddonManifests = false)
        assertEquals(SearchEmptyStateReason.NoResults, state.emptyStateReason)
        assertEquals(emptyList(), state.sections)
        assertEquals(2, progress.completedResults().count { it.error == null })
    }

    @Test
    fun `word boundaries preserve provider order and published lists survive replacements`() = runTest {
        val progress = SearchProgressAccumulator(130)
        val indexes = listOf(129, 128, 127, 65, 64, 63, 62, 1, 0)
        val rows = indexes.associateWith { section("provider-$it") }
        for (index in indexes) progress.record(IndexedSearchResult(index, rows.getValue(index)))
        val first = progress.orderedSections()
        val expected = indexes.sorted().map { rows.getValue(it) }
        assertEquals(expected, first)

        val replacement = section("updated")
        progress.record(IndexedSearchResult(63, replacement))
        assertNull(progress.record(IndexedSearchResult(64, section("empty", empty = true))))
        assertNull(progress.record(IndexedSearchResult(127, error = IllegalStateException("offline"))))
        val updated = progress.orderedSections()
        assertEquals(listOf(0, 1, 62, 63, 65, 128, 129).map { if (it == 63) replacement else rows.getValue(it) }, updated)
        assertEquals(expected, first)
        assertSame(updated, progress.completedState(hasPendingAddonManifests = false).sections)
    }

    @Test
    fun `empty completions do not rebuild visible sections or change failure priority`() = runTest {
        val progress = SearchProgressAccumulator(65)
        val published = requireNotNull(progress.record(IndexedSearchResult(63, section("match"))))
        assertNull(progress.record(IndexedSearchResult(64, error = IllegalStateException("later"))))
        assertSame(published, progress.orderedSections())
        assertNull(progress.record(IndexedSearchResult(63, error = IllegalStateException("earlier"))))
        val failed = progress.completedState(hasPendingAddonManifests = false)
        assertEquals(emptyList(), failed.sections)
        assertEquals("earlier", failed.errorMessage)
        assertEquals(2, progress.completedResults().size)
        assertEquals(SearchEmptyStateReason.NoResults, SearchProgressAccumulator(0).completedState(false).emptyStateReason)
    }

    private fun section(key: String, empty: Boolean = false) = HomeCatalogSection(
        key = key,
        title = key,
        subtitle = "addon",
        addonName = "addon",
        target = CatalogTarget.Addon(
            manifestUrl = "https://example.com/manifest.json",
            contentType = "movie",
            catalogId = key,
            supportsPagination = false,
        ),
        items = if (empty) emptyList() else listOf(MetaPreview(id = key, type = "movie", name = key)),
    )
}
