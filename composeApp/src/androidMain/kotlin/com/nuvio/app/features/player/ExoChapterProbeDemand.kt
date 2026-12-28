package com.nuvio.app.features.player

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/** Chapter visibility and chapter-derived skip detection are independent consumers. */
internal fun needsExoChapterProbe(chaptersEnabled: Boolean, skipIntroEnabled: Boolean): Boolean =
    chaptersEnabled || skipIntroEnabled

/**
 * One source-owned probe, with cancellation when neither consumer needs chapters.
 * Swapping consumers without changing the combined demand keeps the in-flight read.
 * A completed attempt (including a supported empty result) isn't repeated on settings changes.
 */
internal suspend fun collectExoChapterProbeDemand(
    demand: Flow<Boolean>,
    probe: suspend () -> Unit,
) {
    var completed = false
    demand.distinctUntilChanged().collectLatest { needed ->
        if (needed && !completed) {
            probe()
            completed = true
        }
    }
}
