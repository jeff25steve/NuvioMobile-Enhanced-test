package com.nuvio.app.features.catalog

internal const val CATALOG_POSTER_CONTENT_TYPE = "catalog_poster"

internal fun catalogVisiblePosterMatchesCurrent(
    index: Int,
    actualKey: Any?,
    actualContentType: Any?,
    currentKeyAt: (Int) -> Any?,
): Boolean = index >= 0 && actualContentType == CATALOG_POSTER_CONTENT_TYPE &&
    currentKeyAt(index)?.let { it == actualKey } == true

/** The action belongs to the laid-out current catalog, never its skeleton or another publication. */
internal fun catalogReturnToStartAllowed(
    state: CatalogUiState,
    owner: CatalogStateOwner,
    generation: Long,
    screenActive: Boolean,
    settingsCurrent: Boolean,
    firstVisibleItemIndex: Int,
    visibleCurrentPoster: Boolean,
): Boolean = screenActive && settingsCurrent && generation > 0L &&
    state.acceptsPublication(owner, generation) && state.items.isNotEmpty() &&
    visibleCurrentPoster && firstVisibleItemIndex > 0
