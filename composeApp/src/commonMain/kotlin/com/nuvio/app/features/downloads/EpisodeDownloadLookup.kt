package com.nuvio.app.features.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import com.nuvio.app.core.ui.collectMappedAsState
import com.nuvio.app.features.details.MetaVideo
import kotlinx.coroutines.flow.StateFlow

/** Observe full progress only for the exact typed title and reuse its structural index. */
@Composable
internal fun rememberEpisodeDownloadLookupFromState(
    source: StateFlow<DownloadsUiState>,
    metaId: String,
    metaType: String,
): (MetaVideo) -> DownloadItem? = key(source, metaId, metaType) {
    // Mapped-state collection remembers its transform; key a title change explicitly.
    val projection by source.collectMappedAsState { projectEpisodeDownloads(it.items, metaId, metaType) }
    val index = remember(projection.indexKey) { projection.buildIndex() }
    remember(index, projection) {
        { video -> projection.latest(index.find(video.season, video.episode, video.id)?.id) }
    }
}
