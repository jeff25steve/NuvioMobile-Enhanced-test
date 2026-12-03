package com.nuvio.app.features.cloud

/**
 * Restores the full Cloud-library result set from a filtered-empty state.
 * Keep provider, type and query reset together so a stale filter cannot leave the list empty.
 */
internal fun clearCloudLibraryFilters(
    onProviderSelected: (String?) -> Unit,
    onTypeSelected: (CloudLibraryItemType?) -> Unit,
    onSearchQueryChange: (String) -> Unit,
) {
    onProviderSelected(null)
    onTypeSelected(null)
    onSearchQueryChange("")
}
