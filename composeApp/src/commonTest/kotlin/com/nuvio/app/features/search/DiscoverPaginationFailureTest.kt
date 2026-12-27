package com.nuvio.app.features.search

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DiscoverPaginationFailureTest {
    private val catalog = DiscoverCatalogOption(
        key = "source",
        addonName = "Fixture",
        manifestUrl = "https://example.invalid/manifest.json",
        type = "movie",
        catalogId = "fixture",
        catalogName = "Movies",
        supportsPagination = true,
    )
    private val items = listOf(MetaPreview("tt1234567", "movie", "First poster"))
    private val loading = DiscoverUiState(
        typeOptions = listOf("movie"),
        selectedType = "movie",
        catalogOptions = listOf(catalog),
        selectedCatalogKey = catalog.key,
        selectedGenre = "Drama",
        items = items,
        isLoading = true,
        nextSkip = 40,
        consecutiveDuplicatePages = 1,
    )

    @Test
    fun failedContinuationRetainsPostersAndExactRetryCursorButDisablesAutomaticRequests() {
        val failed = loading.withPageFailure(reset = false, requestedSkip = 40, message = "Offline")
        assertSame(items, failed.items)
        assertSame(catalog, failed.selectedCatalog)
        assertEquals("Drama", failed.selectedGenre)
        assertEquals(40, failed.nextSkip)
        assertEquals(1, failed.consecutiveDuplicatePages)
        assertEquals(DiscoverEmptyStateReason.RequestFailed, failed.emptyStateReason)
        assertEquals("Offline", failed.errorMessage)
        assertFalse(failed.isLoading)
        assertFalse(failed.canLoadMore)
        assertTrue(failed.canRetryPagination)
        assertTrue(failed.canRetryPage(catalog.key, "Drama", 40))
        assertFalse(failed.canRetryPage("other-catalog", "Drama", 40))
        assertFalse(failed.canRetryPage(catalog.key, "Comedy", 40))
        assertFalse(failed.canRetryPage(catalog.key, "Drama", 80))
    }

    @Test
    fun failedInitialPageStillRequiresFullRefresh() {
        val failed = loading.withPageFailure(reset = true, requestedSkip = 0, message = "Unavailable")
        assertTrue(failed.items.isEmpty())
        assertNull(failed.nextSkip)
        assertFalse(failed.canLoadMore)
        assertFalse(failed.canRetryPagination)
        assertEquals(DiscoverEmptyStateReason.RequestFailed, failed.emptyStateReason)
    }

    @Test
    fun successfulRetryRestoresOrdinaryPaginationAndTerminalPageStaysTerminal() {
        val failed = loading.withPageFailure(reset = false, requestedSkip = 40, message = "Offline")
        val retrying = failed.copy(isLoading = true, emptyStateReason = null, errorMessage = null)
        assertFalse(retrying.canRetryPagination)
        val success = retrying.copy(isLoading = false, nextSkip = 80)
        assertTrue(success.canLoadMore)
        assertFalse(success.canRetryPagination)
        assertNull(success.errorMessage)
        val terminal = success.copy(nextSkip = null)
        assertFalse(terminal.canLoadMore)
        assertFalse(terminal.canRetryPagination)
    }

    @Test
    fun reconnectRetriesFailedPageOnceOrKeepsExistingContinuationInFlight() {
        val failed = loading.withPageFailure(reset = false, requestedSkip = 40, message = "Offline")
        assertEquals(DiscoverReconnectAction.RetryFailedPage, failed.reconnectAction())
        val retrying = failed.copy(isLoading = true, emptyStateReason = null, errorMessage = null)
        assertEquals(DiscoverReconnectAction.KeepLoadingPage, retrying.reconnectAction())
        assertFalse(retrying.canRetryPagination)
        assertEquals(DiscoverReconnectAction.RefreshFeed, retrying.copy(isLoading = false).reconnectAction())
        assertEquals(DiscoverReconnectAction.RefreshFeed, failed.withPageFailure(true, 0, "Offline").reconnectAction())
        assertEquals(DiscoverReconnectAction.RefreshFeed, loading.copy(nextSkip = null).reconnectAction())
    }

    @Test
    fun emptyPartialPageStillRetainsItsContinuationForExplicitRetry() {
        val failed = loading.copy(items = emptyList()).withPageFailure(
            reset = false, requestedSkip = 40, message = "Offline",
        )
        assertTrue(failed.items.isEmpty())
        assertEquals(40, failed.nextSkip)
        assertFalse(failed.canLoadMore)
        assertTrue(failed.canRetryPagination)
    }
}
