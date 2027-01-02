package com.nuvio.app.features.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.features.tracking.WatchProgressSource
import com.nuvio.app.features.watchprogress.CachedInProgressItem
import com.nuvio.app.features.watchprogress.CachedNextUpItem
import com.nuvio.app.features.watchprogress.ContinueWatchingEnrichmentCache
import com.nuvio.app.features.watchprogress.ContinueWatchingItem

/** One active Home visit. Late results from a previous owner cannot populate this session. */
internal class HomeNextUpSession {
    var items by mutableStateOf<Map<String, Pair<Long, ContinueWatchingItem>>>(emptyMap())
    var processedIds by mutableStateOf<Set<String>>(emptySet())
}

internal class HomeNextUpProjection(
    val session: HomeNextUpSession,
    val snapshots: Pair<List<CachedNextUpItem>, List<CachedInProgressItem>>,
)

@Composable
internal fun rememberHomeNextUpProjection(
    profileId: Int,
    source: WatchProgressSource,
    generation: Int,
    savedVersion: Int,
): HomeNextUpProjection {
    // A progressive save is an output of the running resolver. Refresh artwork
    // and release data without cancelling the other outstanding title requests.
    val session = remember(profileId, source, generation, LocalScreenActive.current) { HomeNextUpSession() }
    return remember(session, savedVersion) {
        HomeNextUpProjection(session, ContinueWatchingEnrichmentCache.getSnapshots(profileId, source))
    }
}
