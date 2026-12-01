package com.nuvio.app.features.library

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * Owns an independent viewport for every Library destination.
 *
 * LazyListState uses Compose's normal saver so each destination's index and pixel offset survive
 * normal configuration and supported saved-state recreation without persisting media objects.
 */
internal data class LibraryModeScrollStates(
    val saved: LazyListState,
    val downloaded: LazyListState,
    val cloud: LazyListState,
    val servers: LazyListState,
) {
    fun forMode(mode: LibraryViewMode): LazyListState = when (mode) {
        LibraryViewMode.Saved -> saved
        LibraryViewMode.Downloaded -> downloaded
        LibraryViewMode.Cloud -> cloud
        LibraryViewMode.Servers -> servers
    }

    fun all(): List<LazyListState> = listOf(saved, downloaded, cloud, servers)
}

@Composable
internal fun rememberLibraryModeScrollStates(): LibraryModeScrollStates {
    val saved = rememberLazyListState()
    val downloaded = rememberLazyListState()
    val cloud = rememberLazyListState()
    val servers = rememberLazyListState()
    return remember(saved, downloaded, cloud, servers) {
        LibraryModeScrollStates(
            saved = saved,
            downloaded = downloaded,
            cloud = cloud,
            servers = servers,
        )
    }
}
