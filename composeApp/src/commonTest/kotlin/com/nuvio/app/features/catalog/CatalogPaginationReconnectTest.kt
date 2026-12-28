package com.nuvio.app.features.catalog

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CatalogPaginationReconnectTest {
    @Test
    fun reconnectResumesFailureButNeverRestartsAnInFlightContinuation() {
        val failure = CatalogUiState(nextSkip = 40, errorMessage = "Could not load catalog")
        assertFalse(failure.canLoadMore)
        assertTrue(failure.canRetryPagination)
        assertEquals(CatalogReconnectAction.RetryFailedPage, failure.reconnectAction())

        val loading = failure.copy(isLoading = true, errorMessage = null)
        assertFalse(loading.canRetryPagination)
        assertEquals(CatalogReconnectAction.KeepLoadingPage, loading.reconnectAction())

        val initialFailure = failure.copy(nextSkip = null)
        assertFalse(initialFailure.canRetryPagination)
        assertEquals(CatalogReconnectAction.RefreshCatalog, initialFailure.reconnectAction())
    }
}
