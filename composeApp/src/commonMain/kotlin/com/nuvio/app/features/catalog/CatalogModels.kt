package com.nuvio.app.features.catalog

import com.nuvio.app.features.home.MetaPreview

/** Exact catalog identity without exposing configured URLs in state diagnostics. */
class CatalogStateOwner internal constructor(
    private val target: CatalogTarget,
    private val hideUnreleasedContent: Boolean,
    internal val launchId: Long? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is CatalogStateOwner && target == other.target && hideUnreleasedContent == other.hideUnreleasedContent && launchId == other.launchId

    override fun hashCode(): Int = 31 * (31 * target.hashCode() + hideUnreleasedContent.hashCode()) + (launchId?.hashCode() ?: 0)

    override fun toString(): String = "CatalogStateOwner(redacted)"
}

data class CatalogUiState(
    val items: List<MetaPreview> = emptyList(),
    val isLoading: Boolean = false,
    val nextSkip: Int? = null,
    val consecutiveDuplicatePages: Int = 0,
    val errorMessage: String? = null,
    val owner: CatalogStateOwner? = null,
    internal val publicationGeneration: Long = 0L,
    internal val restoredScrollPosition: CatalogScrollPosition? = null,
) {
    // A continuation failure retains its cursor, but the near-tail observer
    // must not start an unbounded retry loop merely because the cursor exists.
    val canLoadMore: Boolean
        get() = nextSkip != null && errorMessage == null

    val canRetryPagination: Boolean
        get() = !isLoading && nextSkip != null && errorMessage != null

    internal fun canRetryPage(owner: CatalogStateOwner, generation: Long, skip: Int?): Boolean =
        canRetryPagination && acceptsPublication(owner, generation) && nextSkip == skip
}

internal enum class CatalogReconnectAction {
    RetryFailedPage,
    KeepLoadingPage,
    RefreshCatalog,
}

internal fun CatalogUiState.reconnectAction(): CatalogReconnectAction = when {
    canRetryPagination -> CatalogReconnectAction.RetryFailedPage
    isLoading && nextSkip != null -> CatalogReconnectAction.KeepLoadingPage
    else -> CatalogReconnectAction.RefreshCatalog
}

/** A route must never render, prefetch or page another route's posters. */
internal fun CatalogUiState.forOwner(owner: CatalogStateOwner): CatalogUiState =
    if (this.owner == owner) this else CatalogUiState(isLoading = true, owner = owner)

internal fun CatalogUiState.acceptsPublication(owner: CatalogStateOwner, generation: Long): Boolean =
    this.owner == owner && publicationGeneration == generation

data class CatalogScrollPosition(
    val firstVisibleItemIndex: Int = 0,
    val firstVisibleItemScrollOffset: Int = 0,
)
