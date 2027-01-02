package com.nuvio.bench

import com.nuvio.app.features.home.HomeNextUpHistory
import com.nuvio.app.features.watchprogress.WatchProgressEntry

@Suppress("UNUSED_PARAMETER")
internal fun HomeFixture.mappingInput(
    history: HomeNextUpHistory, entries: List<WatchProgressEntry>, id: String,
) = history.forEpisodeMapping(id, providerOwnsCompletedHistory = remote)
