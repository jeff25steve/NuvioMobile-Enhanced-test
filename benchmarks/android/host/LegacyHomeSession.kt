// Negative control extracted from HomeScreen.kt at e5a6e3f28. Only for a disposable baseline checkout.
package com.nuvio.app.features.home

import androidx.compose.runtime.*
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.features.tracking.WatchProgressSource
import com.nuvio.app.features.watchprogress.*

internal class Legacy(val session: Int, val current: () -> Boolean, val snapshots: Pair<List<CachedNextUpItem>, List<CachedInProgressItem>>)
@Composable
internal fun rememberHomeNextUpProjection(
    activeProfileId: Int, effectiveWatchProgressSource: WatchProgressSource, cwCacheGeneration: Int, cwCacheSavedVersion: Int,
): Legacy {
    var cachedSnapshots by remember(activeProfileId, effectiveWatchProgressSource, cwCacheGeneration, cwCacheSavedVersion) {
        mutableStateOf(
            ContinueWatchingEnrichmentCache.getSnapshots(
                profileId = activeProfileId,
                source = effectiveWatchProgressSource,
            ),
        )
    }
    var cachedProjectionGeneration by remember(activeProfileId, effectiveWatchProgressSource, cwCacheGeneration, cwCacheSavedVersion) {
        mutableStateOf(0)
    }
    ScreenActivityEffect(activeProfileId, effectiveWatchProgressSource, cwCacheGeneration, cwCacheSavedVersion) { active ->
        if (!active) return@ScreenActivityEffect
        cachedSnapshots = ContinueWatchingEnrichmentCache.getSnapshots(
            profileId = activeProfileId,
            source = effectiveWatchProgressSource,
        )
        cachedProjectionGeneration += 1
    }
    val preparedProjectionGeneration = cachedProjectionGeneration
    return Legacy(preparedProjectionGeneration, { preparedProjectionGeneration == cachedProjectionGeneration }, cachedSnapshots)
}
