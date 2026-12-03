package com.nuvio.app.features.library

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * Gives each Library destination and each Saved/Downloaded presentation its own viewport.
 * Grid row indices and list item indices are different anchors, so layouts cannot share state.
 */
internal data class LibraryModeScrollStates(
    val saved: LazyListState,
    val downloaded: LazyListState,
    val cloud: LazyListState,
    val servers: LazyListState,
    val savedGrid: LazyListState,
    val savedList: LazyListState,
    val downloadedGrid: LazyListState,
    val downloadedList: LazyListState,
) {
    fun forMode(mode: LibraryViewMode, layoutMode: LibraryLayoutMode = LibraryLayoutMode.HORIZONTAL): LazyListState =
        when (mode) {
            LibraryViewMode.Saved -> when (layoutMode) {
                LibraryLayoutMode.HORIZONTAL -> saved
                LibraryLayoutMode.VERTICAL -> savedGrid
                LibraryLayoutMode.LIST -> savedList
            }
            LibraryViewMode.Downloaded -> when (layoutMode) {
                LibraryLayoutMode.HORIZONTAL -> downloaded
                LibraryLayoutMode.VERTICAL -> downloadedGrid
                LibraryLayoutMode.LIST -> downloadedList
            }
            LibraryViewMode.Cloud -> cloud
            LibraryViewMode.Servers -> servers
        }

    fun all(): List<LazyListState> = listOf(
        saved, downloaded, cloud, servers, savedGrid, savedList, downloadedGrid, downloadedList,
    )
}

@Composable
internal fun rememberLibraryModeScrollStates(): LibraryModeScrollStates {
    val saved = rememberLazyListState()
    val downloaded = rememberLazyListState()
    val cloud = rememberLazyListState()
    val servers = rememberLazyListState()
    val savedGrid = rememberLazyListState()
    val savedList = rememberLazyListState()
    val downloadedGrid = rememberLazyListState()
    val downloadedList = rememberLazyListState()
    return remember(saved, downloaded, cloud, servers, savedGrid, savedList, downloadedGrid, downloadedList) {
        LibraryModeScrollStates(saved, downloaded, cloud, servers, savedGrid, savedList, downloadedGrid, downloadedList)
    }
}
